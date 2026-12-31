package com.muzrc.downloadmy.core

import com.muzrc.downloadmy.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response

data class ProbeResult(
    val isSuccess: Boolean,
    val finalUrl: String,
    val fileName: String,
    val totalBytes: Long,
    val supportsResume: Boolean,
    val etag: String?,
    val lastModified: String?,
    val httpCode: Int = 0,
    val errorMessage: String? = null
)

object HttpProbeClient {

    private val CONTENT_RANGE_TOTAL_REGEX = Regex("""bytes\s+\d+-\d+/(\d+|\*)""", RegexOption.IGNORE_CASE)

    /**
     * Menguji pautan mirror sebelum muat turun dimulakan:
     * 1. Hantar GET dengan Range: bytes=0-0 (paling tepat untuk kesan sokongan 206 Partial Content).
     * 2. Jika pelayan tolak 206 / balas 405/416, buat sandaran HEAD.
     */
    suspend fun probe(rawUrl: String): ProbeResult = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
            !cleanUrl.startsWith("https://", ignoreCase = true)
        ) {
            return@withContext ProbeResult(
                isSuccess = false,
                finalUrl = cleanUrl,
                fileName = FormatUtils.extractFileName(cleanUrl),
                totalBytes = -1L,
                supportsResume = false,
                etag = null,
                lastModified = null,
                errorMessage = "URL tidak sah. Mesti bermula dengan http:// atau https://"
            )
        }

        // Langkah 1: GET Range: bytes=0-0
        val rangeResult = runCatching {
            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", HttpClientProvider.userAgent)
                .header("Range", "bytes=0-0")
                .header("Accept-Encoding", "identity")
                .get()
                .build()

            HttpClientProvider.client.newCall(req).execute().use { response ->
                parseResponse(cleanUrl, response, requestedRange = true)
            }
        }

        val first = rangeResult.getOrNull()
        if (first != null && first.isSuccess) {
            return@withContext first
        }

        // Langkah 2: Sandaran HEAD jika Range gagal dengan kod tertentu
        val headResult = runCatching {
            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", HttpClientProvider.userAgent)
                .header("Accept-Encoding", "identity")
                .head()
                .build()

            HttpClientProvider.client.newCall(req).execute().use { response ->
                parseResponse(cleanUrl, response, requestedRange = false)
            }
        }

        headResult.getOrNull()?.takeIf { it.isSuccess }
            ?: first
            ?: ProbeResult(
                isSuccess = false,
                finalUrl = cleanUrl,
                fileName = FormatUtils.extractFileName(cleanUrl),
                totalBytes = -1L,
                supportsResume = false,
                etag = null,
                lastModified = null,
                errorMessage = rangeResult.exceptionOrNull()?.localizedMessage
                    ?: headResult.exceptionOrNull()?.localizedMessage
                    ?: "Gagal menyambung ke pelayan."
            )
    }

    fun parseTotalBytesFromContentRange(contentRange: String?): Long {
        if (contentRange.isNullOrBlank()) return -1L
        val match = CONTENT_RANGE_TOTAL_REGEX.find(contentRange.trim()) ?: return -1L
        val totalToken = match.groupValues[1]
        if (totalToken == "*") return -1L
        return totalToken.toLongOrNull() ?: -1L
    }

    private fun parseResponse(
        originalUrl: String,
        response: Response,
        requestedRange: Boolean
    ): ProbeResult {
        val code = response.code
        val finalUrl = response.request.url.toString().ifBlank { originalUrl }
        val disposition = response.header("Content-Disposition")
        val fileName = FormatUtils.extractFileName(finalUrl, disposition)
        val etag = response.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
        val lastModified = response.header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }
        val acceptRanges = response.header("Accept-Ranges")?.trim().orEmpty()

        if (code != 200 && code != 206) {
            return ProbeResult(
                isSuccess = false,
                finalUrl = finalUrl,
                fileName = fileName,
                totalBytes = -1L,
                supportsResume = false,
                etag = etag,
                lastModified = lastModified,
                httpCode = code,
                errorMessage = "Pelayan membalas ralat HTTP $code (${response.message.ifBlank { "Tidak berjaya" }})."
            )
        }

        val supportsResume = (code == 206) || acceptRanges.equals("bytes", ignoreCase = true)
        val totalBytes = if (code == 206) {
            val fromRange = parseTotalBytesFromContentRange(response.header("Content-Range"))
            if (fromRange > 0L) fromRange else response.header("Content-Length")?.toLongOrNull() ?: -1L
        } else {
            val cl = response.header("Content-Length")?.toLongOrNull() ?: -1L
            // Jika requestedRange = true dan balas 200 OK, Content-Length ialah saiz penuh fail
            if (cl > 0L) cl else -1L
        }

        // Pastikan badan tindak balas tidak dimuat turun jika 200 OK besar
        if (requestedRange && code == 200) {
            runCatching { response.close() }
        }

        return ProbeResult(
            isSuccess = true,
            finalUrl = finalUrl,
            fileName = fileName,
            totalBytes = totalBytes,
            supportsResume = supportsResume,
            etag = etag,
            lastModified = lastModified,
            httpCode = code
        )
    }
}
