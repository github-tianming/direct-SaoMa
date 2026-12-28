package com.saoma.quickwheel.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 节点屏幕矩形（px），回放时节点点击失败的后备坐标来源。 */
@Serializable
data class NodeBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
}

/** 录制时记录的节点标识；回放时按非空字段依次匹配（可见优先）。 */
@Serializable
data class NodeSelector(
    val viewId: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    val className: String? = null,
    val bounds: NodeBounds? = null,
) {
    val isEmpty: Boolean
        get() = viewId == null && text == null && contentDescription == null && className == null && bounds == null
}

@Serializable
enum class ScrollDirection { UP, DOWN, LEFT, RIGHT }

/**
 * 宏步骤（任务 2.2）：TapNode / TapXY / Swipe / Wait / WaitWindow / LaunchApp / Scroll / Back。
 * delayBeforeMs 为执行该步前的等待时长（录制时取事件时间差并夹在 200ms–10s）。
 */
@Serializable
sealed interface MacroStep {
    val delayBeforeMs: Long

    /** 节点点击：viewId / text / contentDescription / className + bounds。 */
    @Serializable
    @SerialName("tap_node")
    data class TapNode(
        val selector: NodeSelector,
        override val delayBeforeMs: Long = 0L,
    ) : MacroStep

    /** 坐标点击（兜底模式或编辑器手动插入）。 */
    @Serializable
    @SerialName("tap_xy")
    data class TapXY(
        val x: Int,
        val y: Int,
        override val delayBeforeMs: Long = 0L,
    ) : MacroStep

    /** 坐标滑动。 */
    @Serializable
    @SerialName("swipe")
    data class Swipe(
        val fromX: Int,
        val fromY: Int,
        val toX: Int,
        val toY: Int,
        val durationMs: Long = 200L,
        override val delayBeforeMs: Long = 0L,
    ) : MacroStep

    /** 固定等待。 */
    @Serializable
    @SerialName("wait")
    data class Wait(
        val ms: Long,
        override val delayBeforeMs: Long = 0L,
    ) : MacroStep

    /** 页面锚点等待：等待目标窗口出现，默认超时 5s。 */
    @Serializable
    @SerialName("wait_window")
    data class WaitWindow(
        val packageName: String? = null,
        val activity: String? = null,
        val title: String? = null,
        val timeoutMs: Long = 5000L,
        override val delayBeforeMs: Long = 0L,
    ) : MacroStep

    /** 启动目标应用（回放第一步常用）。 */
    @Serializable
    @SerialName("launch_app")
    data class LaunchApp(
        val packageName: String,
        override val delayBeforeMs: Long = 0L,
    ) : MacroStep

    /** 滚动：方向 + 可选节点锚点。 */
    @Serializable
    @SerialName("scroll")
    data class Scroll(
        val direction: ScrollDirection,
        val selector: NodeSelector? = null,
        override val delayBeforeMs: Long = 0L,
    ) : MacroStep

    /** 系统返回。 */
    @Serializable
    @SerialName("back")
    data class Back(
        override val delayBeforeMs: Long = 0L,
    ) : MacroStep
}
