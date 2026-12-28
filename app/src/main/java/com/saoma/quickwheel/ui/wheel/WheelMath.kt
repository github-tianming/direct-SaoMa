package com.saoma.quickwheel.ui.wheel

import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.WheelSide
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 主屏轮盘状态机（任务 4.2）：收起双半 / 左展开 / 右展开。 */
sealed interface WheelMode {
    data object DualHalf : WheelMode
    data class Expanded(val side: WheelSide) : WheelMode
}

/**
 * 轮盘几何与手势的纯数学（不依赖 Android / Compose，便于单测，任务 4.6）。
 *
 * 约定：
 * - 每个条目以「角度偏移 δ」定位在圆心周围；δ = (index - focus) 的循环最短带符号差 × 步进角；
 * - 左轮盘：x = cx + R·cos(δ)，y = cy + R·sin(δ)；右轮盘镜像：x = cx − R·cos(δ)，y = cy + R·sin(δ)；
 * - δ 为正 → 位于焦点下方；δ 为负 → 位于焦点上方；只有 |index − focus| < 0.5 的条目「居中」可执行。
 */
object WheelMath {

    /** 相邻条目步进角上限（度）。 */
    const val SPACING_DEG = 36f

    /** 一侧轮盘展开可视范围上限（度）：条目多时压缩步进角。 */
    const val MAX_SPREAD_DEG = 160f

    const val MAX_SCALE = 1.5f
    const val MIN_SCALE = 0.8f
    const val FOCUS_FADE_DEG = 90f

    /** 展开阈值：位移 48dp 或速度 600dp/s（design §1）。 */
    const val EXPAND_THRESHOLD_DP = 48f
    const val FLING_THRESHOLD_DP_PER_SEC = 600f

    /** 收起态每侧最多预览条目数（3–5 个）。 */
    const val COLLAPSED_PREVIEW_COUNT = 5

    fun spacingDeg(count: Int): Float {
        if (count <= 1) return SPACING_DEG
        return minOf(SPACING_DEG, MAX_SPREAD_DEG / (count - 1))
    }

    /** index 相对 focus 的循环最短带符号偏移（单位：条目），范围 [-count/2, count/2]。 */
    fun signedDelta(index: Int, focus: Float, count: Int): Float {
        if (count <= 0) return 0f
        val mod = count.toFloat()
        var d = (index - focus) % mod
        if (d > mod / 2f) d -= mod
        if (d < -mod / 2f) d += mod
        return d
    }

    fun angleOffsetDeg(index: Int, focus: Float, count: Int): Float =
        signedDelta(index, focus, count) * spacingDeg(count)

    /** 当前吸附到中央焦点的条目下标（循环）；空列表返回 -1。 */
    fun focusIndex(focus: Float, count: Int): Int {
        if (count <= 0) return -1
        return ((focus.roundToInt() % count) + count) % count
    }

    /** 该条目此刻是否居中（可执行）。 */
    fun isCentered(index: Int, focus: Float, count: Int): Boolean =
        abs(signedDelta(index, focus, count)) < 0.5f

    fun scaleFor(deltaDeg: Float): Float {
        val t = (abs(deltaDeg) / FOCUS_FADE_DEG).coerceIn(0f, 1f)
        return MAX_SCALE + (MIN_SCALE - MAX_SCALE) * t
    }

    fun alphaFor(deltaDeg: Float): Float =
        1f - 0.65f * (abs(deltaDeg) / FOCUS_FADE_DEG).coerceIn(0f, 1f)

    /** 条目位置（屏幕 px）。side 为 LEFT / RIGHT。 */
    fun position(side: WheelSide, centerX: Float, centerY: Float, radius: Float, angleDeg: Float): Pair<Float, Float> {
        val rad = Math.toRadians(angleDeg.toDouble())
        val dx = (radius * cos(rad)).toFloat()
        val dy = (radius * sin(rad)).toFloat()
        val x = if (side == WheelSide.LEFT) centerX + dx else centerX - dx
        return x to (centerY + dy)
    }

    /** 展开态弧线半径：min(宽, 高) × 0.36（design §1）。 */
    fun expandedRadius(widthPx: Float, heightPx: Float): Float = minOf(widthPx, heightPx) * 0.36f

    /** 展开态圆心：让焦点（δ=0）落在屏幕水平中央、垂直偏上（height × 0.46）。 */
    fun expandedCenter(side: WheelSide, widthPx: Float, heightPx: Float, radius: Float): Pair<Float, Float> {
        val cy = heightPx * 0.46f
        val cx = if (side == WheelSide.LEFT) widthPx / 2f - radius else widthPx / 2f + radius
        return cx to cy
    }

    fun snapTarget(focus: Float): Float = focus.roundToInt().toFloat()

    /** 拖动 dy 像素对应的 focus：向下拖（dy>0）把上方条目拖向中心 → focus 减小。 */
    fun focusAfterDrag(startFocus: Float, totalDyPx: Float, spacingPx: Float): Float {
        if (spacingPx <= 0f) return startFocus
        return startFocus - totalDyPx / spacingPx
    }

    /** 松手速度对应的吸附目标：先按速度投影一小段再四舍五入。 */
    fun snapTargetAfterFling(focus: Float, velocityYPxPerSec: Float, spacingPx: Float): Float {
        if (spacingPx <= 0f) return snapTarget(focus)
        val projected = focus - velocityYPxPerSec * 0.12f / spacingPx
        return snapTarget(projected)
    }

    /** 收起态下的半屏手势是否达到展开阈值：方向朝内侧（左半屏向右 / 右半屏向左），位移或速度达标。 */
    fun shouldExpand(side: WheelSide, totalDxPx: Float, velocityXPxPerSec: Float, thresholdPx: Float, flingPxPerSec: Float): Boolean {
        val inward = if (side == WheelSide.LEFT) totalDxPx else -totalDxPx
        val inwardVelocity = if (side == WheelSide.LEFT) velocityXPxPerSec else -velocityXPxPerSec
        return inward >= thresholdPx || inwardVelocity >= flingPxPerSec
    }

    /** 展开态反向滑回是否达到收起阈值（方向朝外侧）。 */
    fun shouldCollapse(side: WheelSide, totalDxPx: Float, velocityXPxPerSec: Float, thresholdPx: Float, flingPxPerSec: Float): Boolean {
        val outward = if (side == WheelSide.LEFT) -totalDxPx else totalDxPx
        val outwardVelocity = if (side == WheelSide.LEFT) -velocityXPxPerSec else velocityXPxPerSec
        return outward >= thresholdPx || outwardVelocity >= flingPxPerSec
    }

    /**
     * 展开时的默认居中下标：优先「最近使用且可用」条目（若在本侧列表中），否则 0（排序第一的启用条目）。
     * [entries] 应为该侧轮盘的启用条目（按 sortOrder 排序）。
     */
    fun initialFocusIndex(entries: List<Entry>, latestEntryId: String?): Int {
        if (entries.isEmpty()) return 0
        if (latestEntryId != null) {
            val i = entries.indexOfFirst { it.id == latestEntryId }
            if (i >= 0) return i
        }
        return 0
    }

    /** 收起态半轮盘预览：取前 [COLLAPSED_PREVIEW_COUNT] 个启用条目。 */
    fun collapsedPreview(entries: List<Entry>): List<Entry> =
        entries.filter { it.enabled }.take(COLLAPSED_PREVIEW_COUNT)
}
