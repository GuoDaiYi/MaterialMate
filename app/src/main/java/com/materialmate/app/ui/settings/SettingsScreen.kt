package com.materialmate.app.ui.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.R
import com.materialmate.app.data.backup.BackupPasswords
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.di.AppContainer
import com.materialmate.app.ui.components.BrandDialog
import com.materialmate.app.ui.components.ColorDialog
import com.materialmate.app.ui.components.ColorSwatch
import com.materialmate.app.ui.components.DetachabilityChips
import com.materialmate.app.ui.components.NameDialog
import com.materialmate.app.ui.components.detachabilityLabel
import kotlinx.coroutines.CancellationException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()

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
    var showSpoolTypeEditor by remember { mutableStateOf(false) }
    var editingSpoolType by remember { mutableStateOf<SpoolTypeEntity?>(null) }
    var deletingSpoolType by remember { mutableStateOf<SpoolTypeEntity?>(null) }
    var showAbout by remember { mutableStateOf(false) }

    // Backup passphrases are intentionally kept in plain `remember` state only
    // (never rememberSaveable / ViewModel / DataStore / logs) and cleared as
    // soon as the password dialog is confirmed or dismissed.
    var showExportPasswordDialog by remember { mutableStateOf(false) }
    var pendingExportPassword by remember { mutableStateOf<String?>(null) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }

    var brandsExpanded by rememberSaveable { mutableStateOf(false) }
    var typesExpanded by rememberSaveable { mutableStateOf(false) }
    var subtypesExpanded by rememberSaveable { mutableStateOf(false) }
    var colorsExpanded by rememberSaveable { mutableStateOf(false) }
    var spoolTypesExpanded by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val versionName = remember { appVersionName(context) }

    // Export step 2: after the passphrase dialog, let the user pick a save
    // location. The password is consumed exactly once in this callback and
    // cleared immediately, whether the picker returned a URI or was cancelled.
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val password = pendingExportPassword
        pendingExportPassword = null
        if (uri != null && password != null) {
            viewModel.exportBackup(uri, password)
        }
    }
    // Import step 1: accept any document the user picks; the archive itself
    // is validated (magic/format/schema/GCM tag) before anything is restored.
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        pendingImportUri = uri
    }

    LaunchedEffect(viewModel, snackbarHostState) {
        // Collect the one-shot message flow directly. `snapshotFlow { state.value.message }`
        // never re-emits: reading a StateFlow's `value` is not a Compose snapshot read.
        viewModel.messages.collect { text ->
            viewModel.consumeMessage()
            snackbarHostState.showSnackbar(text)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "在这里管理入库时可选的耗材字典和料盘种类，点击分组可展开或收起。修改名称会同步更新库存显示。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            DictionarySection(
                title = "耗材品牌",
                count = state.brands.size,
                expanded = brandsExpanded,
                onToggle = { brandsExpanded = !brandsExpanded },
                onAdd = { addingBrand = true }
            ) {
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
            DictionarySection(
                title = "耗材种类",
                count = state.types.size,
                expanded = typesExpanded,
                onToggle = { typesExpanded = !typesExpanded },
                onAdd = { addingType = true }
            ) {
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
            DictionarySection(
                title = "耗材子项",
                count = state.subtypes.size,
                expanded = subtypesExpanded,
                onToggle = { subtypesExpanded = !subtypesExpanded },
                onAdd = { addingSubtype = true }
            ) {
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
            DictionarySection(
                title = "耗材颜色",
                count = state.colors.size,
                expanded = colorsExpanded,
                onToggle = { colorsExpanded = !colorsExpanded },
                onAdd = { addingColor = true }
            ) {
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
        item {
            DictionarySection(
                title = "料盘种类",
                count = state.spoolTypes.size,
                expanded = spoolTypesExpanded,
                onToggle = { spoolTypesExpanded = !spoolTypesExpanded },
                onAdd = {
                    editingSpoolType = null
                    showSpoolTypeEditor = true
                }
            ) {
                state.spoolTypes.forEachIndexed { index, type ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    DictionaryRow(
                        name = type.name,
                        code = "${type.code} · 默认${detachabilityLabel(type.detachableByDefault)}",
                        onEdit = {
                            editingSpoolType = type
                            showSpoolTypeEditor = true
                        },
                        onDelete = { deletingSpoolType = type }
                    )
                }
            }
        }

        item {
            BackupSection(
                busy = backupBusy,
                onExportClick = {
                    if (!backupBusy) showExportPasswordDialog = true
                },
                onImportClick = {
                    if (!backupBusy) {
                        pendingImportUri = null
                        importLauncher.launch(arrayOf("*/*"))
                    }
                }
            )
        }

        item {
            Surface(
                onClick = { showAbout = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "关于",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "材小管 · 版本 $versionName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showAbout) {
        AboutDialog(
            versionName = versionName,
            onDismiss = { showAbout = false }
        )
    }

    if (showExportPasswordDialog) {
        BackupPasswordDialog(
            title = "导出加密备份",
            description = "备份包含当前全部库存、流水、采购、字典与料盘数据，使用口令加密为 .mmbak 文件并保存到本机。口令不会保存在任何地方，忘记后无法恢复备份。",
            confirmLabel = "下一步：选择保存位置",
            confirmInput = true,
            busy = backupBusy,
            onDismiss = { showExportPasswordDialog = false },
            onConfirm = { password ->
                showExportPasswordDialog = false
                pendingExportPassword = password
                exportLauncher.launch(defaultBackupFileName())
            }
        )
    }

    pendingImportUri?.let { uri ->
        BackupPasswordDialog(
            title = "导入并恢复",
            description = "恢复会覆盖当前全部数据（库存、流水、采购、字典与料盘），且无法撤销。请输入所选备份文件的加密口令；只有在口令正确、文件完整且版本一致时才会执行恢复。",
            confirmLabel = "确认覆盖并恢复",
            confirmInput = false,
            busy = backupBusy,
            onDismiss = { pendingImportUri = null },
            onConfirm = { password ->
                pendingImportUri = null
                viewModel.importBackup(uri, password)
            }
        )
    }

    if (showSpoolTypeEditor) {
        SpoolTypeDialog(
            initial = editingSpoolType,
            types = state.spoolTypes,
            onDismiss = { showSpoolTypeEditor = false },
            onConfirm = { name, code, detachable ->
                viewModel.saveSpoolType(editingSpoolType, name, code, detachable)
                showSpoolTypeEditor = false
            }
        )
    }
    deletingSpoolType?.let { type ->
        DeleteDialog(
            title = "删除料盘种类",
            name = type.name,
            loadUsage = { viewModel.spoolTypeUsage(type.id) },
            usageLabel = "个料盘使用该种类",
            blockWhenUsed = true,
            onDismiss = { deletingSpoolType = null },
            onConfirm = {
                deletingSpoolType = null
                viewModel.deleteSpoolType(type)
            }
        )
    }
    if (addingBrand) {
        BrandDialog(
            title = "新增耗材品牌",
            codesInUse = state.brands.map { it.code }.filter { it.isNotBlank() }.toSet(),
            showOriginalSpoolOption = true,
            spoolTypes = state.spoolTypes,
            onDismiss = { addingBrand = false },
            onConfirm = { name, code, createOriginalSpool ->
                addingBrand = false
                viewModel.addBrand(name, code, createOriginalSpool)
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
            onConfirm = { name, code, _ ->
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
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onToggle)
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${count} 项",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (expanded) "收起$title" else "展开$title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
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
            if (expanded) {
                Spacer(Modifier.height(4.dp))
                content()
            }
        }
    }
}

@Composable
private fun AboutDialog(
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
                    // 背景与前景都是 108dp 自适应图标图层；前景放大到 96dp，
                    // 让中央 72dp 可见区（料盘 + 外圈）正好填满 64dp 圆形。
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
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AboutInfoBlock(
                    title = "应用介绍",
                    body = "面向学校兴趣社团 3D 打印室的耗材库存管理工具，支持登记入库、消耗登记、库存管理与数据统计。"
                )
                AboutInfoBlock(
                    title = "数据与隐私",
                    body = "无需登录、无需联网，所有数据仅保存在本机，不会上传或与第三方共享。"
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
private fun BackupSection(
    busy: Boolean,
    onExportClick: () -> Unit,
    onImportClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "备份与恢复",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "在本机导出经口令加密的 .mmbak 备份，或从备份文件导入并覆盖恢复。" +
                    "全程离线、无需网络或存储权限。导入会覆盖当前全部数据，请谨慎操作。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onExportClick,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Text("导出加密备份", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onImportClick,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Text("导入并恢复", maxLines = 1)
                }
            }
            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "正在处理备份，请稍候…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Text(
                    text = "备份口令至少 ${BackupPasswords.MIN_LENGTH} 个字符；口令不会上传或保存，忘记后备份无法恢复。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Passphrase dialog shared by export (passphrase entered twice) and import
 * (passphrase for the chosen file, with an explicit overwrite warning).
 * The passphrase lives only in this dialog's disposable `remember` state.
 */
@Composable
private fun BackupPasswordDialog(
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

/** Default `.mmbak` document name suggested to the system create-document picker. */
private fun defaultBackupFileName(): String {
    val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
    return "MaterialMate-backup-$stamp.mmbak"
}

@Suppress("DEPRECATION")
private fun appVersionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
}.getOrNull().orEmpty().ifBlank { "未知" }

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
private fun SpoolTypeDialog(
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
