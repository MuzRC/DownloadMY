package com.muzrc.downloadmy.updater

data class VersionInfo(
    val latestVersion: String,
    val versionCode: Int,
    val releaseNotes: String,
    val downloadUrl: String
)

enum class UpdatePhase {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    DOWNLOADED,
    ERROR
}

data class UpdateUiState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val versionInfo: VersionInfo? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val progressPercent: Int = 0,
    val speedBytesPerSec: Long = 0L,
    val cachedApkPath: String? = null,
    val pendingAutoInstall: Boolean = false,
    val statusMessage: String? = null
)
