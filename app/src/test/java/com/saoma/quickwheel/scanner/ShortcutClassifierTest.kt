package com.saoma.quickwheel.scanner

import com.saoma.quickwheel.data.model.WheelSide
import org.junit.Assert.assertEquals
import org.junit.Test

class ShortcutClassifierTest {

    @Test
    fun scanKeywords_goLeft() {
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("扫一扫"))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("扫码"))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("扫描"))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("扫"))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify(" 扫 "))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("Scan"))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("Scanner"))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("QR"))
    }

    @Test
    fun codeKeywords_goRight() {
        listOf("付款码", "收付款", "收款", "支付码", "乘车码", "出行码", "医保码", "健康码", "场所码").forEach {
            assertEquals("label=$it", WheelSide.RIGHT, ShortcutClassifier.classify(it))
        }
        listOf("Pay Code", "code", "RIDE").forEach {
            assertEquals("label=$it", WheelSide.RIGHT, ShortcutClassifier.classify(it))
        }
    }

    @Test
    fun englishMatching_isCaseInsensitiveAndWhitespaceIgnored() {
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("  S c a n   Q R "))
        assertEquals(WheelSide.RIGHT, ShortcutClassifier.classify("  P A Y  "))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("\u3000扫一扫\u3000"))
    }

    @Test
    fun bothHit_scanWins() {
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("扫一扫付款码"))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("扫码收款"))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("Scan & Pay"))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify("My QR Code"))
    }

    @Test
    fun unmatchedOrBlank_goPending() {
        assertEquals(WheelSide.PENDING, ShortcutClassifier.classify("转账"))
        assertEquals(WheelSide.PENDING, ShortcutClassifier.classify("我的二维码"))
        assertEquals(WheelSide.PENDING, ShortcutClassifier.classify("扫货"))
        assertEquals(WheelSide.PENDING, ShortcutClassifier.classify(""))
        assertEquals(WheelSide.PENDING, ShortcutClassifier.classify(null))
        assertEquals(WheelSide.PENDING, ShortcutClassifier.classifyText("   "))
    }

    @Test
    fun shortcutIdAlsoClassified_whenLabelMisses() {
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify(label = "快捷方式", shortcutId = "shortcut_scan"))
        assertEquals(WheelSide.RIGHT, ShortcutClassifier.classify(label = "快捷方式", shortcutId = "offline_pay"))
        assertEquals(WheelSide.PENDING, ShortcutClassifier.classify(label = "快捷方式", shortcutId = "abc123"))
    }

    @Test
    fun longLabelParticipates() {
        assertEquals(WheelSide.RIGHT, ShortcutClassifier.classify(label = null, longLabel = "乘车码"))
        assertEquals(WheelSide.LEFT, ShortcutClassifier.classify(label = "", longLabel = "扫一扫", shortcutId = "x1"))
    }
}
