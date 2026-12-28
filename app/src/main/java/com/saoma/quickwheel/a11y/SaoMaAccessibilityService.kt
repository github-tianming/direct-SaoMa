package com.saoma.quickwheel.a11y

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.util.Log
import android.widget.Toast
import com.saoma.quickwheel.data.model.Macro
import com.saoma.quickwheel.data.model.MacroStep
import com.saoma.quickwheel.data.model.NodeBounds
import com.saoma.quickwheel.data.model.ScrollDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 宏录制 / 回放用的无障碍服务（任务 7.1 / 7.3 / 7.4 / 7.6）：
 * - 仅在用户显式开始的录制会话中采集 TYPE_VIEW_CLICKED / TYPE_VIEW_SCROLLED / TYPE_WINDOW_STATE_CHANGED；
 * - 忽略自身包与系统桌面（避免录制悬浮条点击与切桌面动作）；
 * - 密码 / 验证码控件不记录文本；
 * - 回放通过 [MacroPlayer] 执行，悬浮条「停止」或音量下键可中断。
 */
class SaoMaAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recorderState = MacroRecorderState()
    private var overlay: MacroOverlay? = null
    private var player: MacroPlayer? = null
    private var recording = false
    private var launcherPackages: Set<String> = emptySet()

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d("SaoMaWheel", "onServiceConnected instance=${System.identityHashCode(this)} recording=${MacroSession.recording.value}")
        instance = this
        val ov = MacroOverlay(this)
        overlay = ov
        player = MacroPlayer(
            service = this,
            onStatus = { text -> ov.updatePlaying(text) },
            onFinished = { result ->
                MacroSession.onPlaybackFinished(result)
                ov.updatePlaying(result.message)
                serviceScope.launch {
                    delay(if (result.success) 1200L else 2400L)
                    if (MacroSession.playing.value != true) ov.hidePlaying()
                }
                if (!result.success && !result.cancelled) {
                    Toast.makeText(applicationContext, result.message, Toast.LENGTH_LONG).show()
                }
            },
        )
        launcherPackages = resolveLauncherPackages()
        // 系统可能重建服务（如安全提示弹窗 / 服务重连）：恢复进行中的录制
        MacroSession.activeRecorder?.let { recorderState = it }
        if (MacroSession.recording.value) {
            recording = true
            overlay?.showRecording(
                onStop = {
                    stopRecording()
                    bringSelfToFront()
                },
                onCancel = {
                    cancelRecording()
                    bringSelfToFront()
                },
            )
            overlay?.updateRecordingCount(recorderState.steps.size)
            Log.d("SaoMaWheel", "restored recording steps=${recorderState.steps.size}")
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        Log.d("SaoMaWheel", "onUnbind instance=${System.identityHashCode(this)}")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        Log.d("SaoMaWheel", "onDestroy instance=${System.identityHashCode(this)}")
        if (instance === this) instance = null
        recording = false
        player?.cancel()
        overlay?.hideAll()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onInterrupt() {
        Log.d("SaoMaWheel", "onInterrupt")
        player?.cancel()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!recording || event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return          // 忽略自身（含悬浮控制条）
        if (pkg in launcherPackages) return      // 忽略系统桌面切换
        val now = event.eventTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val cls = event.className?.toString()
                val title = event.text?.joinToString("")?.takeIf { it.isNotBlank() }
                val added = recorderState.recordWindow(pkg, cls, title, now)
                Log.d("SaoMaWheel", "rec window pkg=$pkg cls=$cls title=$title added=$added total=${recorderState.steps.size}")
                if (added) notifyStepsChanged()
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                val source = runCatching { event.source }.getOrNull() ?: return
                val snap = snapshotOfClick(source)
                val added = recorderState.recordClick(snap, now)
                Log.d("SaoMaWheel", "rec click added=$added total=${recorderState.steps.size} src=${snap.text}/${snap.contentDescription}/${snap.viewId}")
                if (added) notifyStepsChanged()
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val dx = event.scrollDeltaX
                val dy = event.scrollDeltaY
                // 页面加载 / 布局抖动也会发 VIEW_SCROLLED，但位移为 0：忽略
                if (dx == 0 && dy == 0) {
                    Log.d("SaoMaWheel", "rec scroll ignored (delta 0)")
                    return
                }
                val source = runCatching { event.source }.getOrNull()
                val snapshot = source?.let { snapshotOf(it) }
                val direction = when {
                    kotlin.math.abs(dy) >= kotlin.math.abs(dx) -> if (dy > 0) ScrollDirection.DOWN else ScrollDirection.UP
                    dx > 0 -> ScrollDirection.RIGHT
                    else -> ScrollDirection.LEFT
                }
                val added = recorderState.recordScroll(snapshot, direction, now)
                Log.d("SaoMaWheel", "rec scroll dx=$dx dy=$dy dir=$direction added=$added total=${recorderState.steps.size}")
                if (added) notifyStepsChanged()
            }
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        Log.d("SaoMaWheel", "onKeyEvent key=${event.keyCode} action=${event.action} playing=${MacroSession.playing.value}")
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN) {
            if (MacroSession.playing.value) {
                cancelPlayback()
                return true
            }
        }
        return super.onKeyEvent(event)
    }

    private fun notifyStepsChanged() {
        MacroSession.onStepsChanged(recorderState.steps.size)
        overlay?.updateRecordingCount(recorderState.steps.size)
    }

    /**
     * 点击事件的 source 常是整行容器（没有 text / desc / viewId）：
     * 此时沿子节点找第一个带文案的控件作为定位文案（跳过密码 / 可编辑控件），回放时据此匹配并上溯点击。
     */
    private fun snapshotOfClick(node: AccessibilityNodeInfo): NodeSnapshot {
        val base = snapshotOf(node)
        if (!base.text.isNullOrBlank() || !base.contentDescription.isNullOrBlank() || !base.viewId.isNullOrBlank()) return base
        val found = findFirstTextDescendant(node, depth = 3) ?: return base
        return base.copy(text = found.first, contentDescription = found.second)
    }

    private fun findFirstTextDescendant(node: AccessibilityNodeInfo, depth: Int): Pair<String?, String?>? {
        if (depth <= 0) return null
        val count = runCatching { node.childCount }.getOrDefault(0)
        for (i in 0 until count) {
            val c = runCatching { node.getChild(i) }.getOrNull() ?: continue
            val pwd = runCatching { c.isPassword }.getOrDefault(false)
            val editable = runCatching { c.isEditable }.getOrDefault(false)
            if (!pwd && !editable) {
                val t = runCatching { c.text?.toString() }.getOrNull()?.takeIf { it.isNotBlank() }
                val d = runCatching { c.contentDescription?.toString() }.getOrNull()?.takeIf { it.isNotBlank() }
                if (t != null || d != null) return t to d
            }
            findFirstTextDescendant(c, depth - 1)?.let { return it }
        }
        return null
    }

    private fun snapshotOf(node: AccessibilityNodeInfo): NodeSnapshot {
        val r = Rect()
        runCatching { node.getBoundsInScreen(r) }
        return NodeSnapshot(
            viewId = runCatching { node.viewIdResourceName }.getOrNull(),
            text = runCatching { node.text?.toString() }.getOrNull(),
            contentDescription = runCatching { node.contentDescription?.toString() }.getOrNull(),
            className = runCatching { node.className?.toString() }.getOrNull(),
            bounds = if (r.width() > 0 && r.height() > 0) NodeBounds(r.left, r.top, r.right, r.bottom) else null,
            isPassword = runCatching { node.isPassword }.getOrDefault(false),
            isEditable = runCatching { node.isEditable }.getOrDefault(false),
        )
    }

    /** 录制从悬浮条「结束 / 取消」后把本应用拉回前台，便于立即查看步骤预览。 */
    private fun bringSelfToFront() {
        runCatching {
            val intent = packageManager.getLaunchIntentForPackage(packageName)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                ?: return
            startActivity(intent)
        }
    }

    private fun resolveLauncherPackages(): Set<String> {
        return runCatching {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            setOfNotNull(
                resolved?.activityInfo?.packageName,
                // 常见桌面兜底（ColorOS / MIUI / HarmonyOS 等）
                "com.android.launcher",
                "com.android.launcher3",
                "com.oppo.launcher",
                "com.android.systemui",
            )
        }.getOrDefault(emptySet())
    }

    // ------------------------------------------------------------ 录制控制

    fun startRecording(): Boolean {
        recorderState = MacroRecorderState()
        MacroSession.activeRecorder = recorderState
        recording = true
        Log.d("SaoMaWheel", "startRecording overlay=${overlay != null}")
        MacroSession.onRecordingStarted()
        overlay?.showRecording(
            onStop = {
                stopRecording()
                bringSelfToFront()
            },
            onCancel = {
                cancelRecording()
                bringSelfToFront()
            },
        )
        return true
    }

    fun stopRecording(): List<MacroStep> {
        if (!recording) return MacroSession.recordedSteps
        recording = false
        val steps = recorderState.steps
        overlay?.hideRecording()
        MacroSession.onRecordingStopped(steps)
        return steps
    }

    fun cancelRecording() {
        recording = false
        recorderState = MacroRecorderState()
        overlay?.hideRecording()
        MacroSession.onRecordingCancelled()
    }

    // ------------------------------------------------------------ 回放控制

    fun startPlayback(macro: Macro): Boolean {
        val p = player ?: return false
        if (macro.steps.isEmpty()) return false
        // 启动可能来自 IO 线程（仓库读取宏），悬浮条与回放需切回主线程
        mainHandler.post {
            MacroSession.onPlaybackStarted()
            overlay?.showPlaying("正在执行：${macro.name}", onStop = { cancelPlayback() })
            p.play(macro)
        }
        return true
    }

    fun cancelPlayback() {
        player?.cancel()
    }

    companion object {
        /** 服务连接后的实例（未开启 / 未连接时为 null）。 */
        @Volatile
        var instance: SaoMaAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null
    }
}
