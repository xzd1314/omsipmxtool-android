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
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import top.xzd1314.omsimod.BuildConfig
import top.xzd1314.omsimod.R
import top.xzd1314.omsimod.core.Exporter
import top.xzd1314.omsimod.data.Allowlist
import top.xzd1314.omsimod.data.Guard
import top.xzd1314.omsimod.ui.components.KeyValueRow
import top.xzd1314.omsimod.ui.components.SectionCard
import top.xzd1314.omsimod.ui.components.StatusBanner
import top.xzd1314.omsimod.ui.components.BannerSeverity

private data class Link(val title: String, val subtitle: String, val url: String)

private val links = listOf(
    Link("本应用源码", "xzd1314/omsipmxtool-android（AGPL-3.0）", "https://github.com/xzd1314/omsipmxtool-android"),
    Link("上游项目", "splDANHENG/omsipmxtool", "https://github.com/splDANHENG/omsipmxtool"),
    Link("Material 3 设计规范", "m3.material.io", "https://m3.material.io"),
    Link("AndroidX 源码", "cs.android.com/androidx", "https://cs.android.com/androidx/platform/frameworks/support"),
    Link("Material Symbols", "google/material-design-icons", "https://github.com/google/material-design-icons"),
    Link("OpenOMSI", "openOMSI-org/openOMSI", "https://github.com/openOMSI-org/openOMSI"),
)

@Composable
fun AboutScreen(
    state: UiState,
    viewModel: AppViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard(title = "版本", iconRes = R.drawable.ic_info) {
                KeyValueRow("应用版本", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                KeyValueRow("转换内核", Exporter.VERSION)
                KeyValueRow("目标 SDK", "35（Android 15）")
                KeyValueRow("最低版本", "Android 8.0（API 26）")
                Spacer(Modifier.height(8.dp))
                Text(
                    "与桌面版共用同一套转换规则：13 部位骨架、O3D v1 写入、HUM 链接值、部件显隐分组。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SectionCard(title = "授权", iconRes = R.drawable.ic_pan_tool_alt) {
                val device = state.deviceCode.ifBlank { Guard.deviceId(context) }
                KeyValueRow(
                    "授权状态",
                    when {
                        !state.authChecked -> "正在检测…"
                        state.auth == Allowlist.State.AUTHORIZED -> "已授权"
                        state.auth == Allowlist.State.NOT_LISTED -> "未授权（不在名单中）"
                        else -> "未授权（无法拉取名单）"
                    },
                )
                KeyValueRow("本机设备码", device)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(device)) }) { Text("复制设备码") }
                    OutlinedButton(onClick = { viewModel.checkAuth() }, enabled = !state.authBusy) {
                        Text(if (state.authBusy) "检测中…" else "重新检测")
                    }
                }
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = { viewModel.openAuthDialog(true) }) { Text("查看授权详情") }
            }
        }

        item {
            SectionCard(title = "外观", iconRes = R.drawable.ic_tune) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("动态取色（Material You）", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (state.dynamicColor) "跟随系统壁纸与主题色"
                            else "使用应用固定的青绿色调",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = state.dynamicColor, onCheckedChange = viewModel::setDynamicColor)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Android 12 及以上生效；关闭后改用内置配色，界面结构不变。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SectionCard(title = "开源许可", iconRes = R.drawable.ic_description) {
                Text(
                    "应用主体以 AGPL-3.0-only 授权；PMX 读取部分源自 MMD Tools，保留 GPL-3.0-or-later。"
                        + "手机版修改同样以 AGPL-3.0 发布，源码地址见下方「参考与来源」。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "软件许可不授予第三方模型的使用或分发权限。转换前请核对原模型的配布页面、Readme 与内嵌说明。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SectionCard(title = "与桌面的差异", iconRes = R.drawable.ic_swap_horiz) {
                Text(
                    "手机端可以直接写入 Android 版游戏的内容目录：用 SAF 选中内容根后，"
                        + "「游戏」页可扫描地图、安装人物、把角色写进各图 drivers.txt，也能一键恢复原司机。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                StatusBanner(
                    text = "换设备或重装应用后系统可能回收目录授权，届时重新选一次目录即可；备份记录保存在应用内，卸载会一并清除。",
                    severity = BannerSeverity.NEUTRAL,
                )
            }
        }

        item {
            SectionCard(title = "参考与来源", iconRes = R.drawable.ic_chevron_right) {
                links.forEachIndexed { index, link ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            link.url.toUri(),
                                        ),
                                    )
                                }
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(link.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                link.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (index != links.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }

        item {
            SectionCard(title = "已知限制", iconRes = R.drawable.ic_warning) {
                listOf(
                    "大模型（>15 万顶点）需要较多内存，解析期间请勿切到其他占用内存的应用。",
                    "贴图 DDS 仅支持 DXT1 / DXT3 / DXT5，其余压缩格式会直接报错。",
                    "模型内嵌说明必须滚动到底才能继续，与桌面版一致。",
                    "转换结果未在手机上做游戏内验证：是否显示正常仍取决于车辆与 OpenOMSI 版本。",
                ).forEach {
                    Text(
                        "· $it",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            Text(
                "本项目为非官方工具，与 OMSI、OpenOMSI、MMD 及角色权利人无隶属或背书关系。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
    }
}