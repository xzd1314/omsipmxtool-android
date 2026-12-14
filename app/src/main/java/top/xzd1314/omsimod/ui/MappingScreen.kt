// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import top.xzd1314.omsimod.R
import top.xzd1314.omsimod.ui.components.BannerSeverity
import top.xzd1314.omsimod.ui.components.BonePreview
import top.xzd1314.omsimod.ui.components.SectionCard
import top.xzd1314.omsimod.ui.components.StatusBanner

private data class MappingGroup(val title: String, val roles: List<String>)

private val mappingGroups = listOf(
    MappingGroup("躯干", listOf("hips", "torso", "head", "neck")),
    MappingGroup("下肢", listOf("left_thigh", "right_thigh", "left_shin", "right_shin")),
    MappingGroup("上肢", listOf("left_arm", "right_arm", "left_elbow", "right_elbow", "left_hand", "right_hand")),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MappingScreen(state: UiState, viewModel: AppViewModel, modifier: Modifier = Modifier) {
    var editingRole by remember { mutableStateOf<String?>(null) }
    var boneFilter by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(viewModel::saveMapping) }
    val loadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::loadMapping) }

    val highlight = state.roles.filter { it.role in setOf("hips", "torso", "head") }
        .mapNotNull { it.detected }.toSet()

    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard(
                title = "骨骼预览",
                iconRes = R.drawable.ic_accessibility_new,
                supporting = "按 PMX 静置姿态绘制；不加载贴图、不模拟动画与物理",
            ) {
                BonePreview(
                    bones = state.model?.bonePoints ?: emptyList(),
                    highlight = highlight,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (state.model == null) {
            item {
                StatusBanner(
                    text = "尚未载入模型。请先在「转换」页选择包含 PMX 的文件夹。",
                    severity = BannerSeverity.NEUTRAL,
                )
            }
        } else {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = viewModel::resetOverrides, modifier = Modifier.weight(1f)) {
                        Icon(painterResource(R.drawable.ic_restart_alt), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("恢复自动")
                    }
                    OutlinedButton(onClick = { saveLauncher.launch("mapping.json") }, modifier = Modifier.weight(1f)) {
                        Icon(painterResource(R.drawable.ic_save), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("保存")
                    }
                    OutlinedButton(onClick = { loadLauncher.launch(arrayOf("application/json", "text/*")) }) {
                        Icon(painterResource(R.drawable.ic_folder_open), null, Modifier.size(18.dp))
                    }
                }
            }

            mappingGroups.forEach { group ->
                item {
                    SectionCard(title = group.title, iconRes = R.drawable.ic_account_tree) {
                        Column {
                            group.roles.forEachIndexed { index, role ->
                                val roleState = state.roles.firstOrNull { it.role == role }
                                MappingRow(
                                    label = ROLE_LABELS[role] ?: role,
                                    state = roleState,
                                    onClick = {
                                        editingRole = role
                                        boneFilter = ""
                                    },
                                    onClear = { viewModel.clearOverride(role) },
                                )
                                if (index != group.roles.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            StatusBanner(
                text = "普通腿骨与唯一对应的 D 腿变形骨位置不一致时会自动改选 D 骨；手动映射始终优先。不要把多个关节指到同一根骨骼。",
                severity = BannerSeverity.NEUTRAL,
            )
        }
    }

    val role = editingRole
    if (role != null) {
        val filtered = remember(boneFilter, state.model) {
            val bones = state.model?.bonePoints?.map { it.name } ?: emptyList()
            if (boneFilter.isBlank()) bones
            else bones.filter { it.contains(boneFilter, ignoreCase = true) }
        }
        ModalBottomSheet(onDismissRequest = { editingRole = null }, sheetState = sheetState) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(
                    "为「${ROLE_LABELS[role] ?: role}」选择骨骼",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = boneFilter,
                    onValueChange = { boneFilter = it },
                    placeholder = { Text("搜索骨骼名称") },
                    singleLine = true,
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(filtered, key = { it }) { bone ->
                        val selected = state.roles.firstOrNull { it.role == role }?.detected == bone
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setOverride(role, bone)
                                    editingRole = null
                                },
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(bone, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                if (selected) {
                                    Icon(painterResource(R.drawable.ic_check_circle), null, Modifier.size(18.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                    if (filtered.isEmpty()) {
                        item { Text("没有匹配的骨骼", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            TextButton(
                onClick = { editingRole = null },
                modifier = Modifier.padding(horizontal = 16.dp),
            ) { Text("关闭") }
        }
    }
}

@Composable
private fun MappingRow(
    label: String,
    state: RoleState?,
    onClick: () -> Unit,
    onClear: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            val detail = when {
                state == null -> "未载入模型"
                state.detected != null && state.overridden -> "手动：${state.detected}"
                state.detected != null -> "自动：${state.detected}"
                else -> state.error ?: "未识别"
            }
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (state?.detected == null) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
        if (state?.overridden == true) {
            TextButton(onClick = onClear) { Text("改回自动") }
        } else {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}