package com.muzrc.downloadmy.updater

import android.content.Context
import com.muzrc.downloadmy.BuildConfig
import com.muzrc.downloadmy.core.HttpClientProvider
import com.muzrc.downloadmy.data.AppConstants
import com.muzrc.downloadmy.data.PrefsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Request
import org.json.JSONObject

object UpdateManager {

    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    fun refreshCachedApk(context: Context) {
        val saved = ApkInstaller.getValidSavedApk(context)
        _state.update { current ->
            current.copy(cachedApkPath = saved?.absolutePath)
        }
    }

    suspend fun checkForUpdates(context: Context): UpdateUiState = withContext(Dispatchers.IO) {
        val savedPath = ApkInstaller.getValidSavedApk(context)?.absolutePath

        _state.update {
            it.copy(
                phase = UpdatePhase.CHECKING,
                cachedApkPath = savedPath,
                statusMessage = "Menyemak versi terkini daripada GitHub..."
            )
        }

        val urlWithBypass = "${AppConstants.VERSION_JSON_URL}?t=${System.currentTimeMillis()}"
        val request = Request.Builder()
            .url(urlWithBypass)
            .header("User-Agent", HttpClientProvider.userAgent)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .get()
            .build()

        val resultState = try {
            HttpClientProvider.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val msg = if (response.code == 404) {
                        "Belum ada keluaran rasmi (version.json belum diterbitkan di GitHub)."
                    } else {
                        "Gagal menyemak kemas kini (HTTP ${response.code})."
                    }
                    _state.value.copy(
                        phase = UpdatePhase.ERROR,
                        cachedApkPath = savedPath,
                        statusMessage = msg
                    )
                } else {
                    val rawBody = response.body?.string().orEmpty().trim()
                    val json = JSONObject(rawBody)

                    val latestVersion = json.optString("latestVersion", "").trim()
                    val versionCode = json.optInt("versionCode", 0)
                    val releaseNotes = json.optString("releaseNotes", "").trim()
                    val downloadUrl = json.optString("downloadUrl", "").trim()

                    if (latestVersion.isBlank() || downloadUrl.isBlank()) {
                        _state.value.copy(
                            phase = UpdatePhase.ERROR,
                            cachedApkPath = savedPath,
                            statusMessage = "Format version.json tidak lengkap."
                        )
                    } else {
                        val info = VersionInfo(
                            latestVersion = latestVersion,
                            versionCode = versionCode,
                            releaseNotes = releaseNotes.ifBlank { "- Penambahbaikan kestabilan dan prestasi DownloadMY." },
                            downloadUrl = downloadUrl
                        )

                        PrefsManager(context).setLastUpdateCheckMillis(System.currentTimeMillis())

                        val hasNewerVersion = versionCode > BuildConfig.VERSION_CODE ||
                            (versionCode == 0 && latestVersion != BuildConfig.VERSION_NAME)

                        if (hasNewerVersion) {
                            _state.value.copy(
                                phase = UpdatePhase.UPDATE_AVAILABLE,
                                versionInfo = info,
                                cachedApkPath = savedPath,
                                statusMessage = "Versi baharu v$latestVersion (Build $versionCode) tersedia!"
                            )
                        } else {
                            _state.value.copy(
                                phase = UpdatePhase.UP_TO_DATE,
                                versionInfo = info,
                                cachedApkPath = savedPath,
                                statusMessage = "Aplikasi sudah menggunakan versi terkini (v${BuildConfig.VERSION_NAME})."
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            _state.value.copy(
                phase = UpdatePhase.ERROR,
                cachedApkPath = savedPath,
                statusMessage = "Ralat rangkaian semasa semakan: ${e.localizedMessage ?: "Tiada sambungan"}"
            )
        }

        _state.value = resultState
        resultState
    }

    internal fun onDownloadStarted(versionLabel: String) {
        _state.update {
            it.copy(
                phase = UpdatePhase.DOWNLOADING,
                downloadedBytes = 0L,
                totalBytes = -1L,
                progressPercent = 0,
                speedBytesPerSec = 0L,
                pendingAutoInstall = false,
                statusMessage = "Memuat turun DownloadMY v$versionLabel (terus berjalan walaupun skrin padam)..."
            )
        }
    }

    internal fun onDownloadProgress(
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long
    ) {
        val percent = if (totalBytes > 0L) {
            ((downloadedBytes.toDouble() / totalBytes.toDouble()) * 100.0)
                .toInt()
                .coerceIn(0, 100)
        } else {
            0
        }
        _state.update {
            it.copy(
                phase = UpdatePhase.DOWNLOADING,
                downloadedBytes = downloadedBytes,
                totalBytes = totalBytes,
                progressPercent = percent,
                speedBytesPerSec = speedBytesPerSec
            )
        }
    }

    internal fun onDownloadCompleted(
        apkPath: String,
        pendingAutoInstall: Boolean,
        message: String
    ) {
        _state.update {
            it.copy(
                phase = UpdatePhase.DOWNLOADED,
                progressPercent = 100,
                speedBytesPerSec = 0L,
                cachedApkPath = apkPath,
                pendingAutoInstall = pendingAutoInstall,
                statusMessage = message
            )
        }
    }

    internal fun onDownloadCancelled(context: Context) {
        val saved = ApkInstaller.getValidSavedApk(context)?.absolutePath
        _state.update { current ->
            current.copy(
                phase = if (current.versionInfo != null) UpdatePhase.UPDATE_AVAILABLE else UpdatePhase.IDLE,
                downloadedBytes = 0L,
                totalBytes = -1L,
                progressPercent = 0,
                speedBytesPerSec = 0L,
                cachedApkPath = saved,
                pendingAutoInstall = false,
                statusMessage = "Muat turun kemas kini dibatalkan."
            )
        }
    }

    internal fun onDownloadFailed(context: Context, errorMessage: String) {
        val saved = ApkInstaller.getValidSavedApk(context)?.absolutePath
        _state.update {
            it.copy(
                phase = UpdatePhase.ERROR,
                speedBytesPerSec = 0L,
                cachedApkPath = saved,
                pendingAutoInstall = false,
                statusMessage = errorMessage
            )
        }
    }

    fun consumePendingAutoInstall() {
        _state.update { it.copy(pendingAutoInstall = false) }
    }

    fun updateStatusMessage(message: String) {
        _state.update { it.copy(statusMessage = message) }
    }
}
