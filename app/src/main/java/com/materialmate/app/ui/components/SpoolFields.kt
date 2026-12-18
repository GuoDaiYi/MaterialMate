package com.materialmate.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity

fun detachabilityLabel(detachable: Boolean): String = if (detachable) "可拆" else "不可拆"

@Composable
fun SpoolPickerField(
    value: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    label: String = "料盘"
) {
    Box(modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            shape = RoundedCornerShape(12.dp),
            trailingIcon = if (onClick != null) ({
                Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
            }) else null,
            modifier = Modifier.fillMaxWidth()
        )
        if (onClick != null) {
            Box(
                Modifier.matchParentSize()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button, onClick = onClick)
                    .semantics { contentDescription = "$label，$value" }
            )
        }
    }
}

@Composable
fun DetachabilityChips(selected: Boolean?, onSelect: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = selected == true, onClick = { onSelect(true) }, label = { Text("可拆") })
        FilterChip(selected = selected == false, onClick = { onSelect(false) }, label = { Text("不可拆") })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpoolTypeFields(
    types: List<SpoolTypeEntity>,
    typeId: Long?,
    detachable: Boolean?,
    onSpecChange: (Long, Boolean) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = types.firstOrNull { it.id == typeId }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = types.isNotEmpty() && it }
        ) {
            OutlinedTextField(
                value = selected?.let { "${it.name} · ${it.code}" }.orEmpty(),
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                label = { Text("料盘种类") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                types.forEach { type ->
                    DropdownMenuItem(
                        text = { Text("${type.name} · ${type.code}") },
                        onClick = {
                            onSpecChange(type.id, type.detachableByDefault)
                            expanded = false
                        }
                    )
                }
            }
        }
        if (selected != null) {
            DetachabilityChips(detachable) { onSpecChange(selected.id, it) }
        } else if (types.isEmpty()) {
            Text("请先在设置中添加料盘种类", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun AvailableSpoolPicker(
    spools: List<SpoolRecord>,
    selectedId: Long?,
    onSelect: (Long) -> Unit
) {
    var query by remember { mutableStateOf("") }
    if (spools.isEmpty()) {
        Text("暂无可绑定的空闲料盘", style = MaterialTheme.typography.bodyMedium)
        return
    }

    OutlinedTextField(
        value = query,
        onValueChange = { query = it.take(50) },
        label = { Text("搜索盘号或种类") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    val matches = spools.filter {
        it.displayName.contains(query.trim(), ignoreCase = true) ||
            it.typeCode.contains(query.trim(), ignoreCase = true)
    }
    if (matches.isEmpty()) Text("没有匹配的空闲料盘")
    LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
        items(matches, key = { it.spool.id }) { record ->
            val selected = record.spool.id == selectedId
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected, role = Role.RadioButton) { onSelect(record.spool.id) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                RadioButton(selected = selected, onClick = null)
                Column {
                    Text(record.displayName, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        detachabilityLabel(record.spool.detachable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}
