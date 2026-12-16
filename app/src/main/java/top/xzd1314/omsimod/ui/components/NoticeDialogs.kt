// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private const val STARTUP_TEXT = """OMSI2司机模型修改工具（Android 版）
本应用把 PMX 人物模型转换为 OpenOMSI 可读取的人物包（HUM + O3D + 贴图 + 转换报告）。

使用范围
· 面向个人、以学习与游戏为目的的本地转换。
· 此用途说明不替代模型作者的许可，也不意味着个人、非商业或学习用途可以自动豁免相关限制。
· 格式转换不改变模型、贴图和其他素材的权利归属。

软件行为
· 仅读取你通过系统文件选择器授权的模型文件夹，转换结果写入应用专属目录。
· 不包含遥测上传、开机自启、关闭安全软件或进程注入。
· 不上传模型、贴图或日志；分享 ZIP 只在你主动点击时发生。

许可
· 应用主体：AGPL-3.0-only；PMX 读取部分：GPL-3.0-or-later。
· 本项目为非官方工具，与 OMSI、OpenOMSI、MMD 及角色权利人无隶属、合作或背书关系。
· 软件许可不授予第三方模型的使用或分发权限。

请阅读完整说明后再继续。转换成功只代表文件已生成，不代表游戏内显示正常。
"""

private const val MODEL_RIGHTS_HINT = "\n\n—— 以上为 PMX 内嵌说明原文，内容由模型作者提供，本应用未作修改。 ——"

@Composable
private fun GatedDialog(
    title: String,
    text: String,
    confirmLabel: String,
    dismissLabel: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scrollState = rememberScrollState()
    var reachedEnd by remember { mutableStateOf(false) }
    val atEnd by remember {
        derivedStateOf { scrollState.value >= scrollState.maxValue - 8 || scrollState.maxValue == 0 }
    }
    LaunchedEffect(atEnd) { if (atEnd) reachedEnd = true }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(scrollState),
            ) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = reachedEnd) {
                Text(if (reachedEnd) confirmLabel else "请滚动到底部")
            }
        },
        dismissButton = if (dismissLabel != null) {
            { TextButton(onClick = onDismiss) { Text(dismissLabel) } }
        } else null,
    )
}

@Composable
fun StartupNoticeDialog(onAccept: () -> Unit, onExit: () -> Unit) {
    GatedDialog(
        title = "版权与使用说明",
        text = STARTUP_TEXT,
        confirmLabel = "继续",
        dismissLabel = "退出",
        onConfirm = onAccept,
        onDismiss = onExit,
    )
}

@Composable
fun ModelNoticeDialog(text: String, onAccept: () -> Unit) {
    GatedDialog(
        title = "模型内嵌说明",
        text = text + MODEL_RIGHTS_HINT,
        confirmLabel = "我已阅读，继续",
        dismissLabel = "返回",
        onConfirm = onAccept,
        onDismiss = onAccept,
    )
}