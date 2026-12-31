package com.muzrc.downloadmy.worker

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.muzrc.downloadmy.data.DownloadRepository
import com.muzrc.downloadmy.service.DownloadForegroundService
import com.muzrc.downloadmy.service.DownloadNotificationHelper
import java.util.concurrent.TimeUnit

class DownloadResumeWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repository = DownloadRepository(applicationContext)
        val interrupted = repository.getInterruptedDownloads()
        if (interrupted.isEmpty()) {
            return Result.success()
        }

        val notifHelper = DownloadNotificationHelper(applicationContext)

        for (item in interrupted) {
            try {
                DownloadForegroundService.resumeDownload(applicationContext, item.id)
            } catch (e: Exception) {
                val restrictedByAndroid = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                if (restrictedByAndroid) {
                    notifHelper.notifyStatus(
                        downloadId = item.id,
                        title = "Sambung Semula: ${item.fileName}",
                        message = "ROM menghalang servis automatik di latar belakang. Ketik Sambung untuk teruskan dari bait terakhir.",
                        showResumeAction = true
                    )
                } else {
                    return Result.retry()
                }
            }
        }

        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "downloadmy_auto_resume_work"

        fun scheduleResume(context: Context, wifiOnly: Boolean = false) {
            val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .build()

            val request = OneTimeWorkRequestBuilder<DownloadResumeWorker>()
                .setConstraints(constraints)
                .setInitialDelay(5, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun cancelScheduledResume(context: Context) {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
