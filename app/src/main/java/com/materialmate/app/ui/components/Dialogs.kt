package com.materialmate.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.domain.BrandCodes
import com.materialmate.app.domain.ColorCodes
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.OriginalSpoolType
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun NameDialog(
    title: String,
    label: String,
    initialValue: String = "",
    confirmText: String = "保存",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember(initialValue) { mutableStateOf(initialValue) }
    val isBlank = value.isBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it.take(30) },
                label = { Text(label) },
                singleLine = true,
                isError = isBlank,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value.trim()) },
                enabled = !isBlank
            ) {
                Text(confirmText)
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
fun BrandDialog(
    title: String,
    initialName: String = "",
    initialCode: String = "",
    codesInUse: Set<String> = emptySet(),
    showOriginalSpoolOption: Boolean = false,
    spoolTypes: List<SpoolTypeEntity> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (name: String, code: String, createOriginalSpool: Boolean) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var code by remember(initialCode) { mutableStateOf(initialCode) }
    var addOriginalSpool by remember { mutableStateOf(showOriginalSpoolOption) }
    val suggestedCode = BrandCodes.of(name)
    val codeTrimmed = code.trim()
    val codeMissing = codeTrimmed.isEmpty()
    val codeTaken = !codeMissing && codesInUse.any { it.equals(codeTrimmed, ignoreCase = true) }
    val isBlank = name.isBlank()
    val originalSpoolName = OriginalSpoolType.defaultName(name)
    val originalSpoolCode = codeTrimmed.uppercase()
    val originalNameTaken = !isBlank && spoolTypes.any {
        it.name.equals(originalSpoolName, ignoreCase = true)
    }
    val originalCodeTaken = originalSpoolCode.isNotEmpty() && spoolTypes.any {
        it.code.equals(originalSpoolCode, ignoreCase = true)
    }
    val canCreateOriginalSpool = showOriginalSpoolOption &&
        !isBlank && !codeMissing && !codeTaken && !originalNameTaken && !originalCodeTaken
    val createOriginalSpool = canCreateOriginalSpool && addOriginalSpool

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(30) },
                    label = { Text("耗材品牌名称") },
                    singleLine = true,
                    isError = isBlank,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { input ->
                        code = input.filter { it in 'A'..'Z' || it in 'a'..'z' }.take(3)
                    },
                    label = { Text("字母标识（必填）") },
                    placeholder = { Text(suggestedCode) },
                    singleLine = true,
                    isError = codeTaken,
                    supportingText = {
                        Text(
                            when {
                                codeTaken -> "该标识已被其他品牌使用"
                                codeMissing -> "不能留空：请填 1–3 个英文字母，可参考 $suggestedCode"
                                else -> "用于入库单号"
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (showOriginalSpoolOption) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = canCreateOriginalSpool) {
                                addOriginalSpool = !addOriginalSpool
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = createOriginalSpool,
                            onCheckedChange = { addOriginalSpool = it },
                            enabled = canCreateOriginalSpool
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "同时新增${if (isBlank) "该品牌" else "「${originalSpoolName}」"}料盘种类",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = if (codeMissing) {
                                    "名称取「品牌名原厂」，代号沿用品牌标识"
                                } else {
                                    "代号 $originalSpoolCode · 默认可拆，可在料盘种类中修改"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            when {
                                originalNameTaken -> Text(
                                    text = "已存在同名料盘种类，不会重复创建",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                originalCodeTaken -> Text(
                                    text = "料盘种类代号「$originalSpoolCode」已被使用，无法同时创建",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), codeTrimmed, createOriginalSpool) },
                enabled = !isBlank && !codeMissing && !codeTaken
            ) {
                Text("保存")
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
fun ColorDialog(
    title: String,
    initialName: String = "",
    initialHex: String = "#FF00696D",
    initialCode: String = "",
    codesInUse: Set<String> = emptySet(),
    confirmText: String = "保存",
    onDismiss: () -> Unit,
    onConfirm: (name: String, hex: String, code: String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var hex by remember(initialHex) { mutableStateOf(initialHex) }
    var code by remember(initialCode) { mutableStateOf(initialCode) }
    val suggestedCode = ColorCodes.of(name)
    val codeTrimmed = code.trim()
    val codeMissing = codeTrimmed.isEmpty()
    val codeTaken = !codeMissing && codesInUse.any { it.equals(codeTrimmed, ignoreCase = true) }
    val isBlank = name.isBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(30) },
                    label = { Text("耗材颜色名称") },
                    singleLine = true,
                    isError = isBlank,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { input ->
                        code = input.filter { it in 'A'..'Z' || it in 'a'..'z' }.take(3)
                    },
                    label = { Text("字母标识（必填）") },
                    placeholder = { Text(suggestedCode) },
                    singleLine = true,
                    isError = codeTaken,
                    supportingText = {
                        Text(
                            when {
                                codeTaken -> "该标识已被其他颜色使用"
                                codeMissing -> "不能留空：请填 1–3 个英文字母，可参考 $suggestedCode"
                                else -> "用于入库单号，建议 2 个字母（IEC 60757）"
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                HsvColorPicker(hex = hex, onHexChange = { hex = it })
                OutlinedTextField(
                    value = hex,
                    onValueChange = { input ->
                        val normalized = input.uppercase().take(9)
                        if (normalized.isEmpty() || normalized.startsWith("#")) {
                            hex = normalized
                        }
                    },
                    label = { Text("色值") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), hex, codeTrimmed) },
                enabled = !isBlank && !codeMissing && !codeTaken
            ) {
                Text(confirmText)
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
fun HsvColorPicker(
    hex: String,
    onHexChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // 全透明色值无法直接换算 HSV，回退到品牌主色
    val baseColor = parseHexColor(hex).let {
        if (it.alpha == 0f) MaterialTheme.colorScheme.primary else it
    }
    val initialState = remember {
        FloatArray(3).also { android.graphics.Color.colorToHSV(baseColor.toArgb(), it) }
    }
    var hue by remember { mutableFloatStateOf(initialState[0]) }
    var saturation by remember { mutableFloatStateOf(initialState[1]) }
    var value by remember { mutableFloatStateOf(initialState[2]) }

    val currentColor = Color(
        android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value))
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(currentColor)
            )
            Text(
                text = hsvToHex(hue, saturation, value),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Spacer(Modifier.height(4.dp))
        PickerSlider(
            label = "色相",
            value = hue,
            valueRange = 0f..360f,
            onValueChange = {
                hue = it
                onHexChange(hsvToHex(it, saturation, value))
            }
        )
        PickerSlider(
            label = "饱和度",
            value = saturation,
            valueRange = 0f..1f,
            onValueChange = {
                saturation = it
                onHexChange(hsvToHex(hue, it, value))
            }
        )
        PickerSlider(
            label = "明度",
            value = value,
            valueRange = 0f..1f,
            onValueChange = {
                value = it
                onHexChange(hsvToHex(hue, saturation, it))
            }
        )
    }
}

@Composable
private fun PickerSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.padding(top = 4.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelMedium)
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange
        )
    }
}

private fun hsvToHex(hue: Float, saturation: Float, value: Float): String =
    String.format(
        Locale.US,
        "#%08X",
        android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value))
    )

/**
 * 库存单卷剩余量调整窗口：拖动料盘按键位快速设定，也可在输入框中精确到克。
 */
@Composable
fun SpoolAmountDialog(
    brandLine: String,
    colorHexes: List<String>,
    unitWeightGrams: Int,
    initialGrams: Int,
    initialNote: String,
    spoolText: String,
    onDismiss: () -> Unit,
    onConfirm: (grams: Int, note: String) -> Unit
) {
    var gramsText by remember(initialGrams, unitWeightGrams) {
        mutableStateOf(initialGrams.coerceIn(0, unitWeightGrams).toString())
    }
    var note by remember(initialNote) { mutableStateOf(initialNote) }

    val parsed = gramsText.toIntOrNull()
    val isBlank = gramsText.isBlank()
    val safeGrams = parsed?.coerceIn(0, unitWeightGrams) ?: 0
    val percent = if (unitWeightGrams > 0) {
        ((safeGrams.toFloat() / unitWeightGrams) * 100f).roundToInt().coerceIn(0, 100)
    } else {
        0
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("调整剩余量") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = brandLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SpoolDial(
                    hexes = colorHexes,
                    grams = safeGrams,
                    totalGrams = unitWeightGrams,
                    onGramsChange = { gramsText = it.toString() }
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "$safeGrams",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        text = "g / $unitWeightGrams g · $percent%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "拖动料盘快速调整（接近 50 g 整档 ±10 g 时自动吸附），或在下方精确到克输入",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = gramsText,
                    onValueChange = { input ->
                        val digits = input.filter { it.isDigit() }.take(6)
                        val value = digits.toIntOrNull()
                        gramsText = when {
                            digits.isEmpty() -> ""
                            value == null -> ""
                            value > unitWeightGrams -> unitWeightGrams.toString()
                            else -> value.toString()
                        }
                    },
                    label = { Text("精确调整") },
                    suffix = { Text("g") },
                    singleLine = true,
                    isError = isBlank,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                if (isBlank) {
                    Text(
                        text = "请输入剩余克数",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SpoolPickerField(value = spoolText, onClick = null, modifier = Modifier.weight(1f))
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(100) },
                        label = { Text("备注") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(safeGrams, note) },
                enabled = !isBlank
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

/**
 * 单卷耗材状态调整窗口，按所选状态显示必填原因。
 */
@Composable
fun StatusDialog(
    ticketNo: String,
    initialStatus: MaterialStatus,
    initialReason: String,
    spoolNumber: String?,
    onDismiss: () -> Unit,
    onConfirm: (status: MaterialStatus, reason: String) -> Unit
) {
    var selected by remember(initialStatus) { mutableStateOf(initialStatus) }
    var discardReason by remember(initialReason) { mutableStateOf(initialReason) }
    var releaseReason by remember { mutableStateOf("") }
    var confirmingLoose by remember { mutableStateOf(false) }
    val needsReleaseReason = spoolNumber != null && initialStatus == MaterialStatus.IN_USE
    val reasonLabel = when (selected) {
        MaterialStatus.DISCARDED -> "废弃理由"
        MaterialStatus.LOOSE -> "退绑原因".takeIf { needsReleaseReason }
        MaterialStatus.UNOPENED, MaterialStatus.IN_USE, MaterialStatus.USED_UP -> null
    }
    val isDiscarding = selected == MaterialStatus.DISCARDED
    val reason = if (isDiscarding) discardReason else releaseReason
    val reasonMissing = reasonLabel != null && reason.isBlank()

    if (confirmingLoose) {
        AlertDialog(
            onDismissRequest = { confirmingLoose = false },
            title = { Text("确认标为散盘") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        if (spoolNumber == null) "该耗材将标为散盘，剩余重量保留。"
                        else "该耗材将标为散盘，剩余重量保留，料盘 $spoolNumber 将解除绑定并回到空闲。"
                    )
                    if (needsReleaseReason) {
                        Text("退绑原因：${releaseReason.trim()}")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onConfirm(MaterialStatus.LOOSE, releaseReason.trim()) },
                    enabled = !reasonMissing
                ) { Text("确认标为散盘") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingLoose = false }) { Text("返回修改") }
            }
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("调整耗材状态") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = ticketNo,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                MaterialStatus.entries.forEach { status ->
                    StatusOptionRow(
                        status = status,
                        selected = selected == status,
                        onSelect = { selected = status }
                    )
                }
                if (reasonLabel != null) {
                    Spacer(Modifier.height(4.dp))
                    RequiredReasonField(
                        value = reason,
                        onValueChange = {
                            if (isDiscarding) discardReason = it
                            else releaseReason = it
                        },
                        label = reasonLabel
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (selected == MaterialStatus.LOOSE && selected != initialStatus) confirmingLoose = true
                    else if (selected == MaterialStatus.LOOSE) onDismiss()
                    else onConfirm(selected, if (isDiscarding) discardReason.trim() else "")
                },
                enabled = !reasonMissing
            ) {
                Text("保存")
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
fun RequiredReasonField(value: String, onValueChange: (String) -> Unit, label: String) {
    val missing = value.isBlank()
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.take(100)) },
        label = { Text("$label（必填）") },
        minLines = 2,
        isError = missing,
        supportingText = if (missing) {
            { Text("请填写$label", color = MaterialTheme.colorScheme.error) }
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun StatusOptionRow(
    status: MaterialStatus,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onSelect)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Column {
            Text(
                text = status.label,
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = status.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
