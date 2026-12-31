package com.muzrc.downloadmy.core

import com.muzrc.downloadmy.data.AppConstants
import com.muzrc.downloadmy.data.DownloadEntity
import com.muzrc.downloadmy.data.DownloadRepository
import com.muzrc.downloadmy.data.DownloadStatus
import com.muzrc.downloadmy.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

sealed class EngineResult {
    data class Completed(
        val finalFilePath: String,
        val finalContentUri: String?,
        val actualSha256: String?,
        val sha256Verified: Boolean?,
        val note: String?
    ) : EngineResult()

    data object Paused : EngineResult()
    data object Cancelled : EngineResult()

    data class RetryableError(val message: String) : EngineResult()
    data class FatalError(val message: String) : EngineResult()
    data class CorruptError(
        val message: String,
        val actualSha256: String? = null
    ) : EngineResult()
}

class DownloadControlHandle {
    private val pausedFlag = AtomicBoolean(false)
    private val cancelledFlag = AtomicBoolean(false)
    private val activeCall = AtomicReference<Call?>(null)

    fun isPaused(): Boolean = pausedFlag.get()
    fun isCancelled(): Boolean = cancelledFlag.get()
    fun shouldStop(): Boolean = pausedFlag.get() || cancelledFlag.get()

    fun attachCall(call: Call) {
        activeCall.set(call)
        if (shouldStop()) {
            call.cancel()
        }
    }

    fun clearCall() {
        activeCall.set(null)
    }

    fun requestPause() {
        pausedFlag.set(true)
        activeCall.get()?.cancel()
    }

    fun requestCancel() {
        cancelledFlag.set(true)
        activeCall.get()?.cancel()
    }
}

class ResumableHttpEngine(
    private val repository: DownloadRepository
) {

    suspend fun execute(
        initialEntity: DownloadEntity,
        control: DownloadControlHandle,
        onProgressUi: (downloaded: Long, total: Long, speed: Long, eta: Long) -> Unit,
        onVerifyUi: (percent: Int) -> Unit
    ): EngineResult = withContext(Dispatchers.IO) {
        var entity = initialEntity
        val settings = repository.prefsManager.currentSettings
        val fsyncIntervalBytes = settings.fsyncIntervalBytes

        val partFile = File(entity.partFilePath)
        partFile.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }

        // Sentiasa guna saiz sebenar fail .part pada storan, bukan nilai DB semata-mata
        var diskBytes = if (partFile.exists()) partFile.length() else 0L

        // Semak baki storan sebelum mula/sambung (StatFs + penampan 512 MB)
        val storageCheck = repository.storageHelper.checkStorageForDownload(
            expectedFileBytes = entity.totalBytes,
            alreadyDownloadedBytes = diskBytes
        )
        if (!storageCheck.hasEnoughSpace) {
            return@withContext EngineResult.FatalError(
                storageCheck.warningMessage ?: "Baki storan tidak mencukupi untuk meneruskan muat turun."
            )
        }

        // Jika fail sudah mencapai 100% saiz asal sebelum sempat disahkan/ditukar nama
        if (entity.totalBytes > 0L && diskBytes == entity.totalBytes) {
            return@withContext verifyAndFinalize(entity, partFile, control, onVerifyUi)
        }

        // Jika fail .part melebihi saiz rasmi (tanda luar jangka), hentikan sebagai corrupt
        if (entity.totalBytes > 0L && diskBytes > entity.totalBytes) {
            return@withContext EngineResult.CorruptError(
                "Saiz fail .part (${FormatUtils.formatBytes(diskBytes)}) melebihi saiz fail asal (${FormatUtils.formatBytes(entity.totalBytes)})."
            )
        }

        // Jika pelayan tidak menyokong resume tetapi ada data lama, mula bersih dari 0
        if (diskBytes > 0L && !entity.supportsResume) {
            if (partFile.exists()) partFile.delete()
            diskBytes = 0L
        }

        // Sediakan Overlap Check 64KB apabila menyambung semula
        var overlapSize = 0L
        var expectedOverlapBytes: ByteArray? = null
        var requestStartOffset = 0L

        if (diskBytes > 0L) {
            overlapSize = minOf(diskBytes, AppConstants.OVERLAP_CHECK_BYTES)
            requestStartOffset = diskBytes - overlapSize
            expectedOverlapBytes = readTailBytes(partFile, requestStartOffset, overlapSize.toInt())
        }

        val requestBuilder = Request.Builder()
            .url(entity.url)
            .header("User-Agent", HttpClientProvider.userAgent)
            .header("Accept-Encoding", "identity")

        if (diskBytes > 0L) {
            requestBuilder.header("Range", "bytes=$requestStartOffset-")
        }

        val call = HttpClientProvider.client.newCall(requestBuilder.build())
        control.attachCall(call)

        try {
            repository.updateStatus(entity.id, DownloadStatus.DOWNLOADING, null)

            call.execute().use { response ->
                val code = response.code

                // Kes 416 Range Not Satisfiable
                if (code == 416) {
                    if (entity.totalBytes > 0L && diskBytes == entity.totalBytes) {
                        return@withContext verifyAndFinalize(entity, partFile, control, onVerifyUi)
                    }
                    return@withContext EngineResult.CorruptError(
                        "Pelayan menolak julat sambung semula (HTTP 416). Fail mungkin telah berubah di pelayan."
                    )
                }

                // Jika kita cuba resume tetapi pelayan balas 200 OK (bukan 206)
                if (diskBytes > 0L && code == 200) {
                    return@withContext EngineResult.FatalError(
                        "Pelayan membalas HTTP 200 (bukan 206 Partial Content). Muat turun dihentikan supaya fail .part tidak bercampur."
                    )
                }

                if (code != 200 && code != 206) {
                    return@withContext classifyHttpError(code, response.message)
                }

                // Penguncian Identiti Fail: ETag, Last-Modified & Jumlah Saiz
                val respEtag = response.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                val respLastMod = response.header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }
                val respAcceptRanges = response.header("Accept-Ranges")?.trim().orEmpty()
                val respSupportsResume = (code == 206) || respAcceptRanges.equals("bytes", ignoreCase = true)

                val body = response.body
                    ?: return@withContext EngineResult.RetryableError("Pelayan menghantar respons kosong.")

                val bodyLength = body.contentLength()
                val resolvedTotalBytes = if (code == 206) {
                    val fromContentRange = HttpProbeClient.parseTotalBytesFromContentRange(
                        response.header("Content-Range")
                    )
                    when {
                        fromContentRange > 0L -> fromContentRange
                        bodyLength > 0L -> requestStartOffset + bodyLength
                        else -> entity.totalBytes
                    }
                } else {
                    if (bodyLength > 0L) bodyLength else entity.totalBytes
                }

                if (diskBytes > 0L) {
                    if (!entity.etag.isNullOrBlank() && !respEtag.isNullOrBlank() && entity.etag != respEtag) {
                        return@withContext EngineResult.CorruptError(
                            "Identiti ETag di pelayan telah berubah. Sambung semula dihentikan untuk elak fail corrupt."
                        )
                    }
                    if (!entity.lastModified.isNullOrBlank() && !respLastMod.isNullOrBlank() && entity.lastModified != respLastMod) {
                        return@withContext EngineResult.CorruptError(
                            "Tarikh Last-Modified fail di pelayan telah berubah. Sambung semula dihentikan untuk elak fail corrupt."
                        )
                    }
                    if (entity.totalBytes > 0L && resolvedTotalBytes > 0L && entity.totalBytes != resolvedTotalBytes) {
                        return@withContext EngineResult.CorruptError(
                            "Saiz fail di pelayan berubah (${FormatUtils.formatBytes(entity.totalBytes)} -> ${FormatUtils.formatBytes(resolvedTotalBytes)})."
                        )
                    }
                } else {
                    // Simpan identiti pelayan pada permulaan muat turun baharu
                    val finalUrl = response.request.url.toString()
                    val resolvedName = entity.fileName.ifBlank {
                        FormatUtils.extractFileName(finalUrl, response.header("Content-Disposition"))
                    }
                    val mergedEtag = respEtag ?: entity.etag
                    val mergedLastMod = respLastMod ?: entity.lastModified
                    repository.updateServerIdentity(
                        id = entity.id,
                        fileName = resolvedName,
                        totalBytes = resolvedTotalBytes,
                        supportsResume = respSupportsResume || entity.supportsResume,
                        etag = mergedEtag,
                        lastModified = mergedLastMod
                    )
                    entity = entity.copy(
                        fileName = resolvedName,
                        totalBytes = resolvedTotalBytes,
                        supportsResume = respSupportsResume || entity.supportsResume,
                        etag = mergedEtag,
                        lastModified = mergedLastMod
                    )

                    // Semak semula baki storan jika sebelum ini saiz belum diketahui
                    if (resolvedTotalBytes > 0L) {
                        val recheck = repository.storageHelper.checkStorageForDownload(resolvedTotalBytes, 0L)
                        if (!recheck.hasEnoughSpace) {
                            return@withContext EngineResult.FatalError(
                                recheck.warningMessage ?: "Baki storan tidak mencukupi."
                            )
                        }
                    }
                }

                val inputStream = body.byteStream()

                // Jalankan Overlap Check 64KB sebelum menulis bait baharu
                if (diskBytes > 0L && overlapSize > 0L && expectedOverlapBytes != null) {
                    val incomingOverlap = readExactBytes(inputStream, overlapSize.toInt(), control)
                    if (control.isCancelled()) return@withContext EngineResult.Cancelled
                    if (control.isPaused()) return@withContext EngineResult.Paused

                    if (incomingOverlap == null) {
                        return@withContext EngineResult.RetryableError(
                            "Sambungan terputus semasa membaca blok semakan Overlap 64KB."
                        )
                    }

                    if (!incomingOverlap.contentEquals(expectedOverlapBytes)) {
                        return@withContext EngineResult.CorruptError(
                            "Semakan Overlap 64KB GAGAL! Hujung fail .part tidak sepadan dengan pelayan. Dihentikan awal untuk elak bazir kuota."
                        )
                    }
                }

                // Tulis baki data ke fail .part menggunakan RandomAccessFile + fsync() berkala
                var downloaded = diskBytes
                var bytesSinceFsync = 0L
                val buffer = ByteArray(AppConstants.IO_BUFFER_SIZE)

                var windowStartTime = System.currentTimeMillis()
                var windowBytes = 0L
                var currentSpeed = 0L
                var lastUiUpdateTime = 0L

                RandomAccessFile(partFile, "rw").use { raf ->
                    raf.seek(downloaded)

                    try {
                        while (true) {
                            if (control.shouldStop()) break

                            val read = inputStream.read(buffer)
                            if (read == -1) break

                            raf.write(buffer, 0, read)
                            downloaded += read.toLong()
                            bytesSinceFsync += read.toLong()
                            windowBytes += read.toLong()

                            // Urutan selamat: tulis -> fsync() berkala -> kemas kini Room DB
                            if (bytesSinceFsync >= fsyncIntervalBytes) {
                                raf.fd.sync()
                                bytesSinceFsync = 0L
                                val eta = computeEta(downloaded, resolvedTotalBytes, currentSpeed)
                                repository.updateProgress(
                                    id = entity.id,
                                    downloadedBytes = downloaded,
                                    totalBytes = resolvedTotalBytes,
                                    speedBytesPerSec = currentSpeed,
                                    etaSeconds = eta
                                )
                            }

                            val now = System.currentTimeMillis()
                            val elapsedMs = now - windowStartTime
                            if (elapsedMs >= 1000L) {
                                currentSpeed = (windowBytes * 1000L) / elapsedMs
                                windowStartTime = now
                                windowBytes = 0L
                            }

                            if (now - lastUiUpdateTime >= 500L) {
                                lastUiUpdateTime = now
                                val eta = computeEta(downloaded, resolvedTotalBytes, currentSpeed)
                                repository.updateProgress(
                                    id = entity.id,
                                    downloadedBytes = downloaded,
                                    totalBytes = resolvedTotalBytes,
                                    speedBytesPerSec = currentSpeed,
                                    etaSeconds = eta
                                )
                                onProgressUi(downloaded, resolvedTotalBytes, currentSpeed, eta)
                            }
                        }
                    } finally {
                        // Sentiasa panggil fsync() sebelum keluar (Pause / Cancel / Putus Talian / Selesai)
                        runCatching { raf.fd.sync() }
                        val safeSize = runCatching { partFile.length() }.getOrDefault(downloaded)
                        val eta = computeEta(safeSize, resolvedTotalBytes, currentSpeed)
                        repository.updateProgress(
                            id = entity.id,
                            downloadedBytes = safeSize,
                            totalBytes = resolvedTotalBytes,
                            speedBytesPerSec = 0L,
                            etaSeconds = eta
                        )
                    }
                }

                if (control.isCancelled()) {
                    return@withContext EngineResult.Cancelled
                }
                if (control.isPaused()) {
                    return@withContext EngineResult.Paused
                }

                val finalDiskSize = partFile.length()
                if (resolvedTotalBytes > 0L && finalDiskSize < resolvedTotalBytes) {
                    return@withContext EngineResult.RetryableError(
                        "Sambungan ditutup awal oleh pelayan pada ${FormatUtils.formatBytes(finalDiskSize)} / ${FormatUtils.formatBytes(resolvedTotalBytes)}."
                    )
                }

                onProgressUi(finalDiskSize, resolvedTotalBytes, 0L, 0L)
                return@withContext verifyAndFinalize(
                    entity.copy(totalBytes = if (resolvedTotalBytes > 0L) resolvedTotalBytes else finalDiskSize),
                    partFile,
                    control,
                    onVerifyUi
                )
            }
        } catch (e: IOException) {
            if (control.isCancelled()) return@withContext EngineResult.Cancelled
            if (control.isPaused()) return@withContext EngineResult.Paused
            return@withContext EngineResult.RetryableError(
                "Sambungan rangkaian terganggu: ${e.localizedMessage ?: e.javaClass.simpleName}"
            )
        } catch (e: Exception) {
            if (control.isCancelled()) return@withContext EngineResult.Cancelled
            if (control.isPaused()) return@withContext EngineResult.Paused
            return@withContext EngineResult.FatalError(
                "Ralat muat turun: ${e.localizedMessage ?: e.javaClass.simpleName}"
            )
        } finally {
            control.clearCall()
        }
    }

    private suspend fun verifyAndFinalize(
        entity: DownloadEntity,
        partFile: File,
        control: DownloadControlHandle,
        onVerifyUi: (percent: Int) -> Unit
    ): EngineResult {
        var actualSha256: String? = null
        var sha256Verified: Boolean? = null

        val expected = FormatUtils.normalizeSha256(entity.expectedSha256)
        if (expected != null) {
            repository.updateVerifyProgress(entity.id, 0)
            onVerifyUi(0)

            val calculated = Sha256Verifier.calculateFileSha256(
                file = partFile,
                isCancelled = { control.shouldStop() },
                onProgress = { pct ->
                    repository.updateVerifyProgress(entity.id, pct)
                    onVerifyUi(pct)
                }
            )

            if (control.isCancelled()) return EngineResult.Cancelled
            if (control.isPaused()) return EngineResult.Paused

            if (calculated == null) {
                return EngineResult.FatalError("Gagal mengira SHA-256 fail .part.")
            }

            actualSha256 = calculated
            sha256Verified = calculated.equals(expected, ignoreCase = true)

            if (sha256Verified == false) {
                return EngineResult.CorruptError(
                    message = "Pengesahan SHA-256 TIDAK SEPADAN! Fail disyaki corrupt dan tidak ditukar kepada fail akhir.",
                    actualSha256 = calculated
                )
            }
        }

        val exportPublic = repository.prefsManager.currentSettings.saveToPublicDownloads
        val exportResult = try {
            repository.storageHelper.finalizeCompletedFile(
                partFile = partFile,
                targetFileName = entity.fileName,
                exportToPublic = exportPublic
            )
        } catch (e: Exception) {
            return EngineResult.FatalError(
                "Muat turun selesai tetapi gagal menyimpan fail akhir: ${e.localizedMessage ?: "Ralat storan"}"
            )
        }

        return EngineResult.Completed(
            finalFilePath = exportResult.finalFilePath,
            finalContentUri = exportResult.finalContentUri,
            actualSha256 = actualSha256,
            sha256Verified = sha256Verified,
            note = exportResult.note
        )
    }

    private fun readTailBytes(file: File, offset: Long, length: Int): ByteArray {
        val result = ByteArray(length)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            raf.readFully(result)
        }
        return result
    }

    private fun readExactBytes(
        input: InputStream,
        length: Int,
        control: DownloadControlHandle
    ): ByteArray? {
        val out = ByteArray(length)
        var totalRead = 0
        try {
            while (totalRead < length) {
                if (control.shouldStop()) return null
                val r = input.read(out, totalRead, length - totalRead)
                if (r == -1) return null
                totalRead += r
            }
            return out
        } catch (_: EOFException) {
            return null
        }
    }

    private fun computeEta(downloaded: Long, total: Long, speedBytesPerSec: Long): Long {
        if (total <= 0L || speedBytesPerSec <= 0L) return -1L
        val remaining = (total - downloaded).coerceAtLeast(0L)
        return remaining / speedBytesPerSec
    }

    private fun classifyHttpError(code: Int, message: String): EngineResult {
        val detail = "Ralat pelayan HTTP $code${if (message.isNotBlank()) " ($message)" else ""}."
        return when (code) {
            408, 429, 500, 502, 503, 504 -> EngineResult.RetryableError(detail)
            else -> EngineResult.FatalError(detail)
        }
    }
}
