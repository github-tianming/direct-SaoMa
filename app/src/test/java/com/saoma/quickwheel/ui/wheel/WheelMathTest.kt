package com.saoma.quickwheel.ui.wheel

import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.WheelSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WheelMathTest {

    private fun entry(id: String) = Entry(id = id, wheel = WheelSide.LEFT, kind = com.saoma.quickwheel.data.model.EntryKind.BUILTIN, label = id)

    @Test
    fun spacingShrinksWhenManyItems() {
        assertEquals(36f, WheelMath.spacingDeg(1), 0f)
        assertEquals(36f, WheelMath.spacingDeg(5), 0f)
        // 7 条 → 160 / 6 ≈ 26.67°
        assertEquals(160f / 6f, WheelMath.spacingDeg(7), 0.001f)
        assertEquals(160f / 10f, WheelMath.spacingDeg(11), 0.001f)
    }

    @Test
    fun signedDeltaWrapsAroundBothEnds() {
        // count=5, focus=0：index=4 应视为 -1（循环）
        assertEquals(-1f, WheelMath.signedDelta(4, 0f, 5), 0.001f)
        // count=5, focus=4.2：index=0 距离 0.8
        assertEquals(0.8f, WheelMath.signedDelta(0, 4.2f, 5), 0.001f)
        assertEquals(0f, WheelMath.signedDelta(2, 2f, 5), 0.001f)
    }

    @Test
    fun focusIndexWrapsNegativeAndOverflow() {
        assertEquals(2, WheelMath.focusIndex(2f, 5))
        assertEquals(0, WheelMath.focusIndex(5f, 5))
        assertEquals(4, WheelMath.focusIndex(-1f, 5))
        assertEquals(1, WheelMath.focusIndex(-4f, 5))
        assertEquals(-1, WheelMath.focusIndex(0f, 0))
    }

    @Test
    fun onlyCenteredItemIsExecutable() {
        assertTrue(WheelMath.isCentered(2, 2.1f, 5))
        assertFalse(WheelMath.isCentered(3, 2.1f, 5))
        // 循环端点：focus=0，index=4 是 -1 → 非居中
        assertFalse(WheelMath.isCentered(4, 0f, 5))
        // 居中下标与 isCentered 一致（吸附态）
        assertEquals(4, WheelMath.focusIndex(4f, 5))
        assertTrue(WheelMath.isCentered(4, 4f, 5))
    }

    @Test
    fun scaleDecaysAwayFromCenter() {
        assertEquals(1.5f, WheelMath.scaleFor(0f), 0.001f)
        val near = WheelMath.scaleFor(28f)
        val far = WheelMath.scaleFor(60f)
        assertTrue(near < 1.5f && near > far)
        assertEquals(0.8f, WheelMath.scaleFor(90f), 0.001f)
        assertEquals(0.8f, WheelMath.scaleFor(300f), 0.001f)
    }

    @Test
    fun alphaNeverDropsBelowFloor() {
        assertEquals(1f, WheelMath.alphaFor(0f), 0.001f)
        assertEquals(0.35f, WheelMath.alphaFor(90f), 0.001f)
        assertTrue(WheelMath.alphaFor(200f) >= 0.35f)
    }

    @Test
    fun dragDownDecreasesFocus() {
        // 向下拖 1 个步进距离 → focus 减 1
        assertEquals(1f, WheelMath.focusAfterDrag(2f, 100f, 100f), 0.001f)
        assertEquals(2.5f, WheelMath.focusAfterDrag(2f, -50f, 100f), 0.001f)
        assertEquals(2f, WheelMath.focusAfterDrag(2f, 50f, 0f), 0.001f)
    }

    @Test
    fun flingProjectsThenSnaps() {
        // 向下甩（velocityY>0）→ focus 继续减小并吸附到整数
        assertEquals(-1f, WheelMath.snapTargetAfterFling(0f, 1000f, 100f), 0.001f)
        // 向上甩 → focus 增大
        assertEquals(1f, WheelMath.snapTargetAfterFling(0f, -1000f, 100f), 0.001f)
        // 轻轻放手 → 就近吸附
        assertEquals(2f, WheelMath.snapTargetAfterFling(1.8f, 0f, 100f), 0.001f)
    }

    @Test
    fun expandThresholdByDistanceOrVelocity() {
        // 左半屏向右滑 48dp → 展开
        assertTrue(WheelMath.shouldExpand(WheelSide.LEFT, 130f, 0f, 130f, 1600f))
        // 未达位移但速度 ≥ 600dp/s（1600px/s）→ 展开
        assertTrue(WheelMath.shouldExpand(WheelSide.LEFT, 40f, 1700f, 130f, 1600f))
        // 反方向滑不展开
        assertFalse(WheelMath.shouldExpand(WheelSide.LEFT, -200f, -2000f, 130f, 1600f))
        assertFalse(WheelMath.shouldExpand(WheelSide.LEFT, 100f, 1500f, 130f, 1600f))
        // 右半屏向左滑（dx 为负）才展开
        assertTrue(WheelMath.shouldExpand(WheelSide.RIGHT, -130f, 0f, 130f, 1600f))
        assertFalse(WheelMath.shouldExpand(WheelSide.RIGHT, 130f, 0f, 130f, 1600f))
    }

    @Test
    fun collapseThresholdOppositeDirection() {
        assertTrue(WheelMath.shouldCollapse(WheelSide.LEFT, -130f, 0f, 130f, 1600f))
        assertFalse(WheelMath.shouldCollapse(WheelSide.LEFT, 130f, 0f, 130f, 1600f))
        assertTrue(WheelMath.shouldCollapse(WheelSide.RIGHT, 130f, 0f, 130f, 1600f))
        assertFalse(WheelMath.shouldCollapse(WheelSide.RIGHT, -130f, 0f, 130f, 1600f))
    }

    @Test
    fun positionMirrorsForRightWheel() {
        // 焦点（角度 0）位于圆心内侧
        val (lx, ly) = WheelMath.position(WheelSide.LEFT, 100f, 500f, 200f, 0f)
        assertEquals(300f, lx, 0.01f)
        assertEquals(500f, ly, 0.01f)
        val (rx, ry) = WheelMath.position(WheelSide.RIGHT, 100f, 500f, 200f, 0f)
        assertEquals(-100f, rx, 0.01f)
        assertEquals(500f, ry, 0.01f)
        // 正角度在下方
        val (_, downY) = WheelMath.position(WheelSide.LEFT, 0f, 500f, 200f, 90f)
        assertTrue(downY > 500f)
    }

    @Test
    fun expandedCenterPutsFocusAtScreenCenter() {
        val w = 1080f
        val h = 2400f
        val r = WheelMath.expandedRadius(w, h)
        assertEquals(1080f * 0.36f, r, 0.01f)
        for (side in listOf(WheelSide.LEFT, WheelSide.RIGHT)) {
            val (cx, cy) = WheelMath.expandedCenter(side, w, h, r)
            val (fx, fy) = WheelMath.position(side, cx, cy, r, 0f)
            assertEquals(w / 2f, fx, 0.01f)
            assertEquals(h * 0.46f, fy, 0.01f)
        }
    }

    @Test
    fun initialFocusPrefersLatestElseFirst() {
        val entries = listOf(entry("a"), entry("b"), entry("c"))
        assertEquals(1, WheelMath.initialFocusIndex(entries, "b"))
        assertEquals(0, WheelMath.initialFocusIndex(entries, "missing"))
        assertEquals(0, WheelMath.initialFocusIndex(entries, null))
        assertEquals(0, WheelMath.initialFocusIndex(emptyList(), "a"))
    }

    @Test
    fun collapsedPreviewTakesEnabledUpToFive() {
        val list = (1..7).map { entry("e" + it) }
        assertEquals(listOf("e1", "e2", "e3", "e4", "e5"), WheelMath.collapsedPreview(list).map { it.id })
        val disabled = listOf(entry("a").copy(enabled = false), entry("b"))
        assertEquals(listOf("b"), WheelMath.collapsedPreview(disabled).map { it.id })
    }
}
