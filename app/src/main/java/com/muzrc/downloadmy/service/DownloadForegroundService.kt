package com.muzrc.downloadmy.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.muzrc.downloadmy.core.DownloadControlHandle
import com.muzrc.downloadmy.core.EngineResult
import com.muzrc.downloadmy.core.ResumableHttpEngine
import com.muzrc.downloadmy.data.AppConstants
import com.muzrc.downloadmy.data.DownloadEntity
import com.muzrc.downloadmy.data.DownloadRepository
import com.muzrc.downloadmy.data.DownloadStatus
import com.muzrc.downloadmy.worker.DownloadResumeWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: DownloadRepository
    private lateinit var engine: ResumableHttpEngine
    private lateinit var notifHelper: DownloadNotificationHelper

    private val pendingQueue = ConcurrentLinkedQueue<Long>()
    private val activeHandles = ConcurrentHashMap<Long, DownloadControlHandle>()
    private val isProcessingQueue = AtomicBoolean(false)

    @Volatile
    private var currentDownloadId: Long = -1L

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        repository = DownloadRepository(applicationContext)
        engine = ResumableHttpEngine(repository)
        notifHelper = DownloadNotificationHelper(applicationContext)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val downloadId = intent?.getLongExtra(AppConstants.EXTRA_DOWNLOAD_ID, -1L) ?: -1L

        when (action) {
            AppConstants.ACTION_START_DOWNLOAD,
            AppConstants.ACTION_RESUME_DOWNLOAD -> {
                promoteToForeground(notifHelper.buildPreparingNotification())
                if (downloadId > 0L) {
                    enqueueDownload(downloadId)
                } else {
                    serviceScope.launch {
                        val interrupted = repository.getInterruptedDownloads()
                        if (interrupted.isEmpty()) {
                            stopServiceCleanly()
                        } else {
                            interrupted.forEach { enqueueDownload(it.id) }
                        }
                    }
                }
            }

            AppConstants.ACTION_PAUSE_DOWNLOAD -> {
                handlePauseRequest(downloadId)
            }

            AppConstants.ACTION_CANCEL_DOWNLOAD -> {
                handleCancelRequest(downloadId)
            }

            else -> {
                if (!isProcessingQueue.get() && pendingQueue.isEmpty()) {
                    stopServiceCleanly()
                }
            }
        }

        return START_NOT_STICKY
    }

    /**
     * Pengendalian had masa dataSync pada Android 15+ (API 35).
     * Menjeda dengan selamat (fsync selesai) dan menjadualkan WorkManager tanpa crash.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        val targetId = currentDownloadId
        activeHandles.values.forEach { it.requestPause() }

        serviceScope.launch {
            if (targetId > 0L) {
                val item = repository.getById(targetId)
                repository.updateStatus(
                    id = targetId,
                    status = DownloadStatus.PAUSED,
                    errorMessage = "Had masa servis latar belakang Android dicapai. Ketik Sambung untuk meneruskan dari bait terakhir."
                )
                notifHelper.notifyStatus(
                    downloadId = targetId,
                    title = item?.fileName ?: "Muat Turun Dijeda",
                    message = "Had masa servis Android dicapai. Progres telah disimpan selamat (fsync). Ketik Sambung.",
                    showResumeAction = true
                )
            }
            DownloadResumeWorker.scheduleResume(
                applicationContext,
                wifiOnly = repository.prefsManager.currentSettings.wifiOnlyAutoResume
            )
            releaseLocks()
            stopSelf(startId)
        }
    }

    override fun onDestroy() {
        activeHandles.values.forEach { it.requestPause() }
        releaseLocks()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun enqueueDownload(downloadId: Long) {
        if (downloadId <= 0L) return
        if (currentDownloadId == downloadId || pendingQueue.contains(downloadId)) return
        pendingQueue.offer(downloadId)
        triggerQueueProcessor()
    }

    private fun triggerQueueProcessor() {
        if (!isProcessingQueue.compareAndSet(false, true)) return

        serviceScope.launch {
            acquireLocks()
            try {
                while (true) {
                    val nextId = pendingQueue.poll() ?: break
                    processSingleDownload(nextId)
                }
            } finally {
                currentDownloadId = -1L
                isProcessingQueue.set(false)
                releaseLocks()
                if (pendingQueue.isEmpty()) {
                    stopServiceCleanly()
                } else {
                    triggerQueueProcessor()
                }
            }
        }
    }

    private suspend fun processSingleDownload(downloadId: Long) {
        var entity = repository.getById(downloadId) ?: return
        if (entity.status == DownloadStatus.COMPLETED) return

        currentDownloadId = downloadId
        val maxRetries = repository.prefsManager.currentSettings.maxAutoRetry
        var attempt = 0

        while (true) {
            entity = repository.getById(downloadId) ?: return
            val handle = DownloadControlHandle()
            activeHandles[downloadId] = handle

            notifHelper.updateForegroundNotification(
                notifHelper.buildActiveNotification(
                    downloadId = entity.id,
                    fileName = entity.fileName,
                    downloadedBytes = entity.downloadedBytes,
                    totalBytes = entity.totalBytes,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L
                )
            )

            val result = try {
                engine.execute(
                    initialEntity = entity,
                    control = handle,
                    onProgressUi = { downloaded, total, speed, eta ->
                        notifHelper.updateForegroundNotification(
                            notifHelper.buildActiveNotification(
                                downloadId = entity.id,
                                fileName = entity.fileName,
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                speedBytesPerSec = speed,
                                etaSeconds = eta
                            )
                        )
                    },
                    onVerifyUi = { percent ->
                        notifHelper.updateForegroundNotification(
                            notifHelper.buildActiveNotification(
                                downloadId = entity.id,
                                fileName = entity.fileName,
                                downloadedBytes = entity.totalBytes,
                                totalBytes = entity.totalBytes,
                                speedBytesPerSec = 0L,
                                etaSeconds = 0L,
                                isVerifying = true,
                                verifyPercent = percent
                            )
                        )
                    }
                )
            } finally {
                activeHandles.remove(downloadId)
            }

            when (result) {
                is EngineResult.Completed -> {
                    repository.markFinished(
                        id = entity.id,
                        status = DownloadStatus.COMPLETED,
                        finalFilePath = result.finalFilePath,
                        finalContentUri = result.finalContentUri,
                        actualSha256 = result.actualSha256,
                        sha256Verified = result.sha256Verified,
                        errorMessage = result.note
                    )
                    val verifyNote = when (result.sha256Verified) {
                        true -> "Disahkan SAH (SHA-256 sepadan)."
                        else -> "Fail siap disimpan di ${result.finalFilePath}"
                    }
                    notifHelper.notifyStatus(
                        downloadId = entity.id,
                        title = "Selesai: ${entity.fileName}",
                        message = verifyNote,
                        showResumeAction = false
                    )
                    return
                }

                is EngineResult.Paused -> {
                    repository.updateStatus(entity.id, DownloadStatus.PAUSED, null)
                    return
                }

                is EngineResult.Cancelled -> {
                    repository.storageHelper.deleteFileSafely(entity.partFilePath)
                    repository.updateStatus(entity.id, DownloadStatus.CANCELLED, "Dibatalkan oleh pengguna.")
                    return
                }

                is EngineResult.CorruptError -> {
                    repository.markFinished(
                        id = entity.id,
                        status = DownloadStatus.CORRUPT,
                        finalFilePath = "",
                        finalContentUri = null,
                        actualSha256 = result.actualSha256,
                        sha256Verified = false,
                        errorMessage = result.message
                    )
                    notifHelper.notifyStatus(
                        downloadId = entity.id,
                        title = "Amaran Corrupt: ${entity.fileName}",
                        message = result.message,
                        showResumeAction = false
                    )
                    return
                }

                is EngineResult.FatalError -> {
                    repository.updateStatus(entity.id, DownloadStatus.FAILED, result.message)
                    notifHelper.notifyStatus(
                        downloadId = entity.id,
                        title = "Ralat: ${entity.fileName}",
                        message = result.message,
                        showResumeAction = true
                    )
                    return
                }

                is EngineResult.RetryableError -> {
                    attempt++
                    repository.updateRetryInfo(entity.id, attempt, result.message)

                    if (attempt <= maxRetries) {
                        val backoffMs = (attempt * 3000L).coerceAtMost(15000L)
                        notifHelper.updateForegroundNotification(
                            notifHelper.buildPreparingNotification(
                                title = entity.fileName,
                                subtitle = "Talian terganggu — cuba sambung semula ($attempt/$maxRetries)..."
                            )
                        )
                        delay(backoffMs)
                        // Semak jika pengguna tekan Jeda/Batal semasa menunggu retry
                        val fresh = repository.getById(downloadId)
                        if (fresh == null || fresh.status == DownloadStatus.PAUSED || fresh.status == DownloadStatus.CANCELLED) {
                            return
                        }
                    } else {
                        // Serah kepada WorkManager supaya auto-resume apabila internet pulih
                        repository.updateStatus(
                            id = entity.id,
                            status = DownloadStatus.FAILED,
                            errorMessage = "${result.message} (Menunggu rangkaian pulih untuk auto-sambung)"
                        )
                        DownloadResumeWorker.scheduleResume(
                            applicationContext,
                            wifiOnly = repository.prefsManager.currentSettings.wifiOnlyAutoResume
                        )
                        notifHelper.notifyStatus(
                            downloadId = entity.id,
                            title = "Talian Terputus: ${entity.fileName}",
                            message = "Progres disimpan selamat. Ketik Sambung atau tunggu rangkaian pulih.",
                            showResumeAction = true
                        )
                        return
                    }
                }
            }
        }
    }

    private fun handlePauseRequest(downloadId: Long) {
        val targetId = if (downloadId > 0L) downloadId else currentDownloadId
        if (targetId > 0L) {
            pendingQueue.remove(targetId)
            activeHandles[targetId]?.requestPause()
            serviceScope.launch {
                repository.updateStatus(targetId, DownloadStatus.PAUSED, null)
            }
        }
        if (activeHandles.isEmpty() && pendingQueue.isEmpty()) {
            stopServiceCleanly()
        }
    }

    private fun handleCancelRequest(downloadId: Long) {
        val targetId = if (downloadId > 0L) downloadId else currentDownloadId
        if (targetId > 0L) {
            pendingQueue.remove(targetId)
            val active = activeHandles[targetId]
            if (active != null) {
                active.requestCancel()
            } else {
                serviceScope.launch {
                    val entity = repository.getById(targetId)
                    if (entity != null) {
                        repository.storageHelper.deleteFileSafely(entity.partFilePath)
                        repository.updateStatus(targetId, DownloadStatus.CANCELLED, "Dibatalkan oleh pengguna.")
                    }
                }
            }
        }
        if (activeHandles.isEmpty() && pendingQueue.isEmpty()) {
            stopServiceCleanly()
        }
    }

    private fun promoteToForeground(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                AppConstants.NOTIF_DOWNLOAD_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(AppConstants.NOTIF_DOWNLOAD_ID, notification)
        }
    }

    private fun stopServiceCleanly() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DownloadMY::IsoDownloadWakeLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                // Had keselamatan 4 jam; diperbaharui pada sesi baharu
                wakeLock?.acquire(4L * 60L * 60L * 1000L)
            }
        }

        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(lockMode, "DownloadMY::IsoDownloadWifiLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
    }

    companion object {
        fun startDownload(context: Context, downloadId: Long) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = AppConstants.ACTION_START_DOWNLOAD
                putExtra(AppConstants.EXTRA_DOWNLOAD_ID, downloadId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun resumeDownload(context: Context, downloadId: Long) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = AppConstants.ACTION_RESUME_DOWNLOAD
                putExtra(AppConstants.EXTRA_DOWNLOAD_ID, downloadId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pauseDownload(context: Context, downloadId: Long) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = AppConstants.ACTION_PAUSE_DOWNLOAD
                putExtra(AppConstants.EXTRA_DOWNLOAD_ID, downloadId)
            }
            context.startService(intent)
        }

        fun cancelDownload(context: Context, downloadId: Long) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = AppConstants.ACTION_CANCEL_DOWNLOAD
                putExtra(AppConstants.EXTRA_DOWNLOAD_ID, downloadId)
            }
            context.startService(intent)
        }
    }
}
