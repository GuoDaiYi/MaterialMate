package com.materialmate.app.ui.components

import androidx.compose.foundation.background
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import java.util.Locale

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
fun ColorDialog(
    title: String,
    initialName: String = "",
    initialHex: String = "#FF00696D",
    confirmText: String = "保存",
    onDismiss: () -> Unit,
    onConfirm: (name: String, hex: String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var hex by remember(initialHex) { mutableStateOf(initialHex) }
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
                    label = { Text("颜色名称") },
                    singleLine = true,
                    isError = isBlank,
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
                onClick = { onConfirm(name.trim(), hex) },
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
fun WeightDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember { mutableStateOf("") }
    val isValid = value.trim().toBigDecimalOrNull()?.let { it > java.math.BigDecimal.ZERO } == true

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增重量") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { input ->
                        val filtered = input.filter { it.isDigit() || it == '.' }.take(10)
                        val dot = filtered.indexOf('.')
                        value = if (dot >= 0) {
                            filtered.substring(0, dot + 1) +
                                filtered.substring(dot + 1).filter { it.isDigit() }.take(3)
                        } else {
                            filtered
                        }
                    },
                    label = { Text("重量（kg）") },
                    singleLine = true,
                    isError = value.isNotBlank() && !isValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "按 kg 填写，例如 0.75，最多三位小数",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value.trim()) },
                enabled = isValid
            ) {
                Text("添加")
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
