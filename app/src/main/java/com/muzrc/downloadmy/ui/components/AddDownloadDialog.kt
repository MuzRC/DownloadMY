package com.muzrc.downloadmy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.muzrc.downloadmy.ui.AddDownloadDialogState
import com.muzrc.downloadmy.ui.theme.LocalDownloadMyColors
import com.muzrc.downloadmy.util.FormatUtils

@Composable
fun AddDownloadDialog(
    state: AddDownloadDialogState,
    onDismiss: () -> Unit,
    onUrlChange: (String) -> Unit,
    onFileNameChange: (String) -> Unit,
    onSha256Change: (String) -> Unit,
    onProbe: () -> Unit,
    onStartDownload: () -> Unit
) {
    if (!state.isOpen) return

    val clipboard = LocalClipboardManager.current
    val extColors = LocalDownloadMyColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Tambah Muat Turun ISO",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = state.urlInput,
                    onValueChange = onUrlChange,
                    label = { Text("Pautan HTTP / HTTPS") },
                    placeholder = { Text("https://mirror.../linuxmint-xfce.iso") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val clip = clipboard.getText()?.text
                                if (!clip.isNullOrBlank()) {
                                    onUrlChange(clip.trim())
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = "Tampal URL")
                        }
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(
                        onClick = onProbe,
                        enabled = !state.isProbing && state.urlInput.isNotBlank()
                    ) {
                        if (state.isProbing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Menyemak Mirror...")
                        } else {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Semak Mirror (206)")
                        }
                    }
                }

                // Keputusan Semakan Mirror
                val probe = state.probeResult
                if (probe != null && probe.isSuccess) {
                    val resumeColor = if (probe.supportsResume) extColors.success else extColors.danger
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (probe.supportsResume) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = resumeColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (probe.supportsResume) {
                                    "Resume Disokong (HTTP 206)"
                                } else {
                                    "Amaran: Pelayan tidak menyokong Resume (206)"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = resumeColor
                            )
                        }

                        Text(
                            text = "Saiz Fail: ${FormatUtils.formatBytes(probe.totalBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        state.storageCheck?.let { check ->
                            val storageColor = if (check.hasEnoughSpace) extColors.success else extColors.danger
                            Text(
                                text = "Baki Storan: ${FormatUtils.formatBytes(check.availableBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = storageColor
                            )
                            if (!check.warningMessage.isNullOrBlank()) {
                                Text(
                                    text = check.warningMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (check.hasEnoughSpace) extColors.warning else extColors.danger
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = state.fileNameInput,
                    onValueChange = onFileNameChange,
                    label = { Text("Nama Fail") },
                    placeholder = { Text("linuxmint-xfce-64bit.iso") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.sha256Input,
                    onValueChange = onSha256Change,
                    label = { Text("SHA-256 Rasmi (Pilihan)") },
                    placeholder = { Text("Tampal hash atau baris sha256sum.txt") },
                    supportingText = {
                        val cleaned = FormatUtils.normalizeSha256(state.sha256Input)
                        when {
                            state.sha256Input.isBlank() -> Text("Disyorkan untuk Linux Mint ISO supaya integriti disahkan automatik.")
                            cleaned != null -> Text("Format SHA-256 sah (64 aksara).", color = extColors.success)
                            else -> Text("Format SHA-256 belum lengkap/tidak sah.", color = extColors.danger)
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val clip = clipboard.getText()?.text
                                if (!clip.isNullOrBlank()) {
                                    onSha256Change(clip.trim())
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = "Tampal SHA-256")
                        }
                    }
                )

                if (!state.validationError.isNullOrBlank()) {
                    Text(
                        text = state.validationError,
                        style = MaterialTheme.typography.labelMedium,
                        color = extColors.danger
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onStartDownload,
                enabled = !state.isProbing && state.urlInput.isNotBlank()
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Mula")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup")
            }
        }
    )
}
