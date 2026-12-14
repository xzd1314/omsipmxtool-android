// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.ui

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.xzd1314.omsimod.R
import top.xzd1314.omsimod.data.LibraryEntry
import top.xzd1314.omsimod.ui.components.KeyValueRow
import top.xzd1314.omsimod.ui.components.SectionCard
import top.xzd1314.omsimod.ui.components.StatusBanner
import top.xzd1314.omsimod.ui.components.BannerSeverity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(state: UiState, viewModel: AppViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var detail by remember { mutableStateOf<LibraryEntry?>(null) }
    var deleting by remember { mutableStateOf<LibraryEntry?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.library.isEmpty()) {
            item {
                SectionCard(title = "角色库为空", iconRes = R.drawable.ic_folder) {
                    Text(
                        "完成一次转换后，人物包会自动加入角色库。导出到「下载/omsipmxtool」后可用 MT 管理器解压到游戏内容根；也可以在「游戏」页直接写入。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            item {
                Text(
                    "共 ${state.library.size} 个角色 · 记录保存在应用内，删除记录不会删除人物包",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(state.library, key = { it.id }) { entry ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { detail = entry },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                entry.character,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                String.format(
                                    Locale.US,
                                    "%.2f m · %,d 三角面 · %d 段",
                                    entry.height,
                                    entry.triangles,
                                    entry.meshes,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "来源：${entry.sourceName.ifBlank { "未知" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { viewModel.exportForMt(entry.id) }) {
                            Icon(painterResource(R.drawable.ic_download), contentDescription = "导出给 MT 管理器")
                        }
                        IconButton(onClick = { viewModel.shareEntry(context, entry) }) {
                            Icon(painterResource(R.drawable.ic_share), contentDescription = "分享 ZIP")
                        }
                        IconButton(onClick = { deleting = entry }) {
                            Icon(painterResource(R.drawable.ic_delete), contentDescription = "移出角色库")
                        }
                    }
                }
            }
        }
    }

    detail?.let { entry ->
        ModalBottomSheet(onDismissRequest = { detail = null }, sheetState = sheetState) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(entry.character, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                KeyValueRow("模型来源", entry.sourceName.ifBlank { "未知" })
                KeyValueRow("模型总高度", String.format(Locale.US, "%.3f m", entry.height))
                KeyValueRow("顶点", String.format(Locale.US, "%,d", entry.vertices))
                KeyValueRow("三角面", String.format(Locale.US, "%,d", entry.triangles))
                KeyValueRow("输出网格段", entry.meshes.toString())
                KeyValueRow("输出贴图", entry.textures.toString())
                KeyValueRow("生成时间", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(entry.createdAt)))
                Spacer(Modifier.height(12.dp))
                Text("转换报告与 INSTALL.txt 已随包生成，导出 ZIP 后可查看完整字段。", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.exportForMt(entry.id) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(painterResource(R.drawable.ic_download), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("导出到下载目录（MT 管理器）")
                }
                if (entry.warnings.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    StatusBanner(
                        text = entry.warnings.joinToString("\n") { "· $it" },
                        severity = BannerSeverity.WARNING,
                        title = "本次提示",
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        viewModel.shareEntry(context, entry)
                        detail = null
                    }) { Text("导出 ZIP") }
                    TextButton(onClick = { detail = null }) { Text("关闭") }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除角色") },
            text = { Text("将删除本地人物包，并清理游戏 Humans/OMSIMod_${entry.id}；安装过的地图会先恢复原驱动列表。确定删除「${entry.character}」？") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteEntry(entry)
                    deleting = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
        )
    }
}