package com.muzrc.downloadmy.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.muzrc.downloadmy.data.AppConstants
import com.muzrc.downloadmy.service.DownloadForegroundService

class DownloadActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val downloadId = intent.getLongExtra(AppConstants.EXTRA_DOWNLOAD_ID, -1L)

        when (action) {
            AppConstants.ACTION_PAUSE_DOWNLOAD -> {
                DownloadForegroundService.pauseDownload(context, downloadId)
            }
            AppConstants.ACTION_RESUME_DOWNLOAD -> {
                if (downloadId > 0L) {
                    DownloadForegroundService.resumeDownload(context, downloadId)
                }
            }
            AppConstants.ACTION_CANCEL_DOWNLOAD -> {
                DownloadForegroundService.cancelDownload(context, downloadId)
            }
        }
    }
}
