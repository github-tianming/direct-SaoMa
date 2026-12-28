package com.saoma.quickwheel.fx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackControllerTest {

    @Test
    fun tickIsThrottledWithin30ms() {
        var now = 1000L
        val throttle = TickThrottle(30L) { now }
        assertTrue(throttle.tryAcquire())
        now = 1010L
        assertFalse(throttle.tryAcquire())
        now = 1029L
        assertFalse(throttle.tryAcquire())
        now = 1030L
        assertTrue(throttle.tryAcquire())
    }

    @Test
    fun throttleAllowsAgainAfterReset() {
        var now = 0L
        val throttle = TickThrottle(30L) { now }
        assertTrue(throttle.tryAcquire())
        throttle.reset()
        assertTrue(throttle.tryAcquire())
    }

    @Test
    fun feedbackControllerEmitsBothWhenEnabled() {
        var now = 0L
        val sounds = mutableListOf<FxEvent>()
        val vibes = mutableListOf<FxEvent>()
        val c = FeedbackController(
            playSound = { sounds += it },
            vibrate = { vibes += it },
            clock = { now },
        )
        c.onTick()
        now = 10L
        c.onTick() // 被节流
        now = 40L
        c.onTick()
        c.onSnap()
        c.onExpand()
        c.onLaunch()
        assertEquals(listOf(FxEvent.TICK, FxEvent.TICK, FxEvent.SNAP, FxEvent.EXPAND, FxEvent.LAUNCH), sounds)
        assertEquals(sounds, vibes)
    }

    @Test
    fun soundOffKeepsHapticsOn() {
        val sounds = mutableListOf<FxEvent>()
        val vibes = mutableListOf<FxEvent>()
        val c = FeedbackController(
            playSound = { sounds += it },
            vibrate = { vibes += it },
            soundEnabled = { false },
            hapticsEnabled = { true },
            clock = { 100L },
        )
        c.onSnap()
        assertTrue(sounds.isEmpty())
        assertEquals(listOf(FxEvent.SNAP), vibes)
    }

    @Test
    fun hapticsOffKeepsSoundOn() {
        val sounds = mutableListOf<FxEvent>()
        val vibes = mutableListOf<FxEvent>()
        val c = FeedbackController(
            playSound = { sounds += it },
            vibrate = { vibes += it },
            soundEnabled = { true },
            hapticsEnabled = { false },
            clock = { 100L },
        )
        c.onExpand()
        assertEquals(listOf(FxEvent.EXPAND), sounds)
        assertTrue(vibes.isEmpty())
    }

    @Test
    fun bothOffEmitsNothing() {
        val sounds = mutableListOf<FxEvent>()
        val vibes = mutableListOf<FxEvent>()
        val c = FeedbackController(
            playSound = { sounds += it },
            vibrate = { vibes += it },
            soundEnabled = { false },
            hapticsEnabled = { false },
            clock = { 100L },
        )
        c.onTick()
        c.onCollapse()
        c.onLaunch()
        assertTrue(sounds.isEmpty())
        assertTrue(vibes.isEmpty())
    }

    @Test
    fun snapResetsTickThrottle() {
        var now = 0L
        val sounds = mutableListOf<FxEvent>()
        val c = FeedbackController(playSound = { sounds += it }, clock = { now }, hapticsEnabled = { false })
        c.onTick()
        now = 10L
        c.onSnap()
        now = 20L
        c.onTick() // snap 重置了节流 → 允许
        assertEquals(listOf(FxEvent.TICK, FxEvent.SNAP, FxEvent.TICK), sounds)
    }
}
