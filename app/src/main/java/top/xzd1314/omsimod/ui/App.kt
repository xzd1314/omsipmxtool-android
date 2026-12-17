// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import top.xzd1314.omsimod.R
import top.xzd1314.omsimod.data.Allowlist
import top.xzd1314.omsimod.ui.components.AuthDialog
import top.xzd1314.omsimod.ui.components.ModelNoticeDialog
import top.xzd1314.omsimod.ui.components.StartupNoticeDialog
import top.xzd1314.omsimod.ui.theme.Motion

private data class Destination(val tab: Tab, val label: String, val icon: Int)

private val destinations = listOf(
    Destination(Tab.CONVERT, "转换", R.drawable.ic_swap_horiz),
    Destination(Tab.MAPPING, "映射", R.drawable.ic_account_tree),
    Destination(Tab.LIBRARY, "角色库", R.drawable.ic_folder),
    Destination(Tab.GAME, "游戏", R.drawable.ic_folder_open),
    Destination(Tab.ABOUT, "关于", R.drawable.ic_info),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OmsimodApp(viewModel: AppViewModel) {
    val state = viewModel.state
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    LaunchedEffect(state.snackbar) {
        state.snackbar?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeSnackbar()
        }
    }

    BackHandler(enabled = state.tab != Tab.CONVERT) { viewModel.selectTab(Tab.CONVERT) }

    state.crashTrace?.let { trace ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissCrash() },
            title = { Text("上次崩溃的堆栈") },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) { Text(trace, style = MaterialTheme.typography.bodySmall) }
            },
            confirmButton = { TextButton(onClick = { viewModel.dismissCrash() }) { Text("关闭") } },
        )
    }

    if (state.tampered) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("签名校验失败") },
            text = { Text("当前安装包的签名与官方版本不一致，可能已被重新打包。请卸载后安装官方版本。") },
            confirmButton = {},
            dismissButton = {},
        )
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumTopAppBar(
                title = {
                    Column {
                        Text(
                            when (state.tab) {
                                Tab.CONVERT -> "PMX 转换"
                                Tab.MAPPING -> "骨骼映射"
                                Tab.LIBRARY -> "角色库"
                                Tab.GAME -> "游戏目录"
                                Tab.ABOUT -> "关于"
                            },
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            when (state.tab) {
                                Tab.CONVERT -> "PMX → OMSI 人物包"
                                Tab.MAPPING -> "13 部位骨架 · 手动校正"
                                Tab.LIBRARY -> "已生成的转换结果"
                                Tab.GAME -> "写入游戏 · MT 管理器"
                                Tab.ABOUT -> "许可、来源与已知限制"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.selectTab(Tab.ABOUT) }) {
                        Icon(painterResource(R.drawable.ic_info), contentDescription = "关于")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        bottomBar = {
            NavigationBar {
                destinations.forEach { destination ->
                    NavigationBarItem(
                        selected = state.tab == destination.tab,
                        onClick = { viewModel.selectTab(destination.tab) },
                        icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                        label = { Text(destination.label) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = state.tab,
            transitionSpec = {
                (fadeIn(tween(Motion.MEDIUM_1)) + slideInHorizontally(tween(Motion.MEDIUM_2)) { it / 14 })
                    .togetherWith(
                        fadeOut(tween(Motion.SHORT_4)) +
                            slideOutHorizontally(tween(Motion.SHORT_4)) { -it / 14 },
                    )
            },
            label = "tab",
        ) { tab ->
            when (tab) {
                Tab.CONVERT -> ConvertScreen(
                    state = state,
                    viewModel = viewModel,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .imePadding(),
                )
                Tab.MAPPING -> MappingScreen(
                    state = state,
                    viewModel = viewModel,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .imePadding(),
                )
                Tab.LIBRARY -> LibraryScreen(
                    state = state,
                    viewModel = viewModel,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding),
                )
                Tab.GAME -> GameScreen(
                    state = state,
                    viewModel = viewModel,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding),
                )
                Tab.ABOUT -> AboutScreen(
                    state = state,
                    viewModel = viewModel,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding),
                )
            }
        }
        if (state.tab != Tab.ABOUT && (!state.authChecked || state.auth != Allowlist.State.AUTHORIZED)) {
            AuthLockOverlay(
                state = state,
                viewModel = viewModel,
                checking = !state.authChecked,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            )
        }
        }
    }

    if (state.startupNotice) {
        StartupNoticeDialog(
            onAccept = viewModel::acknowledgeStartupNotice,
            onExit = { (context as? Activity)?.finish() },
        )
    }

    if (state.authDialog) {
        AuthDialog(
            state = state,
            onRetry = viewModel::checkAuth,
            onDismiss = { viewModel.openAuthDialog(false) },
        )
    }

    state.noticeText?.let { comment ->
        ModelNoticeDialog(text = comment, onAccept = viewModel::acknowledgeNotice)
    }
}

/** 未授权时覆盖在页面内容之上：可以进入应用和切页，但所有功能不可用。 */
@Composable
private fun AuthLockOverlay(
    state: UiState,
    viewModel: AppViewModel,
    checking: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
            .clickable(enabled = !checking) { viewModel.openAuthDialog(true) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (checking) {
                CircularProgressIndicator()
                Spacer(Modifier.height(16.dp))
                Text("正在检查授权…", style = MaterialTheme.typography.bodyLarge)
            } else {
                Icon(
                    painterResource(R.drawable.ic_pan_tool_alt),
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(12.dp))
                Text("本机未授权", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    when (state.auth) {
                        Allowlist.State.NOT_LISTED -> "本机设备码不在授权名单中，所有功能暂不可用。请把下面的设备码发给作者添加授权。"
                        else -> "无法拉取授权名单，所有功能暂不可用。请检查网络后重新检测。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    state.deviceCode,
                    style = MaterialTheme.typography.bodyLarge,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { viewModel.checkAuth() }, enabled = !state.authBusy) {
                    Text(if (state.authBusy) "检测中…" else "重新检测")
                }
                TextButton(onClick = { viewModel.openAuthDialog(true) }) { Text("查看授权详情") }
            }
        }
    }
}
