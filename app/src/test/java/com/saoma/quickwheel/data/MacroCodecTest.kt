package com.saoma.quickwheel.data

import com.saoma.quickwheel.data.model.MacroCodec
import com.saoma.quickwheel.data.model.MacroStep
import com.saoma.quickwheel.data.model.NodeBounds
import com.saoma.quickwheel.data.model.NodeSelector
import com.saoma.quickwheel.data.model.ScrollDirection
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroCodecTest {

    private val sampleSteps = listOf(
        MacroStep.LaunchApp(packageName = "com.eg.android.AlipayGphone"),
        MacroStep.WaitWindow(
            packageName = "com.eg.android.AlipayGphone",
            activity = "com.alipay.mobile.scan.as.main.MainCaptureActivity",
            title = "扫一扫",
            timeoutMs = 5000L,
            delayBeforeMs = 300L,
        ),
        MacroStep.TapNode(
            selector = NodeSelector(
                viewId = "com.eg.android.AlipayGphone:id/btn",
                contentDescription = "付款码",
                className = "android.widget.Button",
                bounds = NodeBounds(10, 20, 110, 80),
            ),
            delayBeforeMs = 450L,
        ),
        MacroStep.TapXY(x = 540, y = 1200, delayBeforeMs = 200L),
        MacroStep.Swipe(fromX = 500, fromY = 1500, toX = 500, toY = 400, durationMs = 250L, delayBeforeMs = 150L),
        MacroStep.Wait(ms = 800L),
        MacroStep.Scroll(
            direction = ScrollDirection.DOWN,
            selector = NodeSelector(className = "androidx.recyclerview.widget.RecyclerView"),
            delayBeforeMs = 100L,
        ),
        MacroStep.Back(delayBeforeMs = 50L),
    )

    @Test
    fun encodeAndDecode_roundTripsAllStepTypes() {
        val json = MacroCodec.encodeSteps(sampleSteps)
        val decoded = MacroCodec.decodeSteps(json)
        assertEquals(sampleSteps, decoded)
    }

    @Test
    fun encode_usesTypeDiscriminatorAndFieldNames() {
        val json = MacroCodec.encodeSteps(sampleSteps)
        assertTrue(json.contains("\"type\":\"launch_app\""))
        assertTrue(json.contains("\"type\":\"tap_node\""))
        assertTrue(json.contains("\"viewId\":\"com.eg.android.AlipayGphone:id/btn\""))
        assertTrue(json.contains("\"delayBeforeMs\":450"))
    }

    @Test
    fun decode_blankOrNull_returnsEmptyList() {
        assertEquals(emptyList<MacroStep>(), MacroCodec.decodeSteps(null))
        assertEquals(emptyList<MacroStep>(), MacroCodec.decodeSteps(""))
        assertEquals(emptyList<MacroStep>(), MacroCodec.decodeSteps("   "))
        assertEquals(emptyList<MacroStep>(), MacroCodec.decodeSteps("[]"))
    }

    @Test
    fun decode_ignoresUnknownFields() {
        val json = "[{\"type\":\"wait\",\"ms\":500,\"delayBeforeMs\":10,\"futureField\":\"x\"}]"
        assertEquals(listOf(MacroStep.Wait(ms = 500L, delayBeforeMs = 10L)), MacroCodec.decodeSteps(json))
    }

    @Test
    fun decode_defaultsMissingOptionalFields() {
        val json = "[{\"type\":\"tap_xy\",\"x\":1,\"y\":2}]"
        assertEquals(listOf(MacroStep.TapXY(x = 1, y = 2)), MacroCodec.decodeSteps(json))
    }

    @Test(expected = SerializationException::class)
    fun decode_unknownStepType_throws() {
        MacroCodec.decodeSteps("[{\"type\":\"teleport\"}]")
    }

    @Test
    fun nodeBounds_center() {
        val bounds = NodeBounds(left = 0, top = 100, right = 200, bottom = 300)
        assertEquals(100, bounds.centerX)
        assertEquals(200, bounds.centerY)
    }
}
