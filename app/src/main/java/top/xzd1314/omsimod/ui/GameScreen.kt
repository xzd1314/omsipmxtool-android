// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.xzd1314.omsimod.R
import top.xzd1314.omsimod.data.MtGuide
import top.xzd1314.omsimod.ui.components.BannerSeverity
import top.xzd1314.omsimod.ui.components.SectionCard
import top.xzd1314.omsimod.ui.components.StatusBanner

@Composable
fun GameScreen(state: UiState, viewModel: AppViewModel, modifier: Modifier = Modifier) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::pickGameRoot)
    }
    val context = LocalContext.current
    val allSelected = state.gameMaps.isNotEmpty() && state.selectedMaps.size == state.gameMaps.size
    var guideOpen by remember { mutableStateOf(false) }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) state.selectedCharacterId?.let(viewModel::exportForMt)
    }
    fun exportForMt() {
        val id = state.selectedCharacterId ?: return
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        else viewModel.exportForMt(id)
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            val granted = remember { Environment.isExternalStorageManager() }
            if (!granted) {
                SectionCard(title = "存储权限", iconRes = R.drawable.ic_folder, supporting = "未授予「所有文件访问」") {
                    Text(
                        "授予后可直接按真实路径读写 omsi2 目录，速度和稳定性都优于系统文件选择器。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + context.packageName),
                        )
                        runCatching { context.startActivity(intent) }
                    }) { Text("去授权") }
                }
            }
        }

        item {
            StatusBanner(
                text = "选择包含 maps 与 Humans 的 OMSI 内容根即可——手机版 OMSI 内容根或 PC 版 omsi2 安装目录都支持。"
                        + "选中该目录后，"
                    + "本应用可以安装人物并改写各图的 drivers.txt；改动前会把原始内容保存在应用内，可随时恢复。",
                severity = BannerSeverity.NEUTRAL,
            )
        }

        item {
            SectionCard(
                title = "游戏内容目录",
                iconRes = R.drawable.ic_folder,
                supporting = if (state.gameUri == null) "尚未选择" else state.gameRootName,
            ) {
                if (state.gameUri == null) {
                    Text(
                        "需要授予该文件夹的读写权限。若手机版尚未安装或还没复制 OMSI 2 内容，请先完成那一步。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { picker.launch(null) }) {
                        Icon(painterResource(R.drawable.ic_folder_open), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("选择内容目录")
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { picker.launch(null) }, enabled = !state.gameBusy) {
                            Text("换目录")
                        }
                        OutlinedButton(onClick = viewModel::rescanGame, enabled = !state.gameBusy) {
                            Icon(painterResource(R.drawable.ic_refresh), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("扫描地图")
                        }
                    }
                    if (state.gameMessage != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(state.gameMessage, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (state.gameMaps.isNotEmpty()) {
            item {
                SectionCard(
                    title = "角色",
                    iconRes = R.drawable.ic_accessibility_new,
                    supporting = "来自应用内角色库，安装为 Humans/OMSIMod_<编号>",
                ) {
                    if (state.library.isEmpty()) {
                        Text(
                            "角色库为空，请先在「转换」页生成人物包。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        state.library.forEach { entry ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.selectCharacter(entry.id) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = state.selectedCharacterId == entry.id,
                                    onClick = { viewModel.selectCharacter(entry.id) },
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(entry.character, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "%.2f m · %d 段网格".format(entry.height, entry.meshes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                SectionCard(
                    title = "地图",
                    iconRes = R.drawable.ic_account_tree,
                    supporting = "勾选需要写入 driver 列表的地图",
                    trailing = {
                        Switch(checked = allSelected, onCheckedChange = viewModel::selectAllMaps, enabled = !state.gameBusy)
                    },
                ) {
                    state.gameMaps.forEachIndexed { index, map ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.toggleMap(map.name) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = map.name in state.selectedMaps,
                                onCheckedChange = { viewModel.toggleMap(map.name) },
                                enabled = !state.gameBusy,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(map.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when {
                                        map.applied -> "已由本应用写入"
                                        map.hasDrivers -> "有 drivers.txt，尚未修改"
                                        else -> "无 drivers.txt，应用时会新建"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (map.applied) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (index != state.gameMaps.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }

            item {
                SectionCard(
                    title = "写入游戏",
                    iconRes = R.drawable.ic_save,
                    supporting = "先退出游戏，写入完成后完全重启游戏",
                ) {
                    if (state.gameBusy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(state.gameMessage ?: "处理中…", style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Button(
                        onClick = viewModel::applyToGame,
                        enabled = !state.gameBusy && state.selectedMaps.isNotEmpty() && state.selectedCharacterId != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_upload_file), null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("安装并应用到所选地图")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = viewModel::restoreGame,
                        enabled = !state.gameBusy && state.selectedMaps.any { name ->
                            state.gameMaps.firstOrNull { it.name == name }?.applied == true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(painterResource(R.drawable.ic_restart_alt), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("恢复原司机")
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "只改写地图的 drivers.txt，把本角色放到列表首位，并保留其他条目；不替换车辆自带的固定司机网格。"
                            + "AI 车辆也可能使用该角色。新增地图后需要再次应用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { viewModel.selectTab(Tab.LIBRARY) }) { Text("打开角色库") }
                }
            }
        }

        item {
            SectionCard(
                title = "手动安装 · MT 管理器",
                iconRes = R.drawable.ic_description,
                supporting = "MT 适配最好；系统文件管理器等也能用",
            ) {
                Text(
                    "本应用可以直接写入游戏目录。若想手动改或分享给他人，导出 ZIP 后用 MT 管理器解压到内容根 "
                        + "游戏内容根下的 OMSI 2 目录，再编辑 maps/<地图>/drivers.txt。MT 会保留 Humans/… 的目录层级，"
                        + "也能按原编码保存文本（BOM 不丢），这是它比系统「文件」、ES、Solid 更稳的原因。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { guideOpen = !guideOpen }) {
                    Text(if (guideOpen) "收起步骤" else "展开 ${MtGuide.steps.size} 步说明")
                }
                if (guideOpen) {
                    MtGuide.steps.forEachIndexed { index, step ->
                        Row(Modifier.padding(vertical = 3.dp)) {
                            Text(
                                "${index + 1}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(20.dp),
                            )
                            Text(step, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { exportForMt() },
                    enabled = state.selectedCharacterId != null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(painterResource(R.drawable.ic_download), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("导出 ZIP 到下载目录（MT 可直接打开）")
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "导出位置：下载/omsipmxtool；包内含《MT管理器-安装说明.txt》与 drivers 追加行。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}