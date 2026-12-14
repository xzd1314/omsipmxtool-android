// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.xzd1314.omsimod.R
import top.xzd1314.omsimod.data.Saf
import top.xzd1314.omsimod.ui.components.BannerSeverity
import top.xzd1314.omsimod.ui.components.KeyValueRow
import top.xzd1314.omsimod.ui.components.SectionCard
import top.xzd1314.omsimod.ui.components.StatChip
import top.xzd1314.omsimod.ui.components.StatusBanner
import java.io.File
import java.util.Locale

@Composable
fun ConvertScreen(state: UiState, viewModel: AppViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::onFolderPicked)
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::onSinglePmxPicked)
    }
    var showPmxChooser by remember { mutableStateOf(false) }
    val failedRoles = state.roles.count { it.error != null }

    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.error != null) {
            item {
                StatusBanner(
                    text = state.error,
                    severity = BannerSeverity.ERROR,
                    title = "未能完成",
                )
            }
        }

        item {
            SectionCard(
                title = "源模型",
                iconRes = R.drawable.ic_folder_open,
                supporting = "建议选择包含 PMX 与贴图的完整配布文件夹",
            ) {
                val model = state.model
                if (model == null) {
                    Text(
                        "PMX 与贴图须保持原有相对位置。选择文件夹后本应用会复制到应用专属目录，避免之后移动文件导致贴图丢失。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { folderPicker.launch(null) }, enabled = !state.busy) {
                            Icon(painterResource(R.drawable.ic_folder_open), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("选择模型文件夹")
                        }
                        OutlinedButton(onClick = { filePicker.launch(arrayOf("*/*")) }, enabled = !state.busy) {
                            Text("单个 PMX")
                        }
                    }
                } else {
                    Text(
                        model.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "模型名：${model.sourceName.ifBlank { "（无）" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatChip("顶点", format(model.vertices), Modifier.weight(1f))
                        StatChip("三角面", format(model.triangles), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatChip("骨骼", format(model.bones), Modifier.weight(1f))
                        StatChip("材质", format(model.materials), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { folderPicker.launch(null) }, enabled = !state.busy) {
                            Text("换文件夹")
                        }
                        if (state.pmxFiles.size > 1) {
                            OutlinedButton(onClick = { showPmxChooser = true }, enabled = !state.busy) {
                                Text("切换模型（${state.pmxFiles.size}）")
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "转换设置",
                iconRes = R.drawable.ic_tune,
                supporting = "角色标识与模型高度会写入 driver.hum",
            ) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = viewModel::updateName,
                    label = { Text("角色标识") },
                    singleLine = true,
                    enabled = !state.busy,
                    trailingIcon = {
                        IconButton(onClick = viewModel::regenerateName, enabled = state.selectedPmx != null) {
                            Icon(painterResource(R.drawable.ic_autorenew), contentDescription = "按文件名重新生成")
                        }
                    },
                    supportingText = { Text("来自文件名拼音，可手动修改；最多 48 字符") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("自动读取高度", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "按完整网格 Y 轴范围 × 0.08 估算，含头发与饰品",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.autoHeight,
                        onCheckedChange = viewModel::setAutoHeight,
                        enabled = !state.busy && state.model != null,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.heightText,
                    onValueChange = viewModel::updateHeight,
                    label = { Text("模型总高度（米）") },
                    singleLine = true,
                    enabled = !state.busy && state.model != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = { Text("允许范围 0.5–3.0 米") },
                    modifier = Modifier.fillMaxWidth(),
                )
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                SwitchRow(
                    title = "拇指姿态适配",
                    supporting = "按目标格斗式平手约定旋转拇指链；静态网格塌陷时自动放弃",
                    checked = state.adaptThumbs,
                    enabled = !state.busy,
                    onCheckedChange = viewModel::setAdaptThumbs,
                )
                Spacer(Modifier.height(4.dp))
                SwitchRow(
                    title = "特殊体型兼容模式",
                    supporting = "用头/脚附近网格估算身高与地面，适合带大型饰品的角色",
                    checked = state.specialBody,
                    enabled = !state.busy && state.model != null,
                    onCheckedChange = viewModel::setSpecialBody,
                )
            }
        }

        if (state.model != null) {
            item {
                SectionCard(
                    title = "骨骼识别",
                    iconRes = R.drawable.ic_account_tree,
                    supporting = if (failedRoles == 0) "15 个关节全部自动识别" else "$failedRoles 个关节需要手动指定",
                ) {
                    if (failedRoles > 0) {
                        Text(
                            state.roles.filter { it.error != null }.joinToString("\n") { role ->
                                "· ${ROLE_LABELS[role.role] ?: role.role}：${role.error?.take(60) ?: ""}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    OutlinedButton(onClick = { viewModel.selectTab(Tab.MAPPING) }) {
                        Icon(painterResource(R.drawable.ic_account_tree), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("打开骨骼映射")
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "生成人物包",
                iconRes = R.drawable.ic_upload_file,
                supporting = "输出到应用专属目录，覆盖前不会复用同名目录",
            ) {
                if (state.busy) {
                    val determinate = state.progress > 0f
                    if (determinate) {
                        LinearProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(state.stage, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Button(
                    onClick = viewModel::convert,
                    enabled = !state.busy && state.model != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_upload_file), null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("生成人物包")
                }
                val result = state.lastResult
                if (result != null) {
                    Spacer(Modifier.height(14.dp))
                    StatusBanner(
                        title = "已生成 ${result.character}",
                        text = "${result.meshCount} 个网格段 · ${result.textureCount} 张贴图 · ${format(result.triangles)} 三角面",
                        severity = BannerSeverity.SUCCESS,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                state.library.firstOrNull { it.character == result.character }
                                    ?.let { viewModel.shareEntry(context, it) }
                            },
                        ) {
                            Icon(painterResource(R.drawable.ic_share), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("导出 ZIP")
                        }
                        FilledTonalButton(
                            onClick = {
                                state.library.firstOrNull { it.character == result.character }
                                    ?.let { viewModel.exportForMt(it.id) }
                            },
                        ) {
                            Icon(painterResource(R.drawable.ic_download), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("导出给 MT")
                        }
                        TextButton(onClick = { viewModel.selectTab(Tab.LIBRARY) }) { Text("角色库") }
                    }
                    if (result.warnings.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("本次提示", style = MaterialTheme.typography.labelLarge)
                        result.warnings.forEach { warning ->
                            Text(
                                "· $warning",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "已知限制", iconRes = R.drawable.ic_warning) {
                listOf(
                    "不保留表情、物理、IK、追加变换与独立手指动作。",
                    "SDEF / QDEF 用线性蒙皮近似，Toon、球面反射、描边不完整还原。",
                    "贴图支持 PNG / JPG / BMP / TGA / DDS；缺失贴图会在写入前直接报错。",
                    "转换成功只表示文件已生成，坐姿、方向盘贴合与穿模仍需在游戏内检查。",
                ).forEach {
                    Text(
                        "· $it",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showPmxChooser) {
        AlertDialog(
            onDismissRequest = { showPmxChooser = false },
            title = { Text("选择 PMX") },
            text = {
                Column {
                    state.pmxFiles.forEach { file ->
                        TextButton(
                            onClick = {
                                showPmxChooser = false
                                viewModel.selectPmx(file)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(file.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    relativeName(file),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPmxChooser = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    supporting: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

private fun relativeName(file: File): String = file.parentFile?.name?.let { "$it/${file.name}" } ?: file.name

private fun format(value: Int): String = String.format(Locale.US, "%,d", value)