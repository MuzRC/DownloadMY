package com.muzrc.downloadmy.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val url: String,
    val fileName: String,
    val partFilePath: String,
    val finalFilePath: String,
    val finalContentUri: String? = null,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val supportsResume: Boolean = false,
    val etag: String? = null,
    val lastModified: String? = null,
    val expectedSha256: String? = null,
    val actualSha256: String? = null,
    val sha256Verified: Boolean? = null,
    val verifyProgressPercent: Int = 0,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val errorMessage: String? = null,
    val retryCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun progressFraction(): Float {
        if (totalBytes <= 0L) return 0f
        return (downloadedBytes.toDouble() / totalBytes.toDouble())
            .coerceIn(0.0, 1.0)
            .toFloat()
    }

    fun progressPercent(): Int {
        if (totalBytes <= 0L) return 0
        return ((downloadedBytes.toDouble() / totalBytes.toDouble()) * 100.0)
            .coerceIn(0.0, 100.0)
            .toInt()
    }

    fun hasExpectedSha256(): Boolean = !expectedSha256.isNullOrBlank()
}
