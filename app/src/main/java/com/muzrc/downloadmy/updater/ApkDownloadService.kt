package com.muzrc.downloadmy.updater

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.muzrc.downloadmy.MainActivity
import com.muzrc.downloadmy.R
import com.muzrc.downloadmy.core.HttpClientProvider
import com.muzrc.downloadmy.data.AppConstants
import com.muzrc.downloadmy.util.FormatUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Request
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Servis Foreground (dataSync) khusus untuk muat turun APK kemas kini DownloadMY.
 * - Memegang Partial WakeLock & WifiLock supaya muat turun tidak berhenti walaupun skrin padam.
 * - Melancarkan auto-install secara tidak menyekat selepas selesai untuk elak install freeze.
 */
class ApkDownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cancelledFlag = AtomicBoolean(false)
    private val activeCall = AtomicReference<Call?>(null)

    private var downloadJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureUpdaterChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DOWNLOAD_UPDATE -> {
                val url = intent.getStringExtra(EXTRA_UPDATE_URL).orEmpty().trim()
                val version = intent.getStringExtra(EXTRA_UPDATE_VERSION).orEmpty().ifBlank { "Baharu" }
                if (url.isBlank()) {
                    stopServiceCleanly()
                    return START_NOT_STICKY
                }
                if (downloadJob?.isActive == true) {
                    return START_NOT_STICKY
                }

                cancelledFlag.set(false)
                promoteToForeground(
                    buildProgressNotification(
                        versionLabel = version,
                        downloadedBytes = 0L,
                        totalBytes = -1L,
                        speedBytesPerSec = 0L
                    )
                )
                startApkDownload(url, version)
            }

            ACTION_CANCEL_UPDATE -> {
                cancelledFlag.set(true)
                activeCall.get()?.cancel()
                downloadJob?.cancel()
                runCatching { ApkInstaller.getPartApkFile(applicationContext).delete() }
                UpdateManager.onDownloadCancelled(applicationContext)
                stopServiceCleanly()
            }

            else -> {
                if (downloadJob?.isActive != true) {
                    stopServiceCleanly()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        cancelledFlag.set(true)
        activeCall.get()?.cancel()
        UpdateManager.onDownloadFailed(
            applicationContext,
            "Had masa servis Android dicapai semasa muat turun kemas kini. Sila cuba semula."
        )
        releaseLocks()
        stopSelf(startId)
    }

    override fun onDestroy() {
        cancelledFlag.set(true)
        activeCall.get()?.cancel()
        releaseLocks()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startApkDownload(url: String, versionLabel: String) {
        UpdateManager.onDownloadStarted(versionLabel)

        downloadJob = serviceScope.launch {
            acquireLocks()
            val partFile = ApkInstaller.getPartApkFile(applicationContext)
            val finalFile = ApkInstaller.getTargetApkFile(applicationContext)

            try {
                if (partFile.exists()) partFile.delete()

                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", HttpClientProvider.userAgent)
                    .header("Accept-Encoding", "identity")
                    .get()
                    .build()

                val call = HttpClientProvider.client.newCall(request)
                activeCall.set(call)

                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Pelayan membalas HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("Respons APK kosong.")
                    val totalBytes = body.contentLength()
                    val input = body.byteStream()

                    var downloaded = 0L
                    var windowStart = System.currentTimeMillis()
                    var windowBytes = 0L
                    var speed = 0L
                    var lastNotifTime = 0L
                    val buffer = ByteArray(AppConstants.IO_BUFFER_SIZE)

                    FileOutputStream(partFile).use { fos ->
                        while (true) {
                            if (cancelledFlag.get()) break
                            val read = input.read(buffer)
                            if (read == -1) break

                            fos.write(buffer, 0, read)
                            downloaded += read.toLong()
                            windowBytes += read.toLong()

                            val now = System.currentTimeMillis()
                            val elapsed = now - windowStart
                            if (elapsed >= 1000L) {
                                speed = (windowBytes * 1000L) / elapsed
                                windowStart = now
                                windowBytes = 0L
                            }

                            if (now - lastNotifTime >= 400L) {
                                lastNotifTime = now
                                UpdateManager.onDownloadProgress(downloaded, totalBytes, speed)
                                updateProgressNotification(
                                    buildProgressNotification(versionLabel, downloaded, totalBytes, speed)
                                )
                            }
                        }
                        fos.flush()
                        runCatching { fos.fd.sync() }
                    }

                    if (cancelledFlag.get()) {
                        runCatching { partFile.delete() }
                        UpdateManager.onDownloadCancelled(applicationContext)
                        return@launch
                    }

                    if (totalBytes > 0L && downloaded < totalBytes) {
                        runCatching { partFile.delete() }
                        throw IOException("Muat turun APK terhenti awal (${FormatUtils.formatBytes(downloaded)} / ${FormatUtils.formatBytes(totalBytes)}).")
                    }

                    if (finalFile.exists()) finalFile.delete()
                    val moved = partFile.renameTo(finalFile)
                    if (!moved) {
                        partFile.copyTo(finalFile, overwrite = true)
                        partFile.delete()
                    }

                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                    val isScreenInteractive = pm?.isInteractive ?: true

                    if (isScreenInteractive && ApkInstaller.canRequestPackageInstalls(applicationContext)) {
                        UpdateManager.onDownloadCompleted(
                            apkPath = finalFile.absolutePath,
                            pendingAutoInstall = false,
                            message = "Muat turun v$versionLabel selesai — membuka pemasang APK..."
                        )
                        postReadyToInstallNotification(versionLabel, finalFile)
                        // Laksana auto-install pada MainLooper secara tidak menyekat (elak install freeze)
                        mainHandler.post {
                            val launch = ApkInstaller.launchInstall(applicationContext, finalFile)
                            if (launch is InstallLaunchResult.Failed) {
                                UpdateManager.onDownloadCompleted(
                                    apkPath = finalFile.absolutePath,
                                    pendingAutoInstall = true,
                                    message = "APK v$versionLabel sedia. Ketik 'Pasang APK Tersimpan' atau notifikasi untuk pasang."
                                )
                            }
                        }
                    } else {
                        // Skrin padam atau izin pasang belum diberi — tandakan auto-install bila pengguna kembali ke aplikasi
                        UpdateManager.onDownloadCompleted(
                            apkPath = finalFile.absolutePath,
                            pendingAutoInstall = true,
                            message = if (!ApkInstaller.canRequestPackageInstalls(applicationContext)) {
                                "APK v$versionLabel siap. Benarkan pemasangan aplikasi tidak diketahui lalu ketik 'Pasang APK Tersimpan'."
                            } else {
                                "APK v$versionLabel siap dimuat turun semasa skrin padam. Ketik notifikasi atau buka aplikasi untuk pasang."
                            }
                        )
                        postReadyToInstallNotification(versionLabel, finalFile)
                    }
                }
            } catch (e: Exception) {
                runCatching { partFile.delete() }
                if (cancelledFlag.get()) {
                    UpdateManager.onDownloadCancelled(applicationContext)
                } else {
                    UpdateManager.onDownloadFailed(
                        applicationContext,
                        "Muat turun kemas kini gagal: ${e.localizedMessage ?: "Ralat rangkaian"}"
                    )
                }
            } finally {
                activeCall.set(null)
                releaseLocks()
                stopServiceCleanly()
            }
        }
    }

    private fun ensureUpdaterChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val progressChannel = NotificationChannel(
            AppConstants.CHANNEL_UPDATER_ID,
            getString(R.string.notif_channel_updater_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_updater_desc)
            setShowBadge(false)
        }
        val readyChannel = NotificationChannel(
            CHANNEL_UPDATER_READY_ID,
            "Kemas Kini Sedia Dipasang",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifikasi pemasangan automatik apabila muat turun APK selesai"
        }
        manager.createNotificationChannel(progressChannel)
        manager.createNotificationChannel(readyChannel)
    }

    private fun buildProgressNotification(
        versionLabel: String,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long
    ): Notification {
        val percent = if (totalBytes > 0L) {
            ((downloadedBytes.toDouble() / totalBytes.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else {
            0
        }
        val indeterminate = totalBytes <= 0L

        val text = if (totalBytes > 0L) {
            "${FormatUtils.formatBytes(downloadedBytes)} / ${FormatUtils.formatBytes(totalBytes)} • ${FormatUtils.formatSpeed(speedBytesPerSec)}"
        } else {
            "Memuat turun... ${FormatUtils.formatBytes(downloadedBytes)}"
        }

        val cancelIntent = Intent(this, ApkDownloadService::class.java).apply {
            action = ACTION_CANCEL_UPDATE
        }
        val cancelPi = PendingIntent.getService(
            this,
            901,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openAppPi = PendingIntent.getActivity(
            this,
            902,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, AppConstants.CHANNEL_UPDATER_ID)
            .setSmallIcon(R.drawable.ic_notif_download)
            .setContentTitle("Memuat Turun DownloadMY v$versionLabel")
            .setContentText(text)
            .setContentIntent(openAppPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, percent, indeterminate)
            .addAction(0, "Batal", cancelPi)
            .build()
    }

    private fun postReadyToInstallNotification(versionLabel: String, apkFile: java.io.File) {
        if (!canPostNotifications()) return

        val tapIntent = if (ApkInstaller.canRequestPackageInstalls(applicationContext)) {
            runCatching { ApkInstaller.createInstallIntent(applicationContext, apkFile) }
                .getOrElse {
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                }
        } else {
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }

        val tapPi = PendingIntent.getActivity(
            this,
            903,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, CHANNEL_UPDATER_READY_ID)
            .setSmallIcon(R.drawable.ic_notif_download)
            .setContentTitle("DownloadMY v$versionLabel Sedia Dipasang")
            .setContentText("Muat turun selesai. Ketik untuk memasang kemas kini.")
            .setContentIntent(tapPi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIF_READY_ID, notif)
        }
    }

    private fun updateProgressNotification(notification: Notification) {
        if (!canPostNotifications()) return
        runCatching {
            NotificationManagerCompat.from(this).notify(AppConstants.NOTIF_UPDATER_ID, notification)
        }
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun promoteToForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                AppConstants.NOTIF_UPDATER_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(AppConstants.NOTIF_UPDATER_ID, notification)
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
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DownloadMY::UpdaterWakeLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(30L * 60L * 1000L)
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "DownloadMY::UpdaterWifiLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
    }

    companion object {
        private const val ACTION_DOWNLOAD_UPDATE = "com.muzrc.downloadmy.ACTION_DOWNLOAD_UPDATE"
        private const val ACTION_CANCEL_UPDATE = "com.muzrc.downloadmy.ACTION_CANCEL_UPDATE"
        private const val EXTRA_UPDATE_URL = "extra_update_url"
        private const val EXTRA_UPDATE_VERSION = "extra_update_version"
        private const val CHANNEL_UPDATER_READY_ID = "downloadmy_updater_ready_channel"
        private const val NOTIF_READY_ID = 1003

        fun startUpdateDownload(context: Context, downloadUrl: String, versionLabel: String) {
            val intent = Intent(context, ApkDownloadService::class.java).apply {
                action = ACTION_DOWNLOAD_UPDATE
                putExtra(EXTRA_UPDATE_URL, downloadUrl)
                putExtra(EXTRA_UPDATE_VERSION, versionLabel)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancelUpdateDownload(context: Context) {
            val intent = Intent(context, ApkDownloadService::class.java).apply {
                action = ACTION_CANCEL_UPDATE
            }
            context.startService(intent)
        }
    }
}
