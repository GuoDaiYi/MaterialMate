package com.materialmate.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.materialmate.app.data.update.UpdateFailureStage
import com.materialmate.app.data.update.UpdateManager
import com.materialmate.app.data.update.UpdatePhase
import com.materialmate.app.data.update.UpdateUiState
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.appStrings
import com.materialmate.app.ui.theme.tnum
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Settings card for the opt-in updater. The switch controls automatic checks,
 * downloads and install prompts; manual checking remains available when off.
 */
@Composable
internal fun UpdateSection(
    manager: UpdateManager,
    currentVersionName: String
) {
    val state by manager.state.collectAsStateWithLifecycle()
    UpdateSection(
        state = state,
        currentVersionName = currentVersionName,
        onAutoUpdateEnabledChange = manager::setAutoUpdateEnabled,
        onWifiOnlyChange = manager::setWifiOnlyAutoDownload,
        onCheck = manager::checkForUpdates,
        onDownload = manager::downloadUpdate,
        onCancelDownload = manager::cancelDownload,
        onInstall = manager::installReadyUpdate,
        onRetry = manager::retry
    )
}

@Composable
internal fun UpdateSection(
    state: UpdateUiState,
    currentVersionName: String,
    onAutoUpdateEnabledChange: (Boolean) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit = {},
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    onRetry: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    WorkshopCard(cornerRadius = 22.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdateAlt,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.autoUpdate,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = s.currentVersion(currentVersionName),
                        style = MaterialTheme.typography.bodySmall.tnum(),
                        color = scheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = state.autoUpdateEnabled,
                    onCheckedChange = onAutoUpdateEnabledChange,
                    modifier = Modifier.semantics { contentDescription = "自动更新开关" }
                )
            }

            if (state.autoUpdateEnabled) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = scheme.outlineVariant.copy(alpha = 0.65f)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(
                            value = state.wifiOnlyAutoDownload,
                            role = Role.Switch,
                            onValueChange = onWifiOnlyChange
                        )
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Wifi,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s.wifiOnlyAuto,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface
                        )
                        Text(
                            text = if (state.wifiOnlyAutoDownload) s.wifiOnlyOn else s.wifiOnlyOff,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = state.wifiOnlyAutoDownload,
                        onCheckedChange = null
                    )
                }
            }

            UpdateStatusBody(state = state, currentVersionName = currentVersionName)

            when (val phase = state.phase) {
                UpdatePhase.Idle, is UpdatePhase.UpToDate -> {
                    FilledTonalButton(
                        onClick = onCheck,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = scheme.secondaryContainer,
                            contentColor = scheme.primary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(s.checkUpdates, fontWeight = FontWeight.SemiBold)
                    }
                }
                UpdatePhase.Checking -> {
                    OutlinedButton(
                        onClick = {},
                        enabled = false,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(s.checkingUpdates)
                    }
                }
                is UpdatePhase.Available -> {
                    Button(
                        onClick = onDownload,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (phase.awaitingCellularConfirmation) s.downloadCellular else s.downloadNew,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                is UpdatePhase.Downloading -> {
                    OutlinedButton(
                        onClick = onCancelDownload,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(s.cancelDownload)
                    }
                }
                is UpdatePhase.Ready -> {
                    Button(
                        onClick = onInstall,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdateAlt,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(s.installNow)
                    }
                }
                is UpdatePhase.Failed -> {
                    Button(
                        onClick = onRetry,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(if (phase.release != null) s.retryDownload else s.retryCheck)
                    }
                }
            }

        }
    }
}

@Composable
private fun UpdateStatusBody(
    state: UpdateUiState,
    currentVersionName: String
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    when (val phase = state.phase) {
        UpdatePhase.Idle -> Unit
        UpdatePhase.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "正在检查新版本…",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
        is UpdatePhase.UpToDate -> Text(
            text = "已是最新版本 v$currentVersionName。",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.primary
        )
        is UpdatePhase.Available -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "发现新版本 v${phase.release.versionName}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface
            )
            if (phase.awaitingCellularConfirmation) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = scheme.tertiaryContainer
                ) {
                    Text(
                        text = "当前为移动网络，已暂停自动下载，确认后可使用流量下载",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
        is UpdatePhase.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val progress = if (phase.totalBytes > 0L) {
                (phase.downloadedBytes.toDouble() / phase.totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
            } else {
                0f
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "正在下载 v${phase.release.versionName}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${(progress * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium.tnum(),
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
            )
            Text(
                text = "${formatUpdateBytes(phase.downloadedBytes)} / ${formatUpdateBytes(phase.totalBytes)}",
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = scheme.onSurfaceVariant
            )
        }
        is UpdatePhase.Ready -> Text(
            text = "新版本 v${phase.release.versionName} 已下载 · 已通过校验（${formatUpdateBytes(phase.sizeBytes)}）",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface
        )
        is UpdatePhase.Failed -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = when (phase.stage) {
                    UpdateFailureStage.CHECK -> "检查更新未完成"
                    UpdateFailureStage.DOWNLOAD -> "下载更新未完成"
                    UpdateFailureStage.VERIFY -> "安装包校验未通过"
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface
            )
            Text(
                text = phase.message,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.error
            )
        }
    }
}

internal fun formatUpdateBytes(bytes: Long): String {
    if (bytes < 1024L * 1024L) {
        return "${(bytes / 1024.0).coerceAtLeast(0.0).roundToInt()} KB"
    }
    return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
}
