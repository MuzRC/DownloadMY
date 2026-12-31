package com.muzrc.downloadmy.util

import android.net.Uri
import java.net.URLDecoder
import java.util.Locale

object FormatUtils {

    private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")
    private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Tidak diketahui"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
        val gb = mb / 1024.0
        if (gb < 1024.0) return String.format(Locale.US, "%.2f GB", gb)
        val tb = gb / 1024.0
        return String.format(Locale.US, "%.2f TB", tb)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0L) return "--"
        if (seconds < 60L) return "${seconds}s"
        val totalMinutes = seconds / 60L
        val remSec = seconds % 60L
        if (totalMinutes < 60L) {
            return String.format(Locale.US, "%dm %02ds", totalMinutes, remSec)
        }
        val hours = totalMinutes / 60L
        val remMin = totalMinutes % 60L
        return String.format(Locale.US, "%dj %02dm", hours, remMin)
    }

    fun normalizeSha256(input: String?): String? {
        val cleaned = input?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
        // Sokong tampalan terus daripada sha256sum.txt (contoh: "<hash>  linuxmint-xx.iso")
        val firstToken = cleaned.split(Regex("\\s+")).firstOrNull() ?: return null
        return firstToken.takeIf { SHA256_REGEX.matches(it) }
    }

    fun isValidSha256(input: String?): Boolean {
        return normalizeSha256(input) != null
    }

    fun sanitizeFileName(rawName: String): String {
        val trimmed = rawName.trim().substringAfterLast('/').substringAfterLast('\\')
        val replaced = INVALID_FILENAME_CHARS.replace(trimmed, "_")
            .trim('.')
            .trim()
        return if (replaced.isBlank()) {
            "muat_turun_${System.currentTimeMillis()}.bin"
        } else {
            replaced.take(180)
        }
    }

    fun extractFileName(url: String, contentDisposition: String? = null): String {
        // 1. Cuba baca daripada Content-Disposition (UTF-8 filename* atau filename)
        if (!contentDisposition.isNullOrBlank()) {
            val utf8Match = Regex("filename\\*\\s*=\\s*UTF-8''([^;]+)", RegexOption.IGNORE_CASE)
                .find(contentDisposition)
            if (utf8Match != null) {
                val decoded = safeUrlDecode(utf8Match.groupValues[1].trim().trim('"'))
                if (decoded.isNotBlank()) return sanitizeFileName(decoded)
            }

            val standardMatch = Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
                .find(contentDisposition)
            if (standardMatch != null) {
                val decoded = safeUrlDecode(standardMatch.groupValues[1].trim())
                if (decoded.isNotBlank()) return sanitizeFileName(decoded)
            }
        }

        // 2. Fallback kepada segmen akhir URL
        val parsed = runCatching { Uri.parse(url) }.getOrNull()
        val lastSegment = parsed?.lastPathSegment?.let { safeUrlDecode(it) }
        if (!lastSegment.isNullOrBlank() && lastSegment.contains('.')) {
            return sanitizeFileName(lastSegment)
        }

        return "fail_iso_${System.currentTimeMillis()}.iso"
    }

    private fun safeUrlDecode(value: String): String {
        return runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
    }
}
