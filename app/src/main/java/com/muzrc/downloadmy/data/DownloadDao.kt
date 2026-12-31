package com.muzrc.downloadmy.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<DownloadEntity?>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE url = :url ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestByUrl(url: String): DownloadEntity?

    @Query(
        "SELECT * FROM downloads " +
            "WHERE status IN ('QUEUED', 'PROBING', 'DOWNLOADING', 'VERIFYING') " +
            "ORDER BY createdAt ASC"
    )
    suspend fun getActiveDownloads(): List<DownloadEntity>

    @Query(
        "SELECT * FROM downloads " +
            "WHERE status IN ('DOWNLOADING', 'PROBING', 'QUEUED') " +
            "ORDER BY updatedAt DESC"
    )
    suspend fun getInterruptedDownloads(): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity): Long

    @Update
    suspend fun update(entity: DownloadEntity)

    @Query(
        "UPDATE downloads SET " +
            "downloadedBytes = :downloadedBytes, " +
            "totalBytes = :totalBytes, " +
            "speedBytesPerSec = :speedBytesPerSec, " +
            "etaSeconds = :etaSeconds, " +
            "updatedAt = :updatedAt " +
            "WHERE id = :id"
    )
    suspend fun updateProgress(
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        etaSeconds: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE downloads SET " +
            "status = :status, " +
            "errorMessage = :errorMessage, " +
            "speedBytesPerSec = 0, " +
            "etaSeconds = -1, " +
            "updatedAt = :updatedAt " +
            "WHERE id = :id"
    )
    suspend fun updateStatus(
        id: Long,
        status: DownloadStatus,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE downloads SET " +
            "fileName = :fileName, " +
            "totalBytes = :totalBytes, " +
            "supportsResume = :supportsResume, " +
            "etag = :etag, " +
            "lastModified = :lastModified, " +
            "updatedAt = :updatedAt " +
            "WHERE id = :id"
    )
    suspend fun updateServerIdentity(
        id: Long,
        fileName: String,
        totalBytes: Long,
        supportsResume: Boolean,
        etag: String?,
        lastModified: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE downloads SET " +
            "status = 'VERIFYING', " +
            "verifyProgressPercent = :percent, " +
            "speedBytesPerSec = 0, " +
            "etaSeconds = -1, " +
            "updatedAt = :updatedAt " +
            "WHERE id = :id"
    )
    suspend fun updateVerifyProgress(
        id: Long,
        percent: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE downloads SET " +
            "status = :status, " +
            "finalFilePath = :finalFilePath, " +
            "finalContentUri = :finalContentUri, " +
            "actualSha256 = :actualSha256, " +
            "sha256Verified = :sha256Verified, " +
            "verifyProgressPercent = 100, " +
            "speedBytesPerSec = 0, " +
            "etaSeconds = 0, " +
            "errorMessage = :errorMessage, " +
            "updatedAt = :updatedAt " +
            "WHERE id = :id"
    )
    suspend fun markFinished(
        id: Long,
        status: DownloadStatus,
        finalFilePath: String,
        finalContentUri: String?,
        actualSha256: String?,
        sha256Verified: Boolean?,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE downloads SET " +
            "retryCount = :retryCount, " +
            "errorMessage = :errorMessage, " +
            "updatedAt = :updatedAt " +
            "WHERE id = :id"
    )
    suspend fun updateRetryInfo(
        id: Long,
        retryCount: Int,
        errorMessage: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        "UPDATE downloads SET " +
            "downloadedBytes = 0, " +
            "speedBytesPerSec = 0, " +
            "etaSeconds = -1, " +
            "actualSha256 = NULL, " +
            "sha256Verified = NULL, " +
            "verifyProgressPercent = 0, " +
            "retryCount = 0, " +
            "errorMessage = NULL, " +
            "status = 'QUEUED', " +
            "updatedAt = :updatedAt " +
            "WHERE id = :id"
    )
    suspend fun resetForRestart(
        id: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)
}
