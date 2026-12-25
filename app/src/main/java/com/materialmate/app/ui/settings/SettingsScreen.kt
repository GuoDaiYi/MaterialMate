package com.materialmate.app.ui.settings

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.data.backup.BackupPasswords
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.settings.ThemeMode
import com.materialmate.app.di.AppContainer
import com.materialmate.app.ui.components.BrandDialog
import com.materialmate.app.ui.components.ColorDialog
import com.materialmate.app.ui.components.ColorSwatch
import com.materialmate.app.ui.components.NameDialog
import com.materialmate.app.ui.components.detachabilityLabel
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.WorkshopSegmentedControl
import com.materialmate.app.ui.theme.tnum
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    dynamicColorEnabled: Boolean = false,
    onDynamicColorChange: (Boolean) -> Unit = {},
    onOpenOnboarding: () -> Unit = {}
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

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val password = pendingExportPassword
        pendingExportPassword = null
        if (uri != null && password != null) {
            viewModel.exportBackup(uri, password)
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        pendingImportUri = uri
    }

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.messages.collect { text ->
            viewModel.consumeMessage()
            snackbarHostState.showSnackbar(text)
        }
    }

    LaunchedEffect(container.updateManager, snackbarHostState) {
        container.updateManager.messages.collect { text ->
            snackbarHostState.showSnackbar(text)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "appearance") {
            AppearanceSection(
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange,
                dynamicColorEnabled = dynamicColorEnabled,
                onDynamicColorChange = onDynamicColorChange
            )
        }

        item(key = "update") {
            UpdateSection(
                manager = container.updateManager,
                currentVersionName = versionName
            )
        }

        item(key = "dictionaries") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsGroupCaption(
                    title = "基础字典",
                    subtitle = "管理入库可选字典与料盘种类，改名同步历史库存"
                )
                WorkshopCard(cornerRadius = 22.dp) {
                    GroupedDictionaryItem(
                        icon = Icons.Outlined.Sell,
                        title = "耗材品牌",
                        count = state.brands.size,
                        expanded = brandsExpanded,
                        onToggle = { brandsExpanded = !brandsExpanded },
                        onAdd = { addingBrand = true }
                    ) {
                        state.brands.forEachIndexed { index, brand ->
                            if (index > 0) DictionaryItemDivider()
                            DictionaryRow(
                                name = brand.name,
                                code = brand.code,
                                onEdit = { editingBrand = brand },
                                onDelete = { deletingBrand = brand }
                            )
                        }
                    }
                    GroupRowDivider()
                    GroupedDictionaryItem(
                        icon = Icons.Outlined.Category,
                        title = "耗材种类",
                        count = state.types.size,
                        expanded = typesExpanded,
                        onToggle = { typesExpanded = !typesExpanded },
                        onAdd = { addingType = true }
                    ) {
                        state.types.forEachIndexed { index, type ->
                            if (index > 0) DictionaryItemDivider()
                            DictionaryRow(
                                name = type.name,
                                onEdit = { editingType = type },
                                onDelete = { deletingType = type }
                            )
                        }
                    }
                    GroupRowDivider()
                    GroupedDictionaryItem(
                        icon = Icons.Outlined.Layers,
                        title = "耗材子项",
                        count = state.subtypes.size,
                        expanded = subtypesExpanded,
                        onToggle = { subtypesExpanded = !subtypesExpanded },
                        onAdd = { addingSubtype = true }
                    ) {
                        state.subtypes.forEachIndexed { index, subtype ->
                            if (index > 0) DictionaryItemDivider()
                            DictionaryRow(
                                name = subtype.name,
                                onEdit = { editingSubtype = subtype },
                                onDelete = { deletingSubtype = subtype }
                            )
                        }
                    }
                    GroupRowDivider()
                    GroupedDictionaryItem(
                        icon = Icons.Outlined.Palette,
                        title = "耗材颜色",
                        count = state.colors.size,
                        expanded = colorsExpanded,
                        onToggle = { colorsExpanded = !colorsExpanded },
                        onAdd = { addingColor = true }
                    ) {
                        state.colors.forEachIndexed { index, color ->
                            if (index > 0) DictionaryItemDivider()
                            DictionaryRow(
                                name = color.name,
                                hex = color.hex,
                                code = color.code,
                                onEdit = { editingColor = color },
                                onDelete = { deletingColor = color }
                            )
                        }
                    }
                    GroupRowDivider()
                    GroupedDictionaryItem(
                        icon = Icons.Outlined.Album,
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
                            if (index > 0) DictionaryItemDivider()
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
            }
        }

        item(key = "backup") {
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

        item(key = "onboarding-replay") {
            WorkshopCard(
                cornerRadius = 20.dp,
                onClick = onOpenOnboarding
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "新手引导",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "重新查看使用流程与料盘说明",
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

        item(key = "about") {
            WorkshopCard(
                cornerRadius = 20.dp,
                onClick = { showAbout = true }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "关于",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "材小管 · 版本 $versionName",
                            style = MaterialTheme.typography.bodySmall.tnum(),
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
private fun SettingsGroupCaption(title: String, subtitle: String) {
    Column(modifier = Modifier.padding(horizontal = 4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AppearanceSection(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColorEnabled: Boolean,
    onDynamicColorChange: (Boolean) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "外观主题",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = scheme.onBackground,
            modifier = Modifier.semantics { heading() }
        )
        // 三张可视化主题色卡，替代传统胶囊分段器
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ThemeSwatchTile(
                label = "跟随系统",
                icon = Icons.Outlined.BrightnessAuto,
                previewBg = scheme.primaryContainer,
                previewInk = scheme.onPrimaryContainer,
                selected = themeMode == ThemeMode.SYSTEM,
                onClick = { onThemeModeChange(ThemeMode.SYSTEM) },
                modifier = Modifier.weight(1f)
            )
            ThemeSwatchTile(
                label = "浅色",
                icon = Icons.Outlined.LightMode,
                previewBg = Color(0xFFF6F8F4),
                previewInk = Color(0xFF172119),
                selected = themeMode == ThemeMode.LIGHT,
                onClick = { onThemeModeChange(ThemeMode.LIGHT) },
                modifier = Modifier.weight(1f)
            )
            ThemeSwatchTile(
                label = "深色",
                icon = Icons.Outlined.DarkMode,
                previewBg = Color(0xFF151C16),
                previewInk = Color(0xFFE4ECE4),
                selected = themeMode == ThemeMode.DARK,
                onClick = { onThemeModeChange(ThemeMode.DARK) },
                modifier = Modifier.weight(1f)
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = scheme.surface,
                border = BorderStroke(1.dp, scheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .toggleable(
                            value = dynamicColorEnabled,
                            role = Role.Switch,
                            onValueChange = onDynamicColorChange
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "动态配色",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface
                        )
                        Text(
                            text = if (dynamicColorEnabled) "已跟随系统壁纸取色" else "使用清植浅绿品牌配色",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = dynamicColorEnabled,
                        onCheckedChange = null
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeSwatchTile(
    label: String,
    icon: ImageVector,
    previewBg: Color,
    previewInk: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) scheme.primaryContainer else scheme.surface,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) scheme.primary else scheme.outlineVariant
        ),
        modifier = modifier.heightIn(min = 84.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(previewBg)
                    .border(1.dp, scheme.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = previewInk,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun GroupedDictionaryItem(
    icon: ImageVector,
    title: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAdd: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(
                    onClickLabel = if (expanded) "收起$title" else "展开$title",
                    onClick = onToggle
                )
                .semantics {
                    stateDescription = if (expanded) "已展开，共 $count 项" else "已收起，共 $count 项"
                }
                .padding(start = 14.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(scheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$count 项",
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = scheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(scheme.surfaceContainer)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
            IconButton(
                onClick = onAdd,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "新增$title",
                    tint = scheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(end = 6.dp)
                    .size(20.dp)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(scheme.surfaceContainerLow)
                    .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 6.dp),
                content = content
            )
        }
    }
}

@Composable
private fun GroupRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 60.dp, end = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    )
}

@Composable
private fun DictionaryItemDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    )
}

@Composable
private fun BackupSection(
    busy: Boolean,
    onExportClick: () -> Unit,
    onImportClick: () -> Unit
) {
    WorkshopCard(cornerRadius = 22.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "备份与恢复",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }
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
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Text("导出加密备份", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onImportClick,
                    enabled = !busy,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Text("导入并恢复", fontWeight = FontWeight.SemiBold, maxLines = 1)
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
            .heightIn(min = 48.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hex != null) {
            ColorSwatch(hex = hex, size = 18.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!code.isNullOrBlank()) {
            Text(
                text = code,
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Edit, contentDescription = "修改 $name", modifier = Modifier.size(19.dp))
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除 $name", modifier = Modifier.size(19.dp))
        }
    }
}

private fun defaultBackupFileName(): String {
    val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
    return "MaterialMate-backup-$stamp.mmbak"
}

@Suppress("DEPRECATION")
private fun appVersionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
}.getOrNull().orEmpty().ifBlank { "未知" }
