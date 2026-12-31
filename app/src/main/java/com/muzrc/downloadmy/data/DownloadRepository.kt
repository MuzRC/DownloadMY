package com.muzrc.downloadmy.data

import android.content.Context
import com.muzrc.downloadmy.util.FormatUtils
import com.muzrc.downloadmy.util.StorageHelper
import kotlinx.coroutines.flow.Flow
import java.io.File

class DownloadRepository(context: Context) {

    private val appContext = context.applicationContext
    private val dao: DownloadDao = DownloadDatabase.getInstance(appContext).downloadDao()
    val storageHelper = StorageHelper(appContext)
    val prefsManager = PrefsManager(appContext)

    fun observeAll(): Flow<List<DownloadEntity>> = dao.observeAll()

    fun observeById(id: Long): Flow<DownloadEntity?> = dao.observeById(id)

    suspend fun getById(id: Long): DownloadEntity? = dao.getById(id)

    suspend fun getLatestByUrl(url: String): DownloadEntity? = dao.getLatestByUrl(url)

    suspend fun getActiveDownloads(): List<DownloadEntity> = dao.getActiveDownloads()

    suspend fun getInterruptedDownloads(): List<DownloadEntity> = dao.getInterruptedDownloads()

    suspend fun createDownload(
        url: String,
        suggestedFileName: String,
        totalBytes: Long,
        supportsResume: Boolean,
        etag: String?,
        lastModified: String?,
        expectedSha256: String?
    ): DownloadEntity {
        val cleanName = FormatUtils.sanitizeFileName(suggestedFileName)
        val partFile = storageHelper.allocatePartFile(cleanName)
        val cleanSha = FormatUtils.normalizeSha256(expectedSha256)

        val entity = DownloadEntity(
            url = url.trim(),
            fileName = cleanName,
            partFilePath = partFile.absolutePath,
            finalFilePath = "",
            totalBytes = totalBytes,
            downloadedBytes = 0L,
            supportsResume = supportsResume,
            etag = etag,
            lastModified = lastModified,
            expectedSha256 = cleanSha,
            status = DownloadStatus.QUEUED
        )
        val insertedId = dao.insert(entity)
        return entity.copy(id = insertedId)
    }

    suspend fun updateProgress(
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        etaSeconds: Long
    ) {
        dao.updateProgress(id, downloadedBytes, totalBytes, speedBytesPerSec, etaSeconds)
    }

    suspend fun updateStatus(
        id: Long,
        status: DownloadStatus,
        errorMessage: String? = null
    ) {
        dao.updateStatus(id, status, errorMessage)
    }

    suspend fun updateServerIdentity(
        id: Long,
        fileName: String,
        totalBytes: Long,
        supportsResume: Boolean,
        etag: String?,
        lastModified: String?
    ) {
        dao.updateServerIdentity(id, fileName, totalBytes, supportsResume, etag, lastModified)
    }

    suspend fun updateVerifyProgress(id: Long, percent: Int) {
        dao.updateVerifyProgress(id, percent.coerceIn(0, 100))
    }

    suspend fun markFinished(
        id: Long,
        status: DownloadStatus,
        finalFilePath: String,
        finalContentUri: String?,
        actualSha256: String?,
        sha256Verified: Boolean?,
        errorMessage: String? = null
    ) {
        dao.markFinished(
            id = id,
            status = status,
            finalFilePath = finalFilePath,
            finalContentUri = finalContentUri,
            actualSha256 = actualSha256,
            sha256Verified = sha256Verified,
            errorMessage = errorMessage
        )
    }

    suspend fun updateRetryInfo(id: Long, retryCount: Int, errorMessage: String?) {
        dao.updateRetryInfo(id, retryCount, errorMessage)
    }

    suspend fun prepareRestartFromScratch(id: Long) {
        val existing = dao.getById(id) ?: return
        runCatching {
            val part = File(existing.partFilePath)
            if (part.exists()) part.delete()
        }
        dao.resetForRestart(id)
    }

    suspend fun deleteDownload(id: Long, deleteCompletedFile: Boolean = false) {
        val existing = dao.getById(id)
        if (existing != null) {
            storageHelper.deleteFileSafely(existing.partFilePath)
            if (deleteCompletedFile) {
                storageHelper.deleteFileSafely(existing.finalFilePath, existing.finalContentUri)
            }
        }
        dao.deleteById(id)
    }
}
