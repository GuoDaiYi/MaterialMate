package com.materialmate.app.ui.update

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.materialmate.app.data.update.UpdateDialog
import com.materialmate.app.data.update.UpdateManager
import com.materialmate.app.data.update.UpdateUiState
import com.materialmate.app.ui.settings.formatUpdateBytes

/** Collects the app-scoped updater state in its own composition scope to avoid recomposing the shell. */
@Composable
fun GlobalUpdateDialogHost(manager: UpdateManager) {
    val state by manager.state.collectAsStateWithLifecycle()
    UpdateDialogHost(
        state = state,
        onDismiss = manager::dismissDialog,
        onDownload = manager::downloadUpdate,
        onInstall = manager::installReadyUpdate
    )
}

/** Global update prompts, hosted above the app shell so they appear on every tab. */
@Composable
fun UpdateDialogHost(
    state: UpdateUiState,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit
) {
    when (val dialog = state.dialog) {
        null -> Unit
        is UpdateDialog.NewVersion -> AlertDialog(
            onDismissRequest = onDismiss,
            shape = RoundedCornerShape(24.dp),
            title = { Text(if (dialog.onCellular) "发现新版本（移动网络）" else "发现新版本") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "v${dialog.release.versionName}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (dialog.onCellular) {
                        Text(
                            text = "已开启「仅 Wi-Fi 自动下载」，当前使用蜂窝网络，是否使用流量下载安装包（${formatUpdateBytes(dialog.release.sizeBytes)}）？",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.tertiaryContainer)
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                    releaseNotesPreview(dialog.release.notes)?.let { notes ->
                        Text(
                            text = notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = onDownload, shape = RoundedCornerShape(14.dp)) {
                    Text(if (dialog.onCellular) "使用流量下载" else "下载并安装", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("暂不更新") }
            }
        )

        is UpdateDialog.ReadyToInstall -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("新版本已下载") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "v${dialog.release.versionName}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "安装包已通过完整性、版本与签名校验（${formatUpdateBytes(dialog.sizeBytes)}）。是否立即安装？",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            confirmButton = {
                Button(onClick = onInstall, shape = RoundedCornerShape(999.dp)) {
                    Text("立即安装")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("稍后") }
            }
        )

        is UpdateDialog.DownloadFailed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("下载更新失败") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = dialog.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            confirmButton = {
                Button(onClick = onDownload, shape = RoundedCornerShape(999.dp)) {
                    Text("重试下载")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        )

        is UpdateDialog.InstallFailed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("无法安装更新") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = dialog.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            confirmButton = {
                Button(onClick = onInstall, shape = RoundedCornerShape(999.dp)) {
                    Text("重试安装")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("稍后") }
            }
        )
    }
}

private fun releaseNotesPreview(notes: String): String? {
    val cleaned = notes.trim().replace(Regex("\\n{3,}"), "\n\n")
    if (cleaned.isBlank()) return null
    return if (cleaned.length <= 420) cleaned else cleaned.take(420).trimEnd() + "…"
}
