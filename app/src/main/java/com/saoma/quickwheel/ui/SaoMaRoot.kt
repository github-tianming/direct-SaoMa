package com.saoma.quickwheel.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.saoma.quickwheel.SaoMaApp
import com.saoma.quickwheel.a11y.AccessibilityState
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.WheelSide
import com.saoma.quickwheel.data.repo.EntryLaunchPlanner
import com.saoma.quickwheel.data.repo.MacroFallbackDraft
import com.saoma.quickwheel.data.repo.PackageManagerAvailability
import com.saoma.quickwheel.data.settings.AppSettings
import com.saoma.quickwheel.fx.AndroidHaptics
import com.saoma.quickwheel.fx.AndroidSoundPlayer
import com.saoma.quickwheel.fx.FeedbackController
import com.saoma.quickwheel.launch.LaunchFailureReason
import com.saoma.quickwheel.launch.LaunchOutcome
import com.saoma.quickwheel.ui.manage.ManageScreen
import com.saoma.quickwheel.ui.macro.MacroCreateScreen
import com.saoma.quickwheel.ui.wheel.WheelScreen
import kotlinx.coroutines.launch

/** 应用内页面路由（单 Activity，简单状态切换）。 */
sealed interface AppRoute {
    data object Wheel : AppRoute
    data object Manage : AppRoute
    data object About : AppRoute
    data class CreateMacro(val draft: MacroFallbackDraft?) : AppRoute
}

/** 根组合：把仓库 / 启动链路 / 反馈 / 页面路由接在一起（任务 4.x / 5.x / 6.x）。 */
@Composable
fun SaoMaRoot(app: SaoMaApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entries by app.repository.observeEntries().collectAsStateWithLifecycle(initialValue = emptyList())
    val latest by app.repository.observeLatestUsable().collectAsStateWithLifecycle(initialValue = null)
    val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val availability = remember { PackageManagerAvailability(context) }
    var route by remember { mutableStateOf<AppRoute>(AppRoute.Wheel) }

    val soundPlayer = remember { AndroidSoundPlayer(context) }
    DisposableEffect(Unit) { onDispose { soundPlayer.close() } }
    val haptics = remember { AndroidHaptics(context) }
    val feedback = remember(settings.soundEnabled, settings.hapticsEnabled) {
        FeedbackController(
            playSound = { soundPlayer.play(it) },
            vibrate = { haptics.perform(it) },
            soundEnabled = { settings.soundEnabled },
            hapticsEnabled = { settings.hapticsEnabled },
        )
    }

    val snackbar = remember { SnackbarHostState() }
    var failure by remember { mutableStateOf<Pair<Entry, LaunchOutcome.Failed>?>(null) }

    fun startEntry(entry: Entry) {
        scope.launch {
            val outcome = runCatching { app.launchDispatcher.launch(entry) }.getOrElse { e ->
                LaunchOutcome.Failed(entry.id, LaunchFailureReason.ALL_FAILED, "启动出错：${e.message ?: "未知错误"}")
            }
            android.util.Log.d("SaoMaWheel", "launch ${entry.id} -> $outcome")
            when (outcome) {
                is LaunchOutcome.Launched -> {
                    feedback.onLaunch()
                    // 宏回放开始时本应用退到后台，让目标 App 与悬浮条可见（design.md §5 回放）
                    if (outcome.via is LaunchSpec.MacroRef) {
                        (context as? Activity)?.moveTaskToBack(true)
                    }
                }
                is LaunchOutcome.DegradedToAppHome -> {
                    val result = snackbar.showSnackbar(
                        message = "未能直达，已打开「${entry.appName.ifBlank { entry.label }}」首页（不计入最近使用）",
                        actionLabel = "录制宏",
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        route = AppRoute.CreateMacro(EntryLaunchPlanner.macroDraftFor(entry))
                    }
                }
                is LaunchOutcome.Failed -> {
                    if (outcome.reason == LaunchFailureReason.NO_ACCESSIBILITY) {
                        val result = snackbar.showSnackbar(
                            message = outcome.message,
                            actionLabel = "去开启",
                            duration = SnackbarDuration.Long,
                        )
                        if (result == SnackbarResult.ActionPerformed) AccessibilityState.openSettings(context)
                    } else {
                        failure = entry to outcome
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (val current = route) {
            AppRoute.Wheel -> {
                val left = entries.filter { it.wheel == WheelSide.LEFT }
                val right = entries.filter { it.wheel == WheelSide.RIGHT }
                val unavailable = remember(entries) {
                    entries.filter { !availability.isInstalled(it.packageName) }.map { it.id }.toSet()
                }
                val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                WheelScreen(
                    leftEntries = left,
                    rightEntries = right,
                    latest = latest,
                    unavailableIds = unavailable,
                    statusBarInset = statusInset,
                    feedback = feedback,
                    onLaunch = { startEntry(it) },
                    onOpenManage = { route = AppRoute.Manage },
                    onCreateCustom = { route = AppRoute.CreateMacro(null) },
                    onEmptySideHint = { side ->
                        scope.launch {
                            snackbar.showSnackbar(
                                if (side == WheelSide.LEFT) "左轮盘暂无扫一扫入口，去「管理与设置」添加" else "右轮盘暂无码类入口，去「管理与设置」添加"
                            )
                        }
                    },
                )
                SnackbarHost(
                    hostState = snackbar,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 92.dp),
                )
            }

            AppRoute.Manage -> ManageScreen(
                app = app,
                onBack = { route = AppRoute.Wheel },
                onCreateMacro = { entry -> route = AppRoute.CreateMacro(entry?.let { EntryLaunchPlanner.macroDraftFor(it) }) },
                onOpenAbout = { route = AppRoute.About },
            )

            AppRoute.About -> AboutScreen(onBack = { route = AppRoute.Manage })

            is AppRoute.CreateMacro -> MacroCreateScreen(
                app = app,
                draft = current.draft,
                onBack = { route = if (current.draft != null) AppRoute.Manage else AppRoute.Wheel },
                onSaved = { route = AppRoute.Wheel },
            )
        }
    }

    failure?.let { (entry, failed) ->
        AlertDialog(
            onDismissRequest = { failure = null },
            title = { Text("启动失败") },
            text = {
                Text(
                    "${failed.message}\n\n若点击后没有跳到目标页面，可能是系统拦截了后台弹出：请在系统设置中为本应用允许「后台弹出界面」「自启动」，或关闭电池优化后重试。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    failure = null
                    route = AppRoute.CreateMacro(EntryLaunchPlanner.macroDraftFor(entry))
                }) { Text("录制宏") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        failure = null
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }) { Text("去系统设置") }
                    TextButton(onClick = { failure = null }) { Text("知道了") }
                }
            },
        )
    }
}
