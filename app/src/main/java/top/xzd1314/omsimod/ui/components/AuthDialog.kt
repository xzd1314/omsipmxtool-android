// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import top.xzd1314.omsimod.data.Allowlist
import top.xzd1314.omsimod.data.Guard
import top.xzd1314.omsimod.ui.UiState

/** 启动时弹出：通过 / 未授权 / 连接失败。 */
@Composable
fun AuthDialog(
    state: UiState,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val device = state.deviceCode.ifBlank { Guard.deviceId(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (state.auth) {
                    Allowlist.State.AUTHORIZED -> "授权通过"
                    Allowlist.State.NOT_LISTED -> "需要作者授权"
                    Allowlist.State.OFFLINE -> "连接服务器失败"
                },
            )
        },
        text = {
            Column {
                Text(
                    when (state.auth) {
                        Allowlist.State.AUTHORIZED -> "本机设备码在授权名单中，全部功能可用。"
                        Allowlist.State.NOT_LISTED ->
                            "本机设备码不在授权名单里。把下面的设备码发给作者，作者加入名单后即可使用。"
                        Allowlist.State.OFFLINE ->
                            "无法拉取授权名单（raw、jsDelivr、gitmirror、ghproxy 均失败）。请检查网络或稍后再试。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )

                if (state.auth != Allowlist.State.AUTHORIZED) {
                    Spacer(Modifier.height(12.dp))
                    Text("本机标识", style = MaterialTheme.typography.labelMedium)
                    Text(device, style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(2.dp))
                    TextButton(
                        onClick = { clipboard.setText(AnnotatedString(device)) },
                        contentPadding = PaddingValues(0.dp),
                    ) { Text("复制设备码") }
                }

                if (state.authDetail.isNotBlank() && state.auth != Allowlist.State.AUTHORIZED) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        state.authDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (state.authBusy) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.width(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在拉取授权名单…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onRetry) { Text(if (state.authBusy) "检测中" else "重新检测") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}