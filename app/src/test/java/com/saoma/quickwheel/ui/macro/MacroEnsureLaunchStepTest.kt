package com.saoma.quickwheel.ui.macro

import com.saoma.quickwheel.data.model.MacroStep
import com.saoma.quickwheel.data.model.NodeBounds
import com.saoma.quickwheel.data.model.NodeSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroEnsureLaunchStepTest {

    @Test
    fun withLaunchPrefix_prependsLaunchForTargetPackage() {
        val recorded = listOf(
            MacroStep.WaitWindow(packageName = "com.tencent.mm", title = "微信"),
            MacroStep.TapNode(selector = NodeSelector(text = "扫一扫")),
        )
        val result = withLaunchPrefix(recorded, "com.tencent.mm")
        assertEquals(3, result.size)
        val first = result.first() as MacroStep.LaunchApp
        assertEquals("com.tencent.mm", first.packageName)
        assertEquals(recorded, result.drop(1))
    }

    @Test
    fun withLaunchPrefix_noopWithoutTargetPackage() {
        val recorded = listOf(MacroStep.WaitWindow(packageName = "com.tencent.mm"))
        assertEquals(recorded, withLaunchPrefix(recorded, null))
        assertEquals(recorded, withLaunchPrefix(recorded, ""))
    }

    @Test
    fun withLaunchPrefix_doesNotDuplicateExistingLaunch() {
        val recorded = listOf(
            MacroStep.LaunchApp(packageName = "com.tencent.mm"),
            MacroStep.WaitWindow(packageName = "com.tencent.mm"),
        )
        assertEquals(recorded, withLaunchPrefix(recorded, "com.tencent.mm"))
    }

    @Test
    fun describeStep_fallsBackToBoundsCenterWhenNoIdentity() {
        val step = MacroStep.TapNode(selector = NodeSelector(bounds = NodeBounds(100, 200, 300, 400)), delayBeforeMs = 0L)
        val text = describeStep(step)
        assertTrue(text.contains("200") && text.contains("300"))
    }

    @Test
    fun describeStep_usesTextAndViewIdWhenPresent() {
        val step = MacroStep.TapNode(
            selector = NodeSelector(viewId = "com.app:id/btn_scan", text = "扫一扫"),
            delayBeforeMs = 0L,
        )
        val text = describeStep(step)
        assertTrue(text.contains("扫一扫"))
        assertTrue(text.contains("btn_scan"))
    }
}
