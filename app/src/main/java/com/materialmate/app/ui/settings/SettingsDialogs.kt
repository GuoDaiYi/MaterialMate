package com.materialmate.app.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.materialmate.app.R
import com.materialmate.app.data.backup.BackupPasswords
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.ui.components.DetachabilityChips
import kotlinx.coroutines.CancellationException

@Composable
internal fun AboutDialog(
    versionName: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("关于材小管") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_background),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = "材小管应用图标",
                        modifier = Modifier.requiredSize(96.dp)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "材小管",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "MaterialMate",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "版本 $versionName",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AboutInfoBlock(
                    title = "应用介绍",
                    body = "面向学校兴趣社团 3D 打印室的耗材库存管理工具，支持登记入库、消耗登记、库存管理与数据统计。"
                )
                AboutInfoBlock(
                    title = "数据与隐私",
                    body = "核心功能无需登录、无需联网，库存与统计等数据仅保存在本机。仅当你开启自动更新或手动检查更新时，应用会访问 GitHub Releases 获取版本信息与安装包，不会上传任何库存或个人信息。"
                )
                AboutInfoBlock(
                    title = "开源许可",
                    body = "基于 MIT License 开源，使用 Kotlin、Jetpack Compose、Material 3、Room 与 DataStore 构建。"
                )
                Text(
                    text = "© 2026 GuoDaiYi",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun AboutInfoBlock(
    title: String,
    body: String
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun BackupPasswordDialog(
    title: String,
    description: String,
    confirmLabel: String,
    confirmInput: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    val submit: () -> Unit = {
        val problem = BackupPasswords.problem(password)
        when {
            problem != null -> error = problem
            confirmInput && password != confirmation -> error = "两次输入的口令不一致，请重新输入"
            else -> {
                val accepted = password
                password = ""
                confirmation = ""
                error = null
                onConfirm(accepted)
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        error = null
                    },
                    label = { Text(if (confirmInput) "设置备份口令" else "备份口令") },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = if (confirmInput) ImeAction.Next else ImeAction.Done
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (confirmInput) {
                    OutlinedTextField(
                        value = confirmation,
                        onValueChange = {
                            confirmation = it
                            error = null
                        },
                        label = { Text("再次输入口令") },
                        singleLine = true,
                        enabled = !busy,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "口令至少 ${BackupPasswords.MIN_LENGTH} 个字符，且不能全为空格。两次输入需一致。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                error?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = !busy) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        }
    )
}

@Composable
internal fun DeleteDialog(
    title: String,
    name: String,
    loadUsage: suspend () -> Int,
    usageLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    blockWhenUsed: Boolean = false
) {
    var usage by remember(title, name) { mutableStateOf<Result<Int>?>(null) }
    LaunchedEffect(title, name) {
        usage = try {
            Result.success(loadUsage())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
    val usageCount = usage?.getOrNull() ?: 0
    val usageText = when {
        usage == null -> "正在查询关联库存…"
        usage?.isFailure == true -> "无法读取关联库存，请退出弹窗后重试。"
        usageCount > 0 && blockWhenUsed -> "当前有 $usageCount $usageLabel，无法删除。"
        usageCount > 0 -> "当前有 $usageCount $usageLabel。删除后原有库存仍保留该名称，不会丢失数据。"
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("确定删除「$name」吗？")
                if (usageText != null) {
                    Text(
                        text = usageText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = usage?.isSuccess == true && (!blockWhenUsed || usageCount == 0),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text("删除")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
internal fun SpoolTypeDialog(
    initial: SpoolTypeEntity?,
    types: List<SpoolTypeEntity>,
    onDismiss: () -> Unit,
    onConfirm: (String, String, Boolean) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var code by remember { mutableStateOf(initial?.code.orEmpty()) }
    var detachable by remember { mutableStateOf(initial?.detachableByDefault) }
    val nameTaken = types.any { it.id != initial?.id && it.name.equals(name.trim(), ignoreCase = true) }
    val codeTaken = types.any { it.id != initial?.id && it.code.equals(code, ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新增料盘种类" else "修改料盘种类") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(30) },
                    label = { Text("种类名称") },
                    isError = nameTaken,
                    supportingText = if (nameTaken) ({ Text("该名称已存在") }) else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { input ->
                        code = input.filter { it in 'A'..'Z' || it in 'a'..'z' }.take(3).uppercase()
                    },
                    label = { Text("种类代号") },
                    isError = codeTaken,
                    supportingText = { Text(if (codeTaken) "该代号已被使用" else "1–3 个英文字母") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("登记新盘时的默认可拆设置")
                DetachabilityChips(detachable) { detachable = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && code.isNotBlank() && !nameTaken && !codeTaken && detachable != null,
                onClick = { detachable?.let { onConfirm(name, code, it) } }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
