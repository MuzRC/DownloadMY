package com.muzrc.downloadmy.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.muzrc.downloadmy.BuildConfig
import com.muzrc.downloadmy.data.AppSettings
import com.muzrc.downloadmy.ui.theme.LocalDownloadMyColors
import com.muzrc.downloadmy.util.FormatUtils
import com.muzrc.downloadmy.util.OemBatteryHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    isOpen: Boolean,
    settings: AppSettings,
    isBatteryIgnored: Boolean,
    availableStorageBytes: Long,
    onDismiss: () -> Unit,
    onTogglePublicDownloads: (Boolean) -> Unit,
    onSelectFsyncMb: (Int) -> Unit,
    onSelectMaxRetry: (Int) -> Unit,
    onToggleWifiOnlyResume: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onCheckManualUpdate: () -> Unit
) {
    if (!isOpen) return

    val context = LocalContext.current
    val extColors = LocalDownloadMyColors.current
    val guidance = OemBatteryHelper.getOemGuidance(context)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Tetapan DownloadMY",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            // 1. Lokasi Simpanan
            SettingSectionTitle("1. Lokasi Simpanan")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Eksport ke Download/DownloadMY",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Baki storan semasa: ${FormatUtils.formatBytes(availableStorageBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.saveToPublicDownloads,
                    onCheckedChange = onTogglePublicDownloads
                )
            }

            HorizontalDivider(color = extColors.cardBorder)

            // 2. Sela fsync()
            SettingSectionTitle("2. Sela Penulisan Selamat (fsync)")
            Text(
                text = "Lebih kecil sela, lebih selamat jika telefon mati mengejut. 25 MB adalah pilihan seimbang untuk ISO 3GB.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(10 to "Selamat (10MB)", 25 to "Seimbang (25MB)", 50 to "Laju (50MB)").forEach { (mb, label) ->
                    FilterChip(
                        selected = settings.fsyncIntervalMb == mb,
                        onClick = { onSelectFsyncMb(mb) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            HorizontalDivider(color = extColors.cardBorder)

            // 3. Had Auto-Retry & Auto-Resume
            SettingSectionTitle("3. Had Auto-Retry & Sambung Semula")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0, 3, 5, 10).forEach { count ->
                    FilterChip(
                        selected = settings.maxAutoRetry == count,
                        onClick = { onSelectMaxRetry(count) },
                        label = { Text(if (count == 0) "Mati" else "${count}x") }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-Resume WorkManager Wi-Fi Sahaja",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Elak kuota data mudah alih digunakan secara automatik apabila talian pulih.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.wifiOnlyAutoResume,
                    onCheckedChange = onToggleWifiOnlyResume
                )
            }

            HorizontalDivider(color = extColors.cardBorder)

            // 4. Anti-Kill ROM Helper
            SettingSectionTitle("4. Pembantu Anti-Kill ROM (${guidance.brandLabel})")
            Card(
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    1.dp,
                    if (isBatteryIgnored) extColors.success.copy(alpha = 0.5f) else extColors.warning.copy(alpha = 0.6f)
                ),
                colors = CardDefaults.cardColors(containerColor = extColors.surfaceElevated)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = if (isBatteryIgnored) extColors.success else extColors.warning,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isBatteryIgnored) {
                                "Sekatan Bateri Dimatikan (Aktif)"
                            } else {
                                "Sekatan Bateri Masih Aktif — Disyorkan Matikan"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isBatteryIgnored) extColors.success else extColors.warning
                        )
                    }
                    Text(
                        text = guidance.tipsMs,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { OemBatteryHelper.openIgnoreBatteryOptimization(context) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Bateri", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { OemBatteryHelper.openOemAutostartOrBatterySettings(context) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Autostart / OEM", maxLines = 1)
                        }
                    }
                }
            }

            HorizontalDivider(color = extColors.cardBorder)

            // 5. Tema & Kemas Kini Aplikasi
            SettingSectionTitle("5. Tema & Kemas Kini Aplikasi")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (settings.isDarkTheme) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (settings.isDarkTheme) "Cyber Sapphire (Gelap)" else "Soft Day (Cerah)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Tukar tema paparan aplikasi",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = settings.isDarkTheme,
                    onCheckedChange = onToggleDarkTheme
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(extColors.surfaceElevated)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DownloadMY v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Kemas kini manual (sokong muat turun skrin padam)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(onClick = onCheckManualUpdate) {
                    Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Semak")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SettingSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary
    )
}
