package com.muzrc.downloadmy.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val isDarkTheme: Boolean = true,
    val fsyncIntervalMb: Int = AppConstants.DEFAULT_FSYNC_INTERVAL_MB,
    val maxAutoRetry: Int = AppConstants.DEFAULT_MAX_AUTO_RETRY,
    val saveToPublicDownloads: Boolean = true,
    val wifiOnlyAutoResume: Boolean = false
) {
    val fsyncIntervalBytes: Long
        get() = fsyncIntervalMb.coerceIn(5, 100).toLong() * 1024L * 1024L
}

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(AppConstants.PREFS_NAME, Context.MODE_PRIVATE)

    private val _settingsFlow = MutableStateFlow(readSnapshot())
    val settingsFlow: StateFlow<AppSettings> = _settingsFlow.asStateFlow()

    val currentSettings: AppSettings
        get() = _settingsFlow.value

    private fun readSnapshot(): AppSettings {
        return AppSettings(
            isDarkTheme = prefs.getBoolean(KEY_DARK_THEME, true),
            fsyncIntervalMb = prefs.getInt(KEY_FSYNC_MB, AppConstants.DEFAULT_FSYNC_INTERVAL_MB),
            maxAutoRetry = prefs.getInt(KEY_MAX_RETRY, AppConstants.DEFAULT_MAX_AUTO_RETRY),
            saveToPublicDownloads = prefs.getBoolean(KEY_SAVE_PUBLIC, true),
            wifiOnlyAutoResume = prefs.getBoolean(KEY_WIFI_ONLY_RESUME, false)
        )
    }

    private fun refresh() {
        _settingsFlow.value = readSnapshot()
    }

    fun setDarkTheme(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME, enabled).apply()
        refresh()
    }

    fun setFsyncIntervalMb(intervalMb: Int) {
        val safeValue = when {
            intervalMb <= 10 -> 10
            intervalMb <= 25 -> 25
            else -> 50
        }
        prefs.edit().putInt(KEY_FSYNC_MB, safeValue).apply()
        refresh()
    }

    fun setMaxAutoRetry(maxRetry: Int) {
        val safeValue = maxRetry.coerceIn(0, 15)
        prefs.edit().putInt(KEY_MAX_RETRY, safeValue).apply()
        refresh()
    }

    fun setSaveToPublicDownloads(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SAVE_PUBLIC, enabled).apply()
        refresh()
    }

    fun setWifiOnlyAutoResume(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY_RESUME, enabled).apply()
        refresh()
    }

    fun getLastDismissedClipboardUrl(): String? {
        return prefs.getString(KEY_LAST_CLIPBOARD_URL, null)
    }

    fun setLastDismissedClipboardUrl(url: String?) {
        prefs.edit().putString(KEY_LAST_CLIPBOARD_URL, url).apply()
    }

    fun getLastUpdateCheckMillis(): Long {
        return prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
    }

    fun setLastUpdateCheckMillis(timestamp: Long) {
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, timestamp).apply()
    }

    companion object {
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_FSYNC_MB = "fsync_interval_mb"
        private const val KEY_MAX_RETRY = "max_auto_retry"
        private const val KEY_SAVE_PUBLIC = "save_to_public_downloads"
        private const val KEY_WIFI_ONLY_RESUME = "wifi_only_auto_resume"
        private const val KEY_LAST_CLIPBOARD_URL = "last_dismissed_clipboard_url"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check_ms"
    }
}
