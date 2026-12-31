package com.muzrc.downloadmy.data

object AppConstants {
    const val GITHUB_OWNER = "MuzRC"
    const val GITHUB_REPO = "DownloadMY"
    const val VERSION_JSON_URL =
        "https://raw.githubusercontent.com/$GITHUB_OWNER/$GITHUB_REPO/main/version.json"

    // Tetapan lalai enjin HTTP anti-corrupt
    const val OVERLAP_CHECK_BYTES: Long = 64L * 1024L // 64 KB
    const val IO_BUFFER_SIZE: Int = 64 * 1024 // 64 KB buffer bacaan/tulisan
    const val DEFAULT_FSYNC_INTERVAL_MB: Int = 25
    const val DEFAULT_MAX_AUTO_RETRY: Int = 5
    const val STORAGE_BUFFER_BYTES: Long = 512L * 1024L * 1024L // 512 MB penampan keselamatan

    // Folder simpanan lalai
    const val PUBLIC_SUBFOLDER = "DownloadMY"

    // Saluran Notifikasi
    const val CHANNEL_DOWNLOAD_ID = "downloadmy_active_channel"
    const val CHANNEL_UPDATER_ID = "downloadmy_updater_channel"
    const val NOTIF_DOWNLOAD_ID = 1001
    const val NOTIF_UPDATER_ID = 1002

    // Tindakan Servis & Notifikasi
    const val ACTION_START_DOWNLOAD = "com.muzrc.downloadmy.ACTION_START"
    const val ACTION_PAUSE_DOWNLOAD = "com.muzrc.downloadmy.ACTION_PAUSE"
    const val ACTION_RESUME_DOWNLOAD = "com.muzrc.downloadmy.ACTION_RESUME"
    const val ACTION_CANCEL_DOWNLOAD = "com.muzrc.downloadmy.ACTION_CANCEL"
    const val EXTRA_DOWNLOAD_ID = "extra_download_id"

    // Nama Preferences
    const val PREFS_NAME = "downloadmy_prefs"
}
