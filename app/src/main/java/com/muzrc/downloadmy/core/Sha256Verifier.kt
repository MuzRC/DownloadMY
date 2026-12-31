package com.muzrc.downloadmy.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest

object Sha256Verifier {

    private const val VERIFY_BUFFER_SIZE = 256 * 1024 // 256 KB untuk fail 3GB+

    suspend fun calculateFileSha256(
        file: File,
        isCancelled: () -> Boolean = { false },
        onProgress: suspend (percent: Int) -> Unit = {}
    ): String? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        val totalBytes = file.length()
        FileInputStream(file).use { input ->
            digestStream(input, totalBytes, isCancelled, onProgress)
        }
    }

    suspend fun calculateUriSha256(
        context: Context,
        uriString: String,
        knownTotalBytes: Long = -1L,
        isCancelled: () -> Boolean = { false },
        onProgress: suspend (percent: Int) -> Unit = {}
    ): String? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        val resolver = context.contentResolver
        val totalBytes = if (knownTotalBytes > 0L) {
            knownTotalBytes
        } else {
            runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            }.getOrDefault(-1L)
        }

        resolver.openInputStream(uri)?.use { input ->
            digestStream(input, totalBytes, isCancelled, onProgress)
        }
    }

    private suspend fun digestStream(
        input: InputStream,
        totalBytes: Long,
        isCancelled: () -> Boolean,
        onProgress: suspend (percent: Int) -> Unit
    ): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(VERIFY_BUFFER_SIZE)
        var processed = 0L
        var lastReportedPercent = -1
        var lastReportTime = 0L

        onProgress(0)

        while (true) {
            if (isCancelled()) return null
            val read = input.read(buffer)
            if (read == -1) break
            digest.update(buffer, 0, read)
            processed += read.toLong()

            if (totalBytes > 0L) {
                val percent = ((processed.toDouble() / totalBytes.toDouble()) * 100.0)
                    .toInt()
                    .coerceIn(0, 100)
                val now = System.currentTimeMillis()
                if (percent != lastReportedPercent && (now - lastReportTime >= 200L || percent == 100)) {
                    lastReportedPercent = percent
                    lastReportTime = now
                    onProgress(percent)
                }
            }
        }

        onProgress(100)
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
