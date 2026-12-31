package com.muzrc.downloadmy.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muzrc.downloadmy.data.DownloadStatus
import com.muzrc.downloadmy.ui.components.AddDownloadDialog
import com.muzrc.downloadmy.ui.components.DownloadCard
import com.muzrc.downloadmy.ui.components.SettingsSheet
import com.muzrc.downloadmy.ui.components.VerifySha256Dialog
import com.muzrc.downloadmy.ui.theme.LocalDownloadMyColors
import com.muzrc.downloadmy.util.OemBatteryHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    uiState: MainUiState,
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    val extColors = LocalDownloadMyColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.toastMessage) {
        val msg = uiState.toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeToast()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = {
                    Column {
                        Text(
                            text = "DownloadMY",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "HTTP Resume • Overlap 64KB • SHA-256",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (uiState.isBatteryOptimizedIgnored) {
                                viewModel.showToast("Perlindungan Anti-Kill (Tanpa Sekatan Bateri) sudah aktif.")
                            } else {
                                OemBatteryHelper.openIgnoreBatteryOptimization(context)
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = "Status Anti-Kill Bateri",
                            tint = if (uiState.isBatteryOptimizedIgnored) extColors.success else extColors.warning
                        )
                    }
                    IconButton(onClick = { viewModel.openSettings() }) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Tetapan",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { viewModel.openAddDialog() },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Tambah Pautan")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // 3 Tab Ringkas: Aktif | Dijeda / Ralat | Selesai
            val tabs = DownloadTab.entries
            TabRow(
                selectedTabIndex = uiState.selectedTab.ordinal,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                tabs.forEach { tab ->
                    val count = when (tab) {
                        DownloadTab.ACTIVE -> uiState.activeDownloads.size
                        DownloadTab.PAUSED_OR_ERROR -> uiState.pausedOrErrorDownloads.size
                        DownloadTab.COMPLETED -> uiState.completedDownloads.size
                    }
                    Tab(
                        selected = uiState.selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        text = {
                            Text(
                                text = if (count > 0) "${tab.titleMs} ($count)" else tab.titleMs,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (uiState.selectedTab == tab) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    )
                }
            }

            // Banner Clipboard Pintar
            AnimatedVisibility(
                visible = !uiState.clipboardCandidateUrl.isNullOrBlank(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                uiState.clipboardCandidateUrl?.let { url ->
                    ClipboardAutoDetectBanner(
                        url = url,
                        onDownloadNow = { viewModel.acceptClipboardCandidate() },
                        onDismiss = { viewModel.dismissClipboardCandidate() },
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            // Senarai Muat Turun
            val items = uiState.currentTabItems
            if (items.isEmpty()) {
                EmptyTabPlaceholder(
                    tab = uiState.selectedTab,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = items, key = { it.id }) { entity ->
                        DownloadCard(
                            item = entity,
                            onPause = { viewModel.pauseDownload(it) },
                            onResume = { viewModel.resumeDownload(it) },
                            onRestart = { viewModel.restartFromScratch(it) },
                            onCancel = { viewModel.cancelDownload(it) },
                            onDelete = { viewModel.requestDeleteItem(it) },
                            onOpenLocation = { viewModel.openCompletedLocation(it) },
                            onVerifySha256 = { viewModel.openVerifyDialog(it) }
                        )
                    }
                }
            }
        }
    }

    // Dialog Tambah Muat Turun
    AddDownloadDialog(
        state = uiState.addDialog,
        onDismiss = { viewModel.closeAddDialog() },
        onUrlChange = { viewModel.updateUrlInput(it) },
        onFileNameChange = { viewModel.updateFileNameInput(it) },
        onSha256Change = { viewModel.updateSha256Input(it) },
        onProbe = { viewModel.probeCurrentUrl() },
        onStartDownload = { viewModel.startNewDownload() }
    )

    // Dialog Semak Semula SHA-256
    VerifySha256Dialog(
        state = uiState.verifyDialog,
        onDismiss = { viewModel.closeVerifyDialog() },
        onExpectedChange = { viewModel.updateVerifyExpectedInput(it) },
        onRunCheck = { viewModel.runManualSha256Check() },
        onCopiedHash = { viewModel.showToast("Nilai SHA-256 telah disalin ke clipboard.") }
    )

    // Lembaran Tetapan Minimum + In-App Updater Penuh
    SettingsSheet(
        isOpen = uiState.isSettingsOpen,
        settings = uiState.settings,
        updateState = uiState.updateState,
        isBatteryIgnored = uiState.isBatteryOptimizedIgnored,
        availableStorageBytes = uiState.availableStorageBytes,
        onDismiss = { viewModel.closeSettings() },
        onTogglePublicDownloads = { viewModel.setSaveToPublicDownloads(it) },
        onSelectFsyncMb = { viewModel.setFsyncIntervalMb(it) },
        onSelectMaxRetry = { viewModel.setMaxAutoRetry(it) },
        onToggleWifiOnlyResume = { viewModel.setWifiOnlyAutoResume(it) },
        onToggleDarkTheme = { viewModel.setDarkTheme(it) },
        onCheckManualUpdate = { viewModel.checkForManualUpdate() },
        onStartUpdateDownload = { viewModel.startUpdateDownload() },
        onCancelUpdateDownload = { viewModel.cancelUpdateDownload() },
        onInstallSavedApk = { viewModel.installSavedUpdateApk(context) }
    )

    // Dialog Pengesahan Padam
    uiState.pendingDeleteItem?.let { target ->
        var deleteCompletedFile by remember(target.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { viewModel.dismissDeleteDialog() },
            title = { Text("Padam Rekod Muat Turun?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = target.fileName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (target.status == DownloadStatus.COMPLETED) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = deleteCompletedFile,
                                onCheckedChange = { deleteCompletedFile = it }
                            )
                            Text(
                                text = "Padam sekali fail siap daripada storan telefon",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else {
                        Text(
                            text = "Fail sementara (.part) akan turut dipadam untuk menjimatkan storan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmDeleteItem(deleteCompletedFile) }) {
                    Text("Padam")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissDeleteDialog() }) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun ClipboardAutoDetectBanner(
    url: String,
    onDownloadNow: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extColors = LocalDownloadMyColors.current
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        colors = CardDefaults.cardColors(containerColor = extColors.surfaceElevated)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Link,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Pautan Clipboard Dikesan",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            TextButton(onClick = onDownloadNow) {
                Text("Muat Turun")
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Abaikan", modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun EmptyTabPlaceholder(
    tab: DownloadTab,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                modifier = Modifier.size(48.dp)
            )
            val title = when (tab) {
                DownloadTab.ACTIVE -> "Tiada muat turun aktif"
                DownloadTab.PAUSED_OR_ERROR -> "Tiada fail dijeda atau ralat"
                DownloadTab.COMPLETED -> "Belum ada fail selesai"
            }
            val desc = when (tab) {
                DownloadTab.ACTIVE -> "Tekan butang + untuk tampal pautan ISO, atau tekan lama pautan di browser -> Kongsi -> DownloadMY."
                DownloadTab.PAUSED_OR_ERROR -> "Sebarang muat turun yang dijeda atau terputus akan muncul di sini untuk disambung semula."
                DownloadTab.COMPLETED -> "Fail yang siap dan disahkan integritinya akan tersenarai di sini."
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
