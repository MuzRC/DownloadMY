package com.muzrc.downloadmy.ui

import android.app.Application
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.muzrc.downloadmy.BuildConfig
import com.muzrc.downloadmy.core.HttpProbeClient
import com.muzrc.downloadmy.core.Sha256Verifier
import com.muzrc.downloadmy.data.DownloadEntity
import com.muzrc.downloadmy.data.DownloadRepository
import com.muzrc.downloadmy.data.DownloadStatus
import com.muzrc.downloadmy.service.DownloadForegroundService
import com.muzrc.downloadmy.updater.ApkDownloadService
import com.muzrc.downloadmy.updater.ApkInstaller
import com.muzrc.downloadmy.updater.InstallLaunchResult
import com.muzrc.downloadmy.updater.UpdateManager
import com.muzrc.downloadmy.util.FormatUtils
import com.muzrc.downloadmy.util.OemBatteryHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = DownloadRepository(appContext)

    private val _uiState = MutableStateFlow(
        MainUiState(
            settings = repository.prefsManager.currentSettings,
            updateState = UpdateManager.state.value,
            isBatteryOptimizedIgnored = OemBatteryHelper.isIgnoringBatteryOptimizations(appContext),
            availableStorageBytes = repository.storageHelper.getAvailableBytes()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var probeJob: Job? = null
    private var verifyJob: Job? = null
    private val verifyCancelFlag = AtomicBoolean(false)

    init {
        UpdateManager.refreshCachedApk(appContext)

        viewModelScope.launch {
            repository.observeAll().collect { list ->
                _uiState.update { state ->
                    state.copy(
                        allDownloads = list,
                        availableStorageBytes = repository.storageHelper.getAvailableBytes()
                    )
                }
            }
        }

        viewModelScope.launch {
            repository.prefsManager.settingsFlow.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }

        viewModelScope.launch {
            UpdateManager.state.collect { upd ->
                _uiState.update { it.copy(updateState = upd) }
            }
        }
    }

    fun refreshDeviceHealth() {
        UpdateManager.refreshCachedApk(appContext)
        _uiState.update {
            it.copy(
                isBatteryOptimizedIgnored = OemBatteryHelper.isIgnoringBatteryOptimizations(appContext),
                availableStorageBytes = repository.storageHelper.getAvailableBytes()
            )
        }
    }

    /**
     * Jika muat turun kemas kini selesai semasa skrin padam atau di latar belakang,
     * buka pemasang APK secara automatik sekali sahaja apabila pengguna kembali ke aplikasi.
     */
    fun onAppResumedForPendingUpdate(activityContext: Context) {
        val currentUpdate = UpdateManager.state.value
        if (!currentUpdate.pendingAutoInstall) return

        val apkFile = ApkInstaller.getValidSavedApk(appContext) ?: run {
            UpdateManager.consumePendingAutoInstall()
            return
        }

        if (ApkInstaller.canRequestPackageInstalls(appContext)) {
            UpdateManager.consumePendingAutoInstall()
            val result = ApkInstaller.launchInstall(activityContext, apkFile)
            if (result is InstallLaunchResult.Failed) {
                showToast(result.reason)
            }
        }
    }

    fun selectTab(tab: DownloadTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun onClipboardTextDetected(rawText: String?) {
        val url = extractFirstHttpUrl(rawText) ?: return
        val lastDismissed = repository.prefsManager.getLastDismissedClipboardUrl()
        if (url == lastDismissed) return

        val state = _uiState.value
        if (state.addDialog.isOpen && state.addDialog.urlInput.trim() == url) return

        val alreadyActive = state.allDownloads.any {
            it.url.equals(url, ignoreCase = true) && it.status.isActiveTab
        }
        if (alreadyActive) return

        _uiState.update { it.copy(clipboardCandidateUrl = url) }
    }

    fun dismissClipboardCandidate() {
        val current = _uiState.value.clipboardCandidateUrl
        if (!current.isNullOrBlank()) {
            repository.prefsManager.setLastDismissedClipboardUrl(current)
        }
        _uiState.update { it.copy(clipboardCandidateUrl = null) }
    }

    fun acceptClipboardCandidate() {
        val url = _uiState.value.clipboardCandidateUrl ?: return
        repository.prefsManager.setLastDismissedClipboardUrl(url)
        _uiState.update { it.copy(clipboardCandidateUrl = null) }
        openAddDialog(prefillUrl = url)
    }

    fun openAddDialog(prefillUrl: String? = null) {
        probeJob?.cancel()
        val cleanUrl = prefillUrl?.trim().orEmpty()
        _uiState.update {
            it.copy(
                addDialog = AddDownloadDialogState(
                    isOpen = true,
                    urlInput = cleanUrl,
                    fileNameInput = if (cleanUrl.isNotBlank()) FormatUtils.extractFileName(cleanUrl) else "",
                    sha256Input = "",
                    isProbing = false,
                    probeResult = null,
                    storageCheck = null,
                    validationError = null
                )
            )
        }
        if (cleanUrl.isNotBlank()) {
            probeCurrentUrl()
        }
    }

    fun closeAddDialog() {
        probeJob?.cancel()
        _uiState.update { it.copy(addDialog = AddDownloadDialogState(isOpen = false)) }
    }

    fun updateUrlInput(value: String) {
        _uiState.update { state ->
            state.copy(
                addDialog = state.addDialog.copy(
                    urlInput = value,
                    probeResult = null,
                    storageCheck = null,
                    validationError = null
                )
            )
        }
    }

    fun updateFileNameInput(value: String) {
        _uiState.update { state ->
            state.copy(
                addDialog = state.addDialog.copy(
                    fileNameInput = value,
                    validationError = null
                )
            )
        }
    }

    fun updateSha256Input(value: String) {
        _uiState.update { state ->
            state.copy(
                addDialog = state.addDialog.copy(
                    sha256Input = value,
                    validationError = null
                )
            )
        }
    }

    fun probeCurrentUrl() {
        val rawUrl = _uiState.value.addDialog.urlInput.trim()
        if (rawUrl.isBlank()) {
            _uiState.update { state ->
                state.copy(
                    addDialog = state.addDialog.copy(
                        validationError = "Sila tampal pautan URL fail terlebih dahulu."
                    )
                )
            }
            return
        }

        probeJob?.cancel()
        probeJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    addDialog = state.addDialog.copy(
                        isProbing = true,
                        validationError = null
                    )
                )
            }

            val result = HttpProbeClient.probe(rawUrl)
            val storageCheck = if (result.isSuccess) {
                repository.storageHelper.checkStorageForDownload(result.totalBytes, 0L)
            } else {
                null
            }

            _uiState.update { state ->
                val currentFileName = state.addDialog.fileNameInput.trim()
                val nextFileName = if (result.isSuccess && (currentFileName.isBlank() || currentFileName.startsWith("fail_iso_"))) {
                    result.fileName
                } else {
                    currentFileName.ifBlank { result.fileName }
                }
                state.copy(
                    addDialog = state.addDialog.copy(
                        isProbing = false,
                        fileNameInput = nextFileName,
                        probeResult = result,
                        storageCheck = storageCheck,
                        validationError = if (!result.isSuccess) result.errorMessage else null
                    )
                )
            }
        }
    }

    fun startNewDownload() {
        val dialog = _uiState.value.addDialog
        val rawUrl = dialog.urlInput.trim()
        if (!rawUrl.startsWith("http://", ignoreCase = true) &&
            !rawUrl.startsWith("https://", ignoreCase = true)
        ) {
            _uiState.update {
                it.copy(
                    addDialog = it.addDialog.copy(
                        validationError = "URL tidak sah. Mesti bermula dengan http:// atau https://"
                    )
                )
            }
            return
        }

        val shaRaw = dialog.sha256Input.trim()
        val normalizedSha = if (shaRaw.isNotEmpty()) {
            val valid = FormatUtils.normalizeSha256(shaRaw)
            if (valid == null) {
                _uiState.update {
                    it.copy(
                        addDialog = it.addDialog.copy(
                            validationError = "Format SHA-256 tidak sah (perlu 64 aksara heksadesimal atau baris penuh sha256sum.txt)."
                        )
                    )
                }
                return
            }
            valid
        } else {
            null
        }

        viewModelScope.launch {
            val probe = dialog.probeResult?.takeIf { it.isSuccess } ?: run {
                _uiState.update {
                    it.copy(addDialog = it.addDialog.copy(isProbing = true, validationError = null))
                }
                HttpProbeClient.probe(rawUrl)
            }

            if (!probe.isSuccess) {
                _uiState.update {
                    it.copy(
                        addDialog = it.addDialog.copy(
                            isProbing = false,
                            probeResult = probe,
                            validationError = probe.errorMessage ?: "Pelayan gagal dihubungi."
                        )
                    )
                }
                return@launch
            }

            val storageCheck = repository.storageHelper.checkStorageForDownload(probe.totalBytes, 0L)
            if (!storageCheck.hasEnoughSpace) {
                _uiState.update {
                    it.copy(
                        addDialog = it.addDialog.copy(
                            isProbing = false,
                            probeResult = probe,
                            storageCheck = storageCheck,
                            validationError = storageCheck.warningMessage ?: "Baki storan tidak mencukupi."
                        )
                    )
                }
                return@launch
            }

            val chosenName = dialog.fileNameInput.trim().ifBlank { probe.fileName }
            val created = repository.createDownload(
                url = probe.finalUrl,
                suggestedFileName = chosenName,
                totalBytes = probe.totalBytes,
                supportsResume = probe.supportsResume,
                etag = probe.etag,
                lastModified = probe.lastModified,
                expectedSha256 = normalizedSha
            )

            DownloadForegroundService.startDownload(appContext, created.id)

            _uiState.update {
                it.copy(
                    selectedTab = DownloadTab.ACTIVE,
                    addDialog = AddDownloadDialogState(isOpen = false),
                    toastMessage = "Muat turun dimulakan: ${created.fileName}"
                )
            }
        }
    }

    fun pauseDownload(downloadId: Long) {
        DownloadForegroundService.pauseDownload(appContext, downloadId)
    }

    fun resumeDownload(downloadId: Long) {
        viewModelScope.launch {
            val item = repository.getById(downloadId) ?: return@launch
            repository.updateStatus(downloadId, DownloadStatus.QUEUED, null)
            DownloadForegroundService.resumeDownload(appContext, downloadId)
            _uiState.update {
                it.copy(
                    selectedTab = DownloadTab.ACTIVE,
                    toastMessage = "Menyambung semula ${item.fileName} (Overlap Check 64KB aktif)"
                )
            }
        }
    }

    fun restartFromScratch(downloadId: Long) {
        viewModelScope.launch {
            val item = repository.getById(downloadId) ?: return@launch
            repository.prepareRestartFromScratch(downloadId)
            DownloadForegroundService.startDownload(appContext, downloadId)
            _uiState.update {
                it.copy(
                    selectedTab = DownloadTab.ACTIVE,
                    toastMessage = "Memulakan semula muat turun bersih: ${item.fileName}"
                )
            }
        }
    }

    fun cancelDownload(downloadId: Long) {
        DownloadForegroundService.cancelDownload(appContext, downloadId)
    }

    fun requestDeleteItem(entity: DownloadEntity) {
        _uiState.update { it.copy(pendingDeleteItem = entity) }
    }

    fun dismissDeleteDialog() {
        _uiState.update { it.copy(pendingDeleteItem = null) }
    }

    fun confirmDeleteItem(deleteCompletedFile: Boolean) {
        val target = _uiState.value.pendingDeleteItem ?: return
        _uiState.update { it.copy(pendingDeleteItem = null) }

        viewModelScope.launch {
            if (target.status.isActiveTab) {
                DownloadForegroundService.cancelDownload(appContext, target.id)
            }
            repository.deleteDownload(target.id, deleteCompletedFile = deleteCompletedFile)
            _uiState.update {
                it.copy(
                    toastMessage = if (deleteCompletedFile) {
                        "Rekod & fail ${target.fileName} telah dipadam."
                    } else {
                        "Rekod ${target.fileName} telah dipadam."
                    }
                )
            }
        }
    }

    fun openVerifyDialog(entity: DownloadEntity) {
        verifyJob?.cancel()
        verifyCancelFlag.set(false)
        _uiState.update {
            it.copy(
                verifyDialog = VerifyShaDialogState(
                    isOpen = true,
                    downloadId = entity.id,
                    fileName = entity.fileName,
                    expectedShaInput = entity.expectedSha256.orEmpty(),
                    computedSha256 = entity.actualSha256,
                    isMatch = entity.sha256Verified
                )
            )
        }
    }

    fun updateVerifyExpectedInput(value: String) {
        _uiState.update { state ->
            val expected = FormatUtils.normalizeSha256(value)
            val computed = state.verifyDialog.computedSha256
            val match = if (expected != null && computed != null) {
                expected.equals(computed, ignoreCase = true)
            } else {
                null
            }
            state.copy(
                verifyDialog = state.verifyDialog.copy(
                    expectedShaInput = value,
                    isMatch = match,
                    errorMessage = null
                )
            )
        }
    }

    fun runManualSha256Check() {
        val dialog = _uiState.value.verifyDialog
        if (dialog.downloadId <= 0L || dialog.isRunning) return

        verifyJob?.cancel()
        verifyCancelFlag.set(false)

        verifyJob = viewModelScope.launch {
            val entity = repository.getById(dialog.downloadId)
            if (entity == null) {
                _uiState.update {
                    it.copy(verifyDialog = it.verifyDialog.copy(errorMessage = "Rekod fail tidak ditemui."))
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    verifyDialog = it.verifyDialog.copy(
                        isRunning = true,
                        progressPercent = 0,
                        errorMessage = null
                    )
                )
            }

            val computed = when {
                !entity.finalContentUri.isNullOrBlank() -> {
                    Sha256Verifier.calculateUriSha256(
                        context = appContext,
                        uriString = entity.finalContentUri,
                        knownTotalBytes = entity.totalBytes,
                        isCancelled = { verifyCancelFlag.get() },
                        onProgress = { pct ->
                            _uiState.update { st ->
                                st.copy(verifyDialog = st.verifyDialog.copy(progressPercent = pct))
                            }
                        }
                    )
                }
                entity.finalFilePath.isNotBlank() && File(entity.finalFilePath).exists() -> {
                    Sha256Verifier.calculateFileSha256(
                        file = File(entity.finalFilePath),
                        isCancelled = { verifyCancelFlag.get() },
                        onProgress = { pct ->
                            _uiState.update { st ->
                                st.copy(verifyDialog = st.verifyDialog.copy(progressPercent = pct))
                            }
                        }
                    )
                }
                else -> null
            }

            if (verifyCancelFlag.get()) {
                _uiState.update {
                    it.copy(verifyDialog = it.verifyDialog.copy(isRunning = false))
                }
                return@launch
            }

            if (computed == null) {
                _uiState.update {
                    it.copy(
                        verifyDialog = it.verifyDialog.copy(
                            isRunning = false,
                            errorMessage = "Fail tidak ditemui atau telah dialihkan daripada storan."
                        )
                    )
                }
                return@launch
            }

            val expectedNormalized = FormatUtils.normalizeSha256(_uiState.value.verifyDialog.expectedShaInput)
            val isMatch = expectedNormalized?.let { computed.equals(it, ignoreCase = true) }

            repository.markFinished(
                id = entity.id,
                status = entity.status,
                finalFilePath = entity.finalFilePath,
                finalContentUri = entity.finalContentUri,
                actualSha256 = computed,
                sha256Verified = isMatch ?: entity.sha256Verified,
                errorMessage = entity.errorMessage
            )

            _uiState.update {
                it.copy(
                    verifyDialog = it.verifyDialog.copy(
                        isRunning = false,
                        progressPercent = 100,
                        computedSha256 = computed,
                        isMatch = isMatch,
                        errorMessage = null
                    )
                )
            }
        }
    }

    fun closeVerifyDialog() {
        verifyCancelFlag.set(true)
        verifyJob?.cancel()
        _uiState.update { it.copy(verifyDialog = VerifyShaDialogState(isOpen = false)) }
    }

    fun openCompletedLocation(entity: DownloadEntity) {
        val opened = runCatching {
            val intent = when {
                !entity.finalContentUri.isNullOrBlank() -> {
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(Uri.parse(entity.finalContentUri), "*/*")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                entity.finalFilePath.isNotBlank() && File(entity.finalFilePath).exists() -> {
                    val uri = FileProvider.getUriForFile(
                        appContext,
                        "${BuildConfig.APPLICATION_ID}.fileprovider",
                        File(entity.finalFilePath)
                    )
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "*/*")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                else -> {
                    Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
            }
            appContext.startActivity(intent)
            true
        }.getOrElse {
            runCatching {
                appContext.startActivity(
                    Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                true
            }.getOrDefault(false)
        }

        if (!opened) {
            showToast("Fail tersimpan di: ${entity.finalFilePath}")
        }
    }

    // Tetapan Minimum
    fun openSettings() {
        refreshDeviceHealth()
        _uiState.update { it.copy(isSettingsOpen = true) }
    }

    fun closeSettings() {
        _uiState.update { it.copy(isSettingsOpen = false) }
    }

    fun setDarkTheme(enabled: Boolean) {
        repository.prefsManager.setDarkTheme(enabled)
    }

    fun setFsyncIntervalMb(mb: Int) {
        repository.prefsManager.setFsyncIntervalMb(mb)
    }

    fun setMaxAutoRetry(count: Int) {
        repository.prefsManager.setMaxAutoRetry(count)
    }

    fun setSaveToPublicDownloads(enabled: Boolean) {
        repository.prefsManager.setSaveToPublicDownloads(enabled)
    }

    fun setWifiOnlyAutoResume(enabled: Boolean) {
        repository.prefsManager.setWifiOnlyAutoResume(enabled)
    }

    // In-App Updater (Peraturan 8)
    fun checkForManualUpdate() {
        viewModelScope.launch {
            UpdateManager.checkForUpdates(appContext)
        }
    }

    fun startUpdateDownload() {
        val info = _uiState.value.updateState.versionInfo ?: return
        ApkDownloadService.startUpdateDownload(
            context = appContext,
            downloadUrl = info.downloadUrl,
            versionLabel = info.latestVersion
        )
    }

    fun cancelUpdateDownload() {
        ApkDownloadService.cancelUpdateDownload(appContext)
    }

    fun installSavedUpdateApk(context: Context) {
        val apk = ApkInstaller.getValidSavedApk(appContext)
        if (apk == null) {
            UpdateManager.refreshCachedApk(appContext)
            showToast("Tiada fail APK kemas kini tersimpan.")
            return
        }
        UpdateManager.consumePendingAutoInstall()
        when (val result = ApkInstaller.launchInstall(context, apk)) {
            InstallLaunchResult.Launched -> Unit
            InstallLaunchResult.PermissionRequired -> {
                UpdateManager.updateStatusMessage(
                    "Sila benarkan 'Pasang aplikasi tidak diketahui' untuk DownloadMY, kemudian ketik Pasang semula."
                )
                showToast("Benarkan izin pemasangan APK, kemudian ketik Pasang semula.")
            }
            InstallLaunchResult.Throttled -> Unit
            is InstallLaunchResult.Failed -> showToast(result.reason)
        }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    fun consumeToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    companion object {
        private val URL_REGEX = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

        fun extractFirstHttpUrl(rawText: String?): String? {
            if (rawText.isNullOrBlank()) return null
            return URL_REGEX.find(rawText)?.value?.trimEnd('.', ',', ';', ')')
        }
    }
}
