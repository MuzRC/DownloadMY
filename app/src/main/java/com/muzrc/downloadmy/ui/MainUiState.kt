package com.muzrc.downloadmy.ui

import com.muzrc.downloadmy.core.ProbeResult
import com.muzrc.downloadmy.data.AppSettings
import com.muzrc.downloadmy.data.DownloadEntity
import com.muzrc.downloadmy.updater.UpdateUiState
import com.muzrc.downloadmy.util.StorageCheckResult

enum class DownloadTab(val titleMs: String) {
    ACTIVE("Aktif"),
    PAUSED_OR_ERROR("Dijeda / Ralat"),
    COMPLETED("Selesai")
}

data class AddDownloadDialogState(
    val isOpen: Boolean = false,
    val urlInput: String = "",
    val fileNameInput: String = "",
    val sha256Input: String = "",
    val isProbing: Boolean = false,
    val probeResult: ProbeResult? = null,
    val storageCheck: StorageCheckResult? = null,
    val validationError: String? = null
)

data class VerifyShaDialogState(
    val isOpen: Boolean = false,
    val downloadId: Long = -1L,
    val fileName: String = "",
    val expectedShaInput: String = "",
    val isRunning: Boolean = false,
    val progressPercent: Int = 0,
    val computedSha256: String? = null,
    val isMatch: Boolean? = null,
    val errorMessage: String? = null
)

data class MainUiState(
    val selectedTab: DownloadTab = DownloadTab.ACTIVE,
    val allDownloads: List<DownloadEntity> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val updateState: UpdateUiState = UpdateUiState(),
    val isBatteryOptimizedIgnored: Boolean = false,
    val availableStorageBytes: Long = 0L,
    val clipboardCandidateUrl: String? = null,
    val addDialog: AddDownloadDialogState = AddDownloadDialogState(),
    val verifyDialog: VerifyShaDialogState = VerifyShaDialogState(),
    val isSettingsOpen: Boolean = false,
    val pendingDeleteItem: DownloadEntity? = null,
    val toastMessage: String? = null
) {
    val activeDownloads: List<DownloadEntity>
        get() = allDownloads.filter { it.status.isActiveTab }

    val pausedOrErrorDownloads: List<DownloadEntity>
        get() = allDownloads.filter { it.status.isPausedOrErrorTab }

    val completedDownloads: List<DownloadEntity>
        get() = allDownloads.filter { it.status.isCompletedTab }

    val currentTabItems: List<DownloadEntity>
        get() = when (selectedTab) {
            DownloadTab.ACTIVE -> activeDownloads
            DownloadTab.PAUSED_OR_ERROR -> pausedOrErrorDownloads
            DownloadTab.COMPLETED -> completedDownloads
        }
}
