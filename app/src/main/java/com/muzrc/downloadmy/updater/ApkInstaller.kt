package com.muzrc.downloadmy.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.FileProvider
import com.muzrc.downloadmy.BuildConfig
import java.io.File
import java.util.concurrent.atomic.AtomicLong

sealed class InstallLaunchResult {
    data object Launched : InstallLaunchResult()
    data object PermissionRequired : InstallLaunchResult()
    data object Throttled : InstallLaunchResult()
    data class Failed(val reason: String) : InstallLaunchResult()
}

object ApkInstaller {

    private const val UPDATES_SUBDIR = "updates"
    private const val APK_FILE_NAME = "DownloadMY-update.apk"
    private const val PART_FILE_NAME = "DownloadMY-update.apk.part"
    private const val MIN_VALID_APK_BYTES = 100_000L
    private const val LAUNCH_COOLDOWN_MS = 2_000L

    private val lastLaunchElapsedMs = AtomicLong(0L)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun getUpdatesDir(context: Context): File {
        val dir = File(context.applicationContext.cacheDir, UPDATES_SUBDIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getTargetApkFile(context: Context): File = File(getUpdatesDir(context), APK_FILE_NAME)

    fun getPartApkFile(context: Context): File = File(getUpdatesDir(context), PART_FILE_NAME)

    /**
     * Mengembalikan fail APK tersimpan jika sah dan lebih baharu daripada versi dipasang.
     * Jika APK sudah lapuk (telah dipasang), ia dipadam automatik untuk jimat ruang cache.
     */
    fun getValidSavedApk(context: Context): File? {
        val apk = getTargetApkFile(context)
        if (!apk.exists() || apk.length() < MIN_VALID_APK_BYTES) {
            return null
        }

        val archiveVersionCode = readApkVersionCode(context, apk)
        if (archiveVersionCode != null && archiveVersionCode <= BuildConfig.VERSION_CODE) {
            runCatching { apk.delete() }
            return null
        }
        return apk
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return runCatching {
            context.applicationContext.packageManager.canRequestPackageInstalls()
        }.getOrDefault(true)
    }

    fun createInstallIntent(context: Context, apkFile: File): Intent {
        val appContext = context.applicationContext
        val contentUri: Uri = FileProvider.getUriForFile(
            appContext,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
    }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.applicationContext.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Melancarkan pemasang APK sekali gus secara tidak menyekat (non-blocking)
     * untuk mengelakkan aplikasi membeku (install freeze) atau dialog berganda.
     */
    fun launchInstall(context: Context, apkFile: File): InstallLaunchResult {
        if (!apkFile.exists() || apkFile.length() < MIN_VALID_APK_BYTES) {
            return InstallLaunchResult.Failed("Fail APK kemas kini tidak ditemui atau tidak lengkap.")
        }

        val now = SystemClock.elapsedRealtime()
        val prev = lastLaunchElapsedMs.get()
        if (now - prev < LAUNCH_COOLDOWN_MS) {
            return InstallLaunchResult.Throttled
        }

        if (!canRequestPackageInstalls(context)) {
            lastLaunchElapsedMs.set(now)
            val settingsIntent = createUnknownSourcesSettingsIntent(context)
            runCatching {
                mainHandler.post {
                    runCatching { context.startActivity(settingsIntent) }
                }
            }
            return InstallLaunchResult.PermissionRequired
        }

        val installIntent = try {
            createInstallIntent(context, apkFile)
        } catch (e: Exception) {
            return InstallLaunchResult.Failed("Gagal menjana URI FileProvider: ${e.localizedMessage ?: "Ralat"}")
        }

        lastLaunchElapsedMs.set(now)
        return try {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                context.startActivity(installIntent)
            } else {
                mainHandler.post {
                    runCatching { context.startActivity(installIntent) }
                }
            }
            InstallLaunchResult.Launched
        } catch (e: Exception) {
            InstallLaunchResult.Failed("Gagal membuka pemasang sistem: ${e.localizedMessage ?: "Ralat"}")
        }
    }

    @Suppress("DEPRECATION")
    private fun readApkVersionCode(context: Context, apkFile: File): Int? {
        return runCatching {
            val pm = context.applicationContext.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            } ?: return@runCatching null

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode.toInt()
            } else {
                pkgInfo.versionCode
            }
        }.getOrNull()
    }
}
