package com.muzrc.downloadmy.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muzrc.downloadmy.data.DownloadEntity
import com.muzrc.downloadmy.data.DownloadStatus
import com.muzrc.downloadmy.ui.theme.LocalDownloadMyColors
import com.muzrc.downloadmy.util.FormatUtils

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadCard(
    item: DownloadEntity,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onRestart: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onDelete: (DownloadEntity) -> Unit,
    onOpenLocation: (DownloadEntity) -> Unit,
    onVerifySha256: (DownloadEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val extColors = LocalDownloadMyColors.current

    val badgeColor = when (item.status) {
        DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED, DownloadStatus.PROBING -> extColors.info
        DownloadStatus.VERIFYING -> extColors.warning
        DownloadStatus.COMPLETED -> extColors.success
        DownloadStatus.PAUSED -> extColors.warning
        DownloadStatus.FAILED, DownloadStatus.CORRUPT, DownloadStatus.CANCELLED -> extColors.danger
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, extColors.cardBorder),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Baris Tajuk & Lencana Status
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(text = item.status.labelMs, color = badgeColor)
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Lencana Teknikal Ringkas (206 Resume & SHA-256)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (item.supportsResume) {
                    MiniTag(text = "Resume 206", color = extColors.success)
                }
                when (item.sha256Verified) {
                    true -> MiniTag(text = "SHA-256 SAH", color = extColors.success)
                    false -> MiniTag(text = "SHA-256 GAGAL", color = extColors.danger)
                    null -> if (item.hasExpectedSha256()) {
                        MiniTag(text = "SHA-256 Ditetapkan", color = extColors.info)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Bar Kemajuan
            if (item.status == DownloadStatus.VERIFYING) {
                LinearProgressIndicator(
                    progress = { (item.verifyProgressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = extColors.warning,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Mengesahkan integriti SHA-256... ${item.verifyProgressPercent}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.warning
                )
            } else {
                val isIndeterminate = item.status == DownloadStatus.PROBING ||
                    (item.status == DownloadStatus.DOWNLOADING && item.totalBytes <= 0L)
                if (isIndeterminate) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = badgeColor,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                } else {
                    val progress = if (item.status == DownloadStatus.COMPLETED) 1f else item.progressFraction()
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = badgeColor,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Statistik Saiz, Peratus, Kelajuan & ETA
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val sizeText = if (item.totalBytes > 0L) {
                        val shownBytes = if (item.status == DownloadStatus.COMPLETED) item.totalBytes else item.downloadedBytes
                        "${FormatUtils.formatBytes(shownBytes)} / ${FormatUtils.formatBytes(item.totalBytes)}"
                    } else {
                        FormatUtils.formatBytes(item.downloadedBytes)
                    }
                    Text(
                        text = sizeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val rightMetric = when (item.status) {
                        DownloadStatus.DOWNLOADING -> {
                            val pct = if (item.totalBytes > 0L) "${item.progressPercent()}% • " else ""
                            "$pct${FormatUtils.formatSpeed(item.speedBytesPerSec)} • ${FormatUtils.formatEta(item.etaSeconds)}"
                        }
                        DownloadStatus.COMPLETED -> "100%"
                        else -> if (item.totalBytes > 0L) "${item.progressPercent()}%" else "--"
                    }
                    Text(
                        text = rightMetric,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Lokasi Fail Akhir (jika selesai)
            if (item.status == DownloadStatus.COMPLETED && item.finalFilePath.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = extColors.success,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = item.finalFilePath,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Kotak Ralat / Amaran
            if (!item.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                val msgColor = if (item.status == DownloadStatus.COMPLETED) extColors.warning else extColors.danger
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(msgColor.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = msgColor,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = item.errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = msgColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Butang Tindakan Mengikut Status
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when {
                    item.status.isActiveTab -> {
                        FilledTonalButton(onClick = { onPause(item.id) }) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Jeda")
                        }
                        OutlinedButton(onClick = { onCancel(item.id) }) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Batal")
                        }
                    }

                    item.status == DownloadStatus.COMPLETED -> {
                        FilledTonalButton(onClick = { onOpenLocation(item) }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Buka")
                        }
                        OutlinedButton(onClick = { onVerifySha256(item) }) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("SHA-256")
                        }
                        OutlinedButton(
                            onClick = { onDelete(item) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = extColors.danger)
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Padam")
                        }
                    }

                    item.status == DownloadStatus.CORRUPT -> {
                        FilledTonalButton(onClick = { onRestart(item.id) }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Mula Semula")
                        }
                        OutlinedButton(
                            onClick = { onDelete(item) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = extColors.danger)
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Padam")
                        }
                    }

                    else -> {
                        // PAUSED / FAILED / CANCELLED
                        if (item.status.canResume) {
                            FilledTonalButton(onClick = { onResume(item.id) }) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Sambung")
                            }
                        }
                        OutlinedButton(onClick = { onRestart(item.id) }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Mula Semula")
                        }
                        OutlinedButton(
                            onClick = { onDelete(item) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = extColors.danger)
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Padam")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

@Composable
private fun MiniTag(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}
