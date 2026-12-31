package com.muzrc.downloadmy.util

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import com.muzrc.downloadmy.data.AppConstants
import java.io.File
import java.io.FileInputStream
import java.io.IOException

data class StorageCheckResult(
    val availableBytes: Long,
    val requiredWithBufferBytes: Long,
    val hasEnoughSpace: Boolean,
    val warningMessage: String? = null
)

data class ExportResult(
    val finalFilePath: String,
    val finalContentUri: String?,
    val exportedToPublic: Boolean,
    val note: String? = null
)

class StorageHelper(private val context: Context) {

    /**
     * Direktori kerja .part (storan luaran khusus aplikasi).
     * Membolehkan akses terus RandomAccessFile + seek() + fd.sync() (fsync)
     * secara selamat pada Android 8 hingga Android 15 tanpa sekatan Scoped Storage.
     */
    fun getWorkingDirectory(): File {
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        val workDir = File(baseDir, "working")
        if (!workDir.exists()) {
            workDir.mkdirs()
        }
        return workDir
    }

    /**
     * Direktori siap dalaman aplikasi (digunakan sebagai sandaran jika eksport awam dimatikan
     * atau baki storan sementara tidak mencukupi untuk salinan MediaStore).
     */
    fun getAppCompletedDirectory(): File {
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        val completedDir = File(baseDir, AppConstants.PUBLIC_SUBFOLDER)
        if (!completedDir.exists()) {
            completedDir.mkdirs()
        }
        return completedDir
    }

    fun getPublicDownloadDisplayPath(): String {
        return "Download/${AppConstants.PUBLIC_SUBFOLDER}"
    }

    fun getAvailableBytes(directory: File = getWorkingDirectory()): Long {
        if (!directory.exists()) {
            directory.mkdirs()
        }
        return runCatching {
            val statFs = StatFs(directory.absolutePath)
            statFs.availableBytes
        }.getOrDefault(0L)
    }

    fun checkStorageForDownload(
        expectedFileBytes: Long,
        alreadyDownloadedBytes: Long = 0L
    ): StorageCheckResult {
        val available = getAvailableBytes(getWorkingDirectory())
        val remaining = if (expectedFileBytes > 0L) {
            (expectedFileBytes - alreadyDownloadedBytes).coerceAtLeast(0L)
        } else {
            0L
        }
        val requiredWithBuffer = remaining + AppConstants.STORAGE_BUFFER_BYTES
        val enough = if (expectedFileBytes <= 0L) {
            available > AppConstants.STORAGE_BUFFER_BYTES
        } else {
            available >= requiredWithBuffer
        }

        val warning = when {
            !enough -> {
                "Baki storan tidak mencukupi. Tersedia: ${FormatUtils.formatBytes(available)}, " +
                    "diperlukan sekitar ${FormatUtils.formatBytes(requiredWithBuffer)} (termasuk penampan 512 MB)."
            }
            expectedFileBytes >= FOUR_GB_BYTES -> {
                "Fail melebihi 4 GB. Pastikan storan destinasi bukan kad SD berformat FAT32."
            }
            else -> null
        }

        return StorageCheckResult(
            availableBytes = available,
            requiredWithBufferBytes = requiredWithBuffer,
            hasEnoughSpace = enough,
            warningMessage = warning
        )
    }

    fun allocatePartFile(fileName: String): File {
        val cleanName = FormatUtils.sanitizeFileName(fileName)
        val dir = getWorkingDirectory()
        var candidate = File(dir, "$cleanName.part")
        var counter = 1
        while (candidate.exists()) {
            val base = cleanName.substringBeforeLast('.', cleanName)
            val ext = cleanName.substringAfterLast('.', "")
            val numbered = if (ext.isNotEmpty()) "${base}_($counter).$ext" else "${base}_($counter)"
            candidate = File(dir, "$numbered.part")
            counter++
        }
        return candidate
    }

    fun resolveFinalAppFile(fileName: String): File {
        val cleanName = FormatUtils.sanitizeFileName(fileName)
        val dir = getAppCompletedDirectory()
        var candidate = File(dir, cleanName)
        var counter = 1
        while (candidate.exists()) {
            val base = cleanName.substringBeforeLast('.', cleanName)
            val ext = cleanName.substringAfterLast('.', "")
            val numbered = if (ext.isNotEmpty()) "${base}_($counter).$ext" else "${base}_($counter)"
            candidate = File(dir, numbered)
            counter++
        }
        return candidate
    }

    /**
     * Memuktamadkan fail .part yang telah selesai & disahkan SHA-256.
     * - Jika eksport awam aktif & storan mencukupi: eksport ke Download/DownloadMY
     *   (MediaStore.Downloads pada Android 10+, atau rename terus pada Android 8-9).
     * - Jika storan sempit: tukar nama terus (sifar salinan tambahan) dalam folder aplikasi.
     */
    fun finalizeCompletedFile(
        partFile: File,
        targetFileName: String,
        exportToPublic: Boolean
    ): ExportResult {
        if (!partFile.exists()) {
            throw IOException("Fail sementara .part tidak ditemui: ${partFile.absolutePath}")
        }

        val cleanName = FormatUtils.sanitizeFileName(targetFileName)
        val fileSize = partFile.length()

        if (exportToPublic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val available = getAvailableBytes(getWorkingDirectory())
                // Memerlukan ruang sementara untuk salinan ke MediaStore sebelum memadam .part
                if (available >= fileSize + EXPORT_MARGIN_BYTES) {
                    val uri = exportViaMediaStore(partFile, cleanName)
                    if (uri != null) {
                        partFile.delete()
                        return ExportResult(
                            finalFilePath = "${getPublicDownloadDisplayPath()}/$cleanName",
                            finalContentUri = uri.toString(),
                            exportedToPublic = true
                        )
                    }
                } else {
                    val appFile = moveToAppCompleted(partFile, cleanName)
                    return ExportResult(
                        finalFilePath = appFile.absolutePath,
                        finalContentUri = null,
                        exportedToPublic = false,
                        note = "Baki storan tidak cukup untuk salinan sementara ke folder awam; fail disimpan selamat dalam folder aplikasi."
                    )
                }
            } else {
                val publicResult = tryMoveToLegacyPublicDownloads(partFile, cleanName)
                if (publicResult != null) {
                    return publicResult
                }
            }
        }

        val appFile = moveToAppCompleted(partFile, cleanName)
        return ExportResult(
            finalFilePath = appFile.absolutePath,
            finalContentUri = null,
            exportedToPublic = false
        )
    }

    private fun moveToAppCompleted(partFile: File, cleanName: String): File {
        val dest = resolveFinalAppFile(cleanName)
        if (partFile.renameTo(dest)) {
            return dest
        }
        partFile.copyTo(dest, overwrite = true)
        partFile.delete()
        return dest
    }

    @Suppress("DEPRECATION")
    private fun tryMoveToLegacyPublicDownloads(partFile: File, cleanName: String): ExportResult? {
        return runCatching {
            val publicRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(publicRoot, AppConstants.PUBLIC_SUBFOLDER)
            if (!targetDir.exists()) targetDir.mkdirs()

            var dest = File(targetDir, cleanName)
            var counter = 1
            while (dest.exists()) {
                val base = cleanName.substringBeforeLast('.', cleanName)
                val ext = cleanName.substringAfterLast('.', "")
                val numbered = if (ext.isNotEmpty()) "${base}_($counter).$ext" else "${base}_($counter)"
                dest = File(targetDir, numbered)
                counter++
            }

            if (!partFile.renameTo(dest)) {
                partFile.copyTo(dest, overwrite = true)
                partFile.delete()
            }

            ExportResult(
                finalFilePath = dest.absolutePath,
                finalContentUri = null,
                exportedToPublic = true
            )
        }.getOrNull()
    }

    private fun exportViaMediaStore(sourceFile: File, cleanName: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/${AppConstants.PUBLIC_SUBFOLDER}"

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, cleanName)
            put(MediaStore.Downloads.MIME_TYPE, guessMimeType(cleanName))
            put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null

        return try {
            resolver.openOutputStream(itemUri, "w")?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(AppConstants.IO_BUFFER_SIZE)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: throw IOException("Gagal membuka output stream MediaStore")

            val doneValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(itemUri, doneValues, null, null)
            itemUri
        } catch (_: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            null
        }
    }

    fun deleteFileSafely(filePath: String?, contentUri: String? = null) {
        if (!contentUri.isNullOrBlank()) {
            runCatching {
                context.contentResolver.delete(Uri.parse(contentUri), null, null)
            }
        }
        if (!filePath.isNullOrBlank()) {
            runCatching {
                val f = File(filePath)
                if (f.exists()) f.delete()
            }
        }
    }

    private fun guessMimeType(fileName: String): String {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".iso") -> "application/x-iso9660-image"
            lower.endsWith(".zip") -> "application/zip"
            lower.endsWith(".apk") -> "application/vnd.android.package-archive"
            lower.endsWith(".gz") || lower.endsWith(".tgz") -> "application/gzip"
            lower.endsWith(".xz") -> "application/x-xz"
            lower.endsWith(".7z") -> "application/x-7z-compressed"
            else -> "application/octet-stream"
        }
    }

    companion object {
        private const val FOUR_GB_BYTES: Long = 4L * 1024L * 1024L * 1024L
        private const val EXPORT_MARGIN_BYTES: Long = 100L * 1024L * 1024L // 100 MB
    }
}
