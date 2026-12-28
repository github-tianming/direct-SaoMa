package com.saoma.quickwheel.a11y

import com.saoma.quickwheel.data.model.MacroStep
import com.saoma.quickwheel.data.model.NodeBounds
import com.saoma.quickwheel.data.model.NodeSelector
import com.saoma.quickwheel.data.model.ScrollDirection

/** 录制时从 AccessibilityNodeInfo 摘取的节点快照（纯数据，便于单测）。 */
data class NodeSnapshot(
    val viewId: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val className: String? = null,
    val bounds: NodeBounds? = null,
    val isPassword: Boolean = false,
    val isEditable: Boolean = false,
)

/**
 * 宏录制状态机（任务 7.4，纯逻辑便于单测）：
 * - TYPE_VIEW_CLICKED → TapNode（节点标识 + bounds，可能被用于回放兜底坐标）；
 * - TYPE_VIEW_SCROLLED → Scroll（默认 DOWN，带节点锚点）；
 * - TYPE_WINDOW_STATE_CHANGED → WaitWindow 作为页面锚点；
 * - 步骤间的 delayBeforeMs 取事件时间差，夹在 [minGapMs, maxGapMs]（200ms–10s）；
 * - 密码框（isPassword）与验证码类控件不记录 text / contentDescription（隐私，任务 7.8）。
 */
class MacroRecorderState(
    private val minGapMs: Long = 200L,
    private val maxGapMs: Long = 10_000L,
    private val windowDedupeMs: Long = 1500L,
    private val scrollMergeMs: Long = 500L,
) {
    private val _steps = mutableListOf<MacroStep>()
    val steps: List<MacroStep> get() = _steps.toList()

    private var lastEventAt = 0L
    private var lastWindowKey: String? = null
    private var lastWindowAt = 0L
    private var lastScrollAt = 0L

    private fun gap(now: Long): Long =
        if (lastEventAt == 0L) 0L else (now - lastEventAt).coerceIn(minGapMs, maxGapMs)

    private fun mark(now: Long) {
        lastEventAt = now
    }

    fun recordWindow(packageName: String?, activity: String?, title: String?, now: Long): Boolean {
        if (packageName.isNullOrBlank()) return false
        val key = "$packageName|${activity.orEmpty()}|${title.orEmpty()}"
        if (key == lastWindowKey && now - lastWindowAt < windowDedupeMs) return false
        // 相邻窗口等待间隔很短（< 400ms，多为过渡窗口 / 弹出层）→ 合并替换上一条
        val prev = _steps.lastOrNull()
        if (prev is MacroStep.WaitWindow && now - lastWindowAt < 400L) {
            _steps[_steps.size - 1] = prev.copy(packageName = packageName, activity = activity, title = title)
        } else {
            _steps += MacroStep.WaitWindow(
                packageName = packageName,
                activity = activity,
                title = title?.takeIf { it.isNotBlank() },
                timeoutMs = 5000L,
                delayBeforeMs = gap(now),
            )
        }
        lastWindowKey = key
        lastWindowAt = now
        mark(now)
        return true
    }

    fun recordClick(snapshot: NodeSnapshot, now: Long): Boolean {
        val selector = selectorFrom(snapshot) ?: return false
        _steps += MacroStep.TapNode(selector = selector, delayBeforeMs = gap(now))
        mark(now)
        return true
    }

    fun recordScroll(snapshot: NodeSnapshot?, direction: ScrollDirection = ScrollDirection.DOWN, now: Long): Boolean {
        // 连续滚动事件（同一次滑动会触发多帧）合并为一条；布局抖动产生的零位移滚动由调用方过滤
        if (lastScrollAt != 0L && now > 0L && now - lastScrollAt < scrollMergeMs) {
            lastScrollAt = now
            return false
        }
        _steps += MacroStep.Scroll(
            direction = direction,
            selector = snapshot?.let { selectorFrom(it) },
            delayBeforeMs = gap(now),
        )
        lastScrollAt = now
        mark(now)
        return true
    }

    /** 编辑器手动追加步骤（如「等待」「启动应用」「返回」）。 */
    fun appendStep(step: MacroStep) {
        _steps += step
    }

    fun clear() {
        _steps.clear()
        lastEventAt = 0L
        lastWindowKey = null
        lastWindowAt = 0L
        lastScrollAt = 0L
    }

    companion object {
        private val sensitiveIdHints = listOf(
            "otp", "verify_code", "verifycode", "sms_code", "smscode", "captcha",
            "auth_code", "authcode", "verification_code", "验证码", "校验码",
        )

        /** 密码框或验证码类控件：不得记录文本 / 描述。 */
        fun isSensitive(snapshot: NodeSnapshot): Boolean {
            if (snapshot.isPassword) return true
            val hints = listOf(snapshot.viewId.orEmpty(), snapshot.text.orEmpty(), snapshot.contentDescription.orEmpty())
                .joinToString("|")
                .lowercase()
            return sensitiveIdHints.any { hints.contains(it) }
        }

        fun selectorFrom(snapshot: NodeSnapshot): NodeSelector? {
            val sensitive = isSensitive(snapshot)
            val selector = NodeSelector(
                viewId = snapshot.viewId?.takeIf { it.isNotBlank() },
                text = if (sensitive) null else snapshot.text?.takeIf { it.isNotBlank() },
                contentDescription = if (sensitive) null else snapshot.contentDescription?.takeIf { it.isNotBlank() },
                className = snapshot.className?.takeIf { it.isNotBlank() },
                bounds = snapshot.bounds,
            )
            return if (selector.isEmpty) null else selector
        }
    }
}
