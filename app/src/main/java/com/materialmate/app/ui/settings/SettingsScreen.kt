package com.materialmate.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.di.AppContainer
import com.materialmate.app.ui.components.BrandDialog
import com.materialmate.app.ui.components.ColorDialog
import com.materialmate.app.ui.components.ColorSwatch
import com.materialmate.app.ui.components.NameDialog
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()

    var addingBrand by remember { mutableStateOf(false) }
    var editingBrand by remember { mutableStateOf<BrandEntity?>(null) }
    var deletingBrand by remember { mutableStateOf<BrandEntity?>(null) }

    var addingType by remember { mutableStateOf(false) }
    var editingType by remember { mutableStateOf<MaterialTypeEntity?>(null) }
    var deletingType by remember { mutableStateOf<MaterialTypeEntity?>(null) }

    var addingSubtype by remember { mutableStateOf(false) }
    var editingSubtype by remember { mutableStateOf<MaterialSubtypeEntity?>(null) }
    var deletingSubtype by remember { mutableStateOf<MaterialSubtypeEntity?>(null) }

    var addingColor by remember { mutableStateOf(false) }
    var editingColor by remember { mutableStateOf<ColorLabelEntity?>(null) }
    var deletingColor by remember { mutableStateOf<ColorLabelEntity?>(null) }

    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "在这里统一管理入库时可选的耗材品牌、耗材种类、耗材子项和耗材颜色。修改名称会同步更新已有库存。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            DictionarySection(title = "耗材品牌", onAdd = { addingBrand = true }) {
                state.brands.forEachIndexed { index, brand ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    DictionaryRow(
                        name = brand.name,
                        code = brand.code,
                        onEdit = { editingBrand = brand },
                        onDelete = { deletingBrand = brand }
                    )
                }
            }
        }

        item {
            DictionarySection(title = "耗材种类", onAdd = { addingType = true }) {
                state.types.forEachIndexed { index, type ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    DictionaryRow(
                        name = type.name,
                        onEdit = { editingType = type },
                        onDelete = { deletingType = type }
                    )
                }
            }
        }

        item {
            DictionarySection(title = "耗材子项", onAdd = { addingSubtype = true }) {
                state.subtypes.forEachIndexed { index, subtype ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    DictionaryRow(
                        name = subtype.name,
                        onEdit = { editingSubtype = subtype },
                        onDelete = { deletingSubtype = subtype }
                    )
                }
            }
        }

        item {
            DictionarySection(title = "耗材颜色", onAdd = { addingColor = true }) {
                state.colors.forEachIndexed { index, color ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    DictionaryRow(
                        name = color.name,
                        hex = color.hex,
                        code = color.code,
                        onEdit = { editingColor = color },
                        onDelete = { deletingColor = color }
                    )
                }
            }
        }
    }

    if (addingBrand) {
        BrandDialog(
            title = "新增耗材品牌",
            codesInUse = state.brands.map { it.code }.filter { it.isNotBlank() }.toSet(),
            onDismiss = { addingBrand = false },
            onConfirm = { name, code ->
                addingBrand = false
                viewModel.addBrand(name, code)
            }
        )
    }

    editingBrand?.let { brand ->
        BrandDialog(
            title = "修改耗材品牌",
            initialName = brand.name,
            initialCode = brand.code,
            codesInUse = state.brands
                .filter { it.id != brand.id }
                .map { it.code }
                .filter { it.isNotBlank() }
                .toSet(),
            onDismiss = { editingBrand = null },
            onConfirm = { name, code ->
                editingBrand = null
                viewModel.renameBrand(brand, name, code)
            }
        )
    }

    deletingBrand?.let { brand ->
        DeleteDialog(
            title = "删除耗材品牌",
            name = brand.name,
            loadUsage = { viewModel.brandUsage(brand.name) },
            usageLabel = "卷库存使用了该品牌",
            onDismiss = { deletingBrand = null },
            onConfirm = {
                deletingBrand = null
                viewModel.deleteBrand(brand)
            }
        )
    }

    if (addingType) {
        NameDialog(
            title = "新增耗材种类",
            label = "耗材种类名称",
            onDismiss = { addingType = false },
            onConfirm = { name ->
                addingType = false
                viewModel.addType(name)
            }
        )
    }

    editingType?.let { type ->
        NameDialog(
            title = "修改耗材种类",
            label = "耗材种类名称",
            initialValue = type.name,
            onDismiss = { editingType = null },
            onConfirm = { name ->
                editingType = null
                viewModel.renameType(type, name)
            }
        )
    }

    deletingType?.let { type ->
        DeleteDialog(
            title = "删除耗材种类",
            name = type.name,
            loadUsage = { viewModel.typeUsage(type.name) },
            usageLabel = "卷库存使用了该种类",
            onDismiss = { deletingType = null },
            onConfirm = {
                deletingType = null
                viewModel.deleteType(type)
            }
        )
    }

    if (addingSubtype) {
        NameDialog(
            title = "新增耗材子项",
            label = "耗材子项名称",
            onDismiss = { addingSubtype = false },
            onConfirm = { name ->
                addingSubtype = false
                viewModel.addSubtype(name)
            }
        )
    }

    editingSubtype?.let { subtype ->
        NameDialog(
            title = "修改耗材子项",
            label = "耗材子项名称",
            initialValue = subtype.name,
            onDismiss = { editingSubtype = null },
            onConfirm = { name ->
                editingSubtype = null
                viewModel.renameSubtype(subtype, name)
            }
        )
    }

    deletingSubtype?.let { subtype ->
        DeleteDialog(
            title = "删除耗材子项",
            name = subtype.name,
            loadUsage = { viewModel.subtypeUsage(subtype.name) },
            usageLabel = "卷库存使用了该子项",
            onDismiss = { deletingSubtype = null },
            onConfirm = {
                deletingSubtype = null
                viewModel.deleteSubtype(subtype)
            }
        )
    }

    if (addingColor) {
        ColorDialog(
            title = "新增耗材颜色",
            codesInUse = state.colors.map { it.code }.filter { it.isNotBlank() }.toSet(),
            onDismiss = { addingColor = false },
            onConfirm = { name, hex, code ->
                addingColor = false
                viewModel.addColor(name, hex, code)
            }
        )
    }

    editingColor?.let { color ->
        ColorDialog(
            title = "修改耗材颜色",
            initialName = color.name,
            initialHex = color.hex,
            initialCode = color.code,
            codesInUse = state.colors
                .filter { it.id != color.id }
                .map { it.code }
                .filter { it.isNotBlank() }
                .toSet(),
            onDismiss = { editingColor = null },
            onConfirm = { name, hex, code ->
                editingColor = null
                viewModel.renameColor(color, name, hex, code)
            }
        )
    }

    deletingColor?.let { color ->
        DeleteDialog(
            title = "删除耗材颜色",
            name = color.name,
            loadUsage = { viewModel.colorUsage(color.name) },
            usageLabel = "卷库存使用了该颜色",
            onDismiss = { deletingColor = null },
            onConfirm = {
                deletingColor = null
                viewModel.deleteColor(color)
            }
        )
    }
}

@Composable
private fun DictionarySection(
    title: String,
    onAdd: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                AssistChip(
                    onClick = onAdd,
                    label = { Text("新增") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
            }
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun DictionaryRow(
    name: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    hex: String? = null,
    code: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hex != null) {
            ColorSwatch(hex = hex, size = 20.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = name,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!code.isNullOrBlank()) {
            Text(
                text = code,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        IconButton(onClick = onEdit) {
            Icon(Icons.Outlined.Edit, contentDescription = "修改")
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除")
        }
    }
}

@Composable
private fun DeleteDialog(
    title: String,
    name: String,
    loadUsage: suspend () -> Int,
    usageLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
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
                enabled = usage?.isSuccess == true,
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
