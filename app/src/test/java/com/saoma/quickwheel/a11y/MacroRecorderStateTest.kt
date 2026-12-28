package com.saoma.quickwheel.a11y

import com.saoma.quickwheel.data.model.MacroStep
import com.saoma.quickwheel.data.model.NodeBounds
import com.saoma.quickwheel.data.model.ScrollDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroRecorderStateTest {

    private fun node(
        viewId: String? = "com.app:id/btn_scan",
        text: String? = "扫一扫",
        desc: String? = null,
        pwd: Boolean = false,
    ) = NodeSnapshot(
        viewId = viewId,
        text = text,
        contentDescription = desc,
        className = "android.widget.Button",
        bounds = NodeBounds(10, 20, 110, 120),
        isPassword = pwd,
    )

    @Test
    fun click_recordsTapNodeWithSelectorAndBounds() {
        val state = MacroRecorderState()
        assertTrue(state.recordClick(node(), now = 1000L))
        val step = state.steps.single() as MacroStep.TapNode
        assertEquals("com.app:id/btn_scan", step.selector.viewId)
        assertEquals("扫一扫", step.selector.text)
        assertEquals("android.widget.Button", step.selector.className)
        assertEquals(NodeBounds(10, 20, 110, 120), step.selector.bounds)
        assertEquals(0L, step.delayBeforeMs)
    }

    @Test
    fun gapIsClampedBetweenMinAndMax() {
        val state = MacroRecorderState(minGapMs = 200L, maxGapMs = 10_000L)
        state.recordClick(node(), now = 1000L)
        state.recordClick(node(), now = 1050L)   // 50ms → 夹到 200
        state.recordClick(node(), now = 600_000L) // 很远 → 夹到 10000
        val delays = state.steps.map { it.delayBeforeMs }
        assertEquals(listOf(0L, 200L, 10_000L), delays)
    }

    @Test
    fun passwordField_doesNotRecordText() {
        val snapshot = node(viewId = "com.app:id/pwd", text = "123456", pwd = true)
        assertTrue(MacroRecorderState.isSensitive(snapshot))
        val selector = MacroRecorderState.selectorFrom(snapshot)
        assertNotNull(selector)
        assertNull(selector!!.text)
        assertNull(selector.contentDescription)
        assertEquals("com.app:id/pwd", selector.viewId)
        assertNotNull(selector.bounds)
    }

    @Test
    fun otpField_doesNotRecordText() {
        val snapshot = node(viewId = "com.app:id/et_verify_code", text = "8842", pwd = false)
        assertTrue(MacroRecorderState.isSensitive(snapshot))
        assertNull(MacroRecorderState.selectorFrom(snapshot)!!.text)
        // 提示文案里含"验证码"
        val hintSnapshot = node(viewId = null, text = "请输入验证码", desc = null)
        assertTrue(MacroRecorderState.isSensitive(hintSnapshot))
        assertNull(MacroRecorderState.selectorFrom(hintSnapshot)!!.text)
    }

    @Test
    fun normalField_keepsText() {
        assertFalse(MacroRecorderState.isSensitive(node()))
        assertEquals("扫一扫", MacroRecorderState.selectorFrom(node())!!.text)
    }

    @Test
    fun windowWait_dedupesRepeatedSameWindow() {
        val state = MacroRecorderState()
        assertTrue(state.recordWindow("com.app", "com.app.MainActivity", "主页", now = 1000L))
        assertFalse(state.recordWindow("com.app", "com.app.MainActivity", "主页", now = 1500L))
        assertEquals(1, state.steps.size)
        val w = state.steps.single() as MacroStep.WaitWindow
        assertEquals("com.app", w.packageName)
        assertEquals("com.app.MainActivity", w.activity)
        assertEquals(5000L, w.timeoutMs)
    }

    @Test
    fun windowWait_mergesRapidTransition() {
        val state = MacroRecorderState()
        state.recordWindow("com.app", "com.app.MainActivity", null, now = 1000L)
        // 200ms 后切到新窗口 → 合并替换上一条
        assertTrue(state.recordWindow("com.app", "com.app.pay.PayActivity", null, now = 1200L))
        assertEquals(1, state.steps.size)
        assertEquals("com.app.pay.PayActivity", (state.steps.single() as MacroStep.WaitWindow).activity)
    }

    @Test
    fun windowWait_distinctWindowAddsNewStepWithDelay() {
        val state = MacroRecorderState()
        state.recordWindow("com.app", "com.app.MainActivity", null, now = 1000L)
        state.recordWindow("com.app", "com.app.pay.PayActivity", null, now = 3000L)
        assertEquals(2, state.steps.size)
        assertEquals(2000L, state.steps[1].delayBeforeMs)
    }

    @Test
    fun scroll_recordsDirectionAndAnchor() {
        val state = MacroRecorderState()
        assertTrue(state.recordScroll(node(viewId = "com.app:id/list"), ScrollDirection.DOWN, now = 500L))
        val step = state.steps.single() as MacroStep.Scroll
        assertEquals(ScrollDirection.DOWN, step.direction)
        assertEquals("com.app:id/list", step.selector?.viewId)
    }

    @Test
    fun scrollMergesFramesWithinWindow() {
        val state = MacroRecorderState(scrollMergeMs = 500L)
        assertTrue(state.recordScroll(null, ScrollDirection.DOWN, now = 1000L))
        assertFalse(state.recordScroll(null, ScrollDirection.DOWN, now = 1200L))
        assertFalse(state.recordScroll(null, ScrollDirection.DOWN, now = 1400L))
        assertEquals(1, state.steps.size)
        // 超过合并窗口后重新记录
        assertTrue(state.recordScroll(null, ScrollDirection.DOWN, now = 2000L))
        assertEquals(2, state.steps.size)
    }

    @Test
    fun missingPackage_doesNotRecordWindow() {
        val state = MacroRecorderState()
        assertFalse(state.recordWindow(null, "X", null, now = 1L))
        assertTrue(state.steps.isEmpty())
    }

    @Test
    fun appendAndClear() {
        val state = MacroRecorderState()
        state.recordClick(node(), now = 100L)
        state.appendStep(MacroStep.Back())
        state.appendStep(MacroStep.Wait(ms = 1200))
        assertEquals(3, state.steps.size)
        state.clear()
        assertTrue(state.steps.isEmpty())
    }
}
