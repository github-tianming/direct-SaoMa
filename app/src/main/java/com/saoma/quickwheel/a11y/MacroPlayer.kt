package com.saoma.quickwheel.a11y

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.saoma.quickwheel.data.model.Macro
import com.saoma.quickwheel.data.model.MacroStep
import com.saoma.quickwheel.data.model.NodeBounds
import com.saoma.quickwheel.data.model.NodeSelector
import com.saoma.quickwheel.data.model.ScrollDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 回放结果（成功 / 取消 / 失败步骤）。 */
data class PlaybackResult(
    val success: Boolean,
    val cancelled: Boolean = false,
    val failedStepIndex: Int = -1,
    val message: String = "",
)

/** 窗口匹配纯规则（便于单测）：包名一致即视为目标应用在前台；有标题时再校验标题。 */
object MacroMatchers {
    fun matchesWindow(stepPackage: String?, stepTitle: String?, windowPackage: String?, windowTitle: String?): Boolean {
        if (stepPackage.isNullOrBlank()) return true
        if (windowPackage != stepPackage) return false
        if (!stepTitle.isNullOrBlank() && windowTitle != null && !windowTitle.contains(stepTitle)) return false
        return true
    }
}

/**
 * 宏回放引擎（任务 7.6）：
 * - TapNode：等待节点出现（超时默认 5s）→ 节点自身或上溯最近 clickable 父节点 ACTION_CLICK；仍不行用节点 bounds 中心 dispatchGesture；
 * - TapXY / Swipe：dispatchGesture；
 * - Wait / WaitWindow：轮询等待；
 * - LaunchApp / Scroll / Back：对应系统动作；
 * - 任一步失败立即终止并回调失败步骤，不重试循环；支持取消（悬浮「停止」或音量下键）。
 */
class MacroPlayer(
    private val service: AccessibilityService,
    private val onStatus: (String) -> Unit = {},
    private val onFinished: (PlaybackResult) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    val isPlaying: Boolean get() = job?.isActive == true

    fun play(macro: Macro, stepIntervalMs: Long = 300L, defaultTimeoutMs: Long = 5000L) {
        job?.cancel()
        job = scope.launch {
            onStatus("正在执行：${macro.name}")
            if (macro.steps.isEmpty()) {
                onFinished(PlaybackResult(false, message = "宏没有步骤"))
                return@launch
            }
            try {
                for ((index, step) in macro.steps.withIndex()) {
                    val waitMs = if (index == 0) 0L else maxOf(step.delayBeforeMs, stepIntervalMs)
                    if (waitMs > 0) delay(waitMs)
                    val ok = try {
                        execute(step, defaultTimeoutMs, index)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        false
                    }
                    if (!ok) {
                        onFinished(
                            PlaybackResult(
                                success = false,
                                failedStepIndex = index,
                                message = "第 ${index + 1} 步失败：${describe(step)}",
                            )
                        )
                        return@launch
                    }
                }
                onFinished(PlaybackResult(true, message = "宏执行完成"))
            } catch (e: CancellationException) {
                onFinished(PlaybackResult(false, cancelled = true, message = "已停止回放"))
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    private suspend fun execute(step: MacroStep, timeoutMs: Long, index: Int): Boolean = when (step) {
        is MacroStep.TapNode -> tapNode(step.selector, timeoutMs, index)
        is MacroStep.TapXY -> dispatchClick(step.x.toFloat(), step.y.toFloat())
        is MacroStep.Swipe -> dispatchSwipe(
            step.fromX.toFloat(), step.fromY.toFloat(),
            step.toX.toFloat(), step.toY.toFloat(), step.durationMs,
        )
        is MacroStep.Wait -> {
            delay(step.ms)
            true
        }
        is MacroStep.WaitWindow -> waitWindow(step, timeoutMs)
        is MacroStep.LaunchApp -> launchApp(step.packageName)
        is MacroStep.Scroll -> scroll(step, timeoutMs, index)
        is MacroStep.Back -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    }

    // ------------------------------------------------------------ TapNode

    private suspend fun tapNode(sel: NodeSelector, timeoutMs: Long, index: Int): Boolean {
        val node = waitForNode(sel, timeoutMs) ?: return false
        if (clickNodeOrAncestor(node)) return true
        // 节点不可点击：取其 bounds 中心用 dispatchGesture 点击
        val b = boundsOf(node) ?: sel.bounds ?: return false
        return dispatchClick(b.centerX.toFloat(), b.centerY.toFloat())
    }

    private fun clickNodeOrAncestor(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable) {
                val ok = runCatching { cur!!.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
                if (ok) return true
            }
            cur = runCatching { cur!!.parent }.getOrNull()
            depth++
        }
        return false
    }

    private suspend fun waitForNode(sel: NodeSelector, timeoutMs: Long): AccessibilityNodeInfo? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (true) {
            val found = findNode(sel)
            if (found != null) return found
            if (SystemClock.uptimeMillis() >= deadline) return null
            delay(150)
        }
    }

    private fun findNode(sel: NodeSelector): AccessibilityNodeInfo? {
        val roots = currentRoots()
        // className 过于宽泛（LinearLayout 成百上千），只把 viewId / text / contentDescription 当作身份
        val hasIdentity = sel.viewId != null || sel.text != null || sel.contentDescription != null
        if (hasIdentity) {
            for (root in roots) {
                findByIdentity(root, sel)?.let { return it }
            }
            return null
        }
        // 仅 className / bounds：找包含录制中心的、面积最小的可见节点
        val b = sel.bounds ?: return null
        return findByPoint(roots, (b.left + b.right) / 2, (b.top + b.bottom) / 2)
    }

    private fun findByIdentity(root: AccessibilityNodeInfo, sel: NodeSelector): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 2500) {
            val node = queue.removeFirst()
            visited++
            if (matchesNode(node, sel)) return node
            val count = runCatching { node.childCount }.getOrDefault(0)
            for (i in 0 until count) {
                runCatching { node.getChild(i) }.getOrNull()?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun matchesNode(node: AccessibilityNodeInfo, sel: NodeSelector): Boolean {
        if (sel.viewId != null && node.viewIdResourceName != sel.viewId) return false
        if (sel.text != null && node.text?.toString() != sel.text) return false
        if (sel.contentDescription != null && node.contentDescription?.toString() != sel.contentDescription) return false
        // className 仅作辅助信息：不同版本页面同一文案的控件类名可能变化，不因此判失败
        return true
    }

    private fun findByPoint(roots: List<AccessibilityNodeInfo>, x: Int, y: Int): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestArea = Int.MAX_VALUE
        for (root in roots) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited < 2500) {
                val node = queue.removeFirst()
                visited++
                val r = Rect()
                runCatching { node.getBoundsInScreen(r) }
                if (x in r.left..r.right && y in r.top..r.bottom && r.width() > 0 && r.height() > 0) {
                    val area = r.width() * r.height()
                    if (area < bestArea) {
                        bestArea = area
                        best = node
                    }
                }
                val count = runCatching { node.childCount }.getOrDefault(0)
                for (i in 0 until count) {
                    runCatching { node.getChild(i) }.getOrNull()?.let { queue.add(it) }
                }
            }
        }
        return best
    }

    private fun boundsOf(node: AccessibilityNodeInfo): NodeBounds? = runCatching {
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r.width() <= 0 || r.height() <= 0) null else NodeBounds(r.left, r.top, r.right, r.bottom)
    }.getOrNull()

    // ------------------------------------------------------------ other steps

    private suspend fun waitWindow(step: MacroStep.WaitWindow, defaultTimeoutMs: Long): Boolean {
        val timeout = if (step.timeoutMs > 0L) step.timeoutMs else defaultTimeoutMs
        val deadline = SystemClock.uptimeMillis() + timeout
        while (true) {
            val visible = currentRoots().any { root ->
                val pkg = runCatching { root.packageName?.toString() }.getOrNull()
                MacroMatchers.matchesWindow(step.packageName, step.title, pkg, null)
            }
            if (visible) return true
            if (SystemClock.uptimeMillis() >= deadline) return false
            delay(150)
        }
    }

    private suspend fun launchApp(packageName: String): Boolean {
        val intent = runCatching { service.packageManager.getLaunchIntentForPackage(packageName) }.getOrNull() ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ok = runCatching { service.startActivity(intent) }.isSuccess
        if (ok) delay(400)
        return ok
    }

    private suspend fun scroll(step: MacroStep.Scroll, timeoutMs: Long, index: Int): Boolean {
        val node = step.selector?.let { waitForNode(it, timeoutMs) }
        if (node != null) {
            val ok = runCatching { node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) }.getOrDefault(false)
            if (ok) return true
        }
        // 坐标兜底：按方向在屏幕中部滑动
        val dm = service.resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f
        val dy = dm.heightPixels * 0.22f
        val dx = dm.widthPixels * 0.25f
        return when (step.direction) {
            ScrollDirection.UP -> dispatchSwipe(cx, cy + dy, cx, cy - dy, 300L)
            ScrollDirection.DOWN -> dispatchSwipe(cx, cy - dy, cx, cy + dy, 300L)
            ScrollDirection.LEFT -> dispatchSwipe(cx + dx, cy, cx - dx, cy, 300L)
            ScrollDirection.RIGHT -> dispatchSwipe(cx - dx, cy, cx + dx, cy, 300L)
        }
    }

    private suspend fun dispatchClick(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()
        val ok = runCatching { service.dispatchGesture(gesture, null, null) }.getOrDefault(false)
        if (ok) delay(120)
        return ok
    }

    private suspend fun dispatchSwipe(fromX: Float, fromY: Float, toX: Float, toY: Float, durationMs: Long): Boolean {
        val path = Path().apply {
            moveTo(fromX, fromY)
            lineTo(toX, toY)
        }
        val duration = durationMs.coerceIn(50L, 3000L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
            .build()
        val ok = runCatching { service.dispatchGesture(gesture, null, null) }.getOrDefault(false)
        if (ok) delay(duration + 80L)
        return ok
    }

    private fun currentRoots(): List<AccessibilityNodeInfo> {
        val list = ArrayList<AccessibilityNodeInfo>(4)
        runCatching { service.rootInActiveWindow }.getOrNull()?.let { list.add(it) }
        runCatching { service.windows }.getOrNull()?.forEach { w ->
            runCatching { w.root }.getOrNull()?.let { r ->
                if (list.none { it == r }) list.add(r)
            }
        }
        return list
    }

    private fun describe(step: MacroStep): String = when (step) {
        is MacroStep.TapNode -> "点击「${step.selector.text ?: step.selector.contentDescription ?: step.selector.viewId ?: "节点"}」"
        is MacroStep.TapXY -> "点击坐标 (${step.x}, ${step.y})"
        is MacroStep.Swipe -> "滑动"
        is MacroStep.Wait -> "等待 ${step.ms}ms"
        is MacroStep.WaitWindow -> "等待页面「${step.title ?: step.activity ?: step.packageName}」"
        is MacroStep.LaunchApp -> "启动应用 ${step.packageName}"
        is MacroStep.Scroll -> "滚动 ${step.direction}"
        is MacroStep.Back -> "返回"
    }
}
