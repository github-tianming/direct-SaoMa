package com.saoma.quickwheel.fx

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.saoma.quickwheel.R

/** 轮盘反馈事件（任务 5.x）。 */
enum class FxEvent {
    /** 越过一个条目：tick 短音 + 轻震（30ms 节流）。 */
    TICK,
    /** 吸附停稳：snap 双音上行 + 一次 click 震动。 */
    SNAP,
    /** 轮盘展开：whoosh + 轻震。 */
    EXPAND,
    /** 轮盘收起：whoosh（低一档音高）+ 更轻的震动。 */
    COLLAPSE,
    /** 启动成功：ding + 双脉冲震动。 */
    LAUNCH,
}

/**
 * tick 节流器：30ms 内的重复越项合并为一次（纯逻辑，可单测）。
 */
class TickThrottle(
    private val minIntervalMs: Long = 30L,
    private val clock: () -> Long,
) {
    private var lastAt = Long.MIN_VALUE / 2

    fun tryAcquire(): Boolean {
        val now = clock()
        if (now - lastAt < minIntervalMs) return false
        lastAt = now
        return true
    }

    fun reset() {
        lastAt = Long.MIN_VALUE / 2
    }
}

/**
 * 反馈控制器：把「事件 → 音效 / 震动」与两个独立开关解耦，便于单测。
 * - 关闭音效不影响震动，反之亦然；
 * - TICK 受 30ms 节流；SNAP / EXPAND / COLLAPSE / LAUNCH 不节流（并会重置 tick 节流）。
 */
class FeedbackController(
    private val playSound: (FxEvent) -> Unit = {},
    private val vibrate: (FxEvent) -> Unit = {},
    private val soundEnabled: () -> Boolean = { true },
    private val hapticsEnabled: () -> Boolean = { true },
    clock: () -> Long = { SystemClock.elapsedRealtime() },
    throttleMs: Long = 30L,
) {
    private val throttle = TickThrottle(throttleMs, clock)

    fun onTick() {
        if (!throttle.tryAcquire()) return
        emit(FxEvent.TICK)
    }

    fun onSnap() {
        throttle.reset()
        emit(FxEvent.SNAP)
    }

    fun onExpand() {
        throttle.reset()
        emit(FxEvent.EXPAND)
    }

    fun onCollapse() {
        throttle.reset()
        emit(FxEvent.COLLAPSE)
    }

    fun onLaunch() {
        throttle.reset()
        emit(FxEvent.LAUNCH)
    }

    private fun emit(event: FxEvent) {
        if (soundEnabled()) runCatching { playSound(event) }
        if (hapticsEnabled()) runCatching { vibrate(event) }
    }
}

/** SoundPool 真机实现：预加载 4 个 WAV 音效（tools/gen_sounds.py 生成），用完可 close。 */
class AndroidSoundPlayer(context: Context) : AutoCloseable {

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val appContext = context.applicationContext

    private val samples: Map<FxEvent, Pair<Int, Float>> = runCatching {
        mapOf(
            FxEvent.TICK to (pool.load(appContext, R.raw.tick, 1) to 1.0f),
            FxEvent.SNAP to (pool.load(appContext, R.raw.snap, 1) to 1.0f),
            FxEvent.EXPAND to (pool.load(appContext, R.raw.expand, 1) to 1.0f),
            FxEvent.COLLAPSE to (pool.load(appContext, R.raw.expand, 1) to 0.82f),
            FxEvent.LAUNCH to (pool.load(appContext, R.raw.launch, 1) to 1.0f),
        )
    }.getOrDefault(emptyMap())

    fun play(event: FxEvent) {
        val (id, rate) = samples[event] ?: return
        if (id == 0) return
        runCatching { pool.play(id, 0.8f, 0.8f, 1, 0, rate) }
    }

    override fun close() {
        runCatching { pool.release() }
    }
}

/** 震动真机实现：API 26+ VibrationEffect；API 31+ 经 VibratorManager。 */
class AndroidHaptics(context: Context) {

    private val vibrator: Vibrator? = runCatching {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            app.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    fun perform(event: FxEvent) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val effect: VibrationEffect? = when (event) {
            FxEvent.TICK -> VibrationEffect.createOneShot(12L, 90)
            FxEvent.SNAP -> predefinedOr(VibrationEffect.EFFECT_CLICK, 20L, 150)
            FxEvent.EXPAND -> VibrationEffect.createOneShot(16L, 120)
            FxEvent.COLLAPSE -> VibrationEffect.createOneShot(10L, 80)
            FxEvent.LAUNCH -> VibrationEffect.createWaveform(longArrayOf(0L, 14L, 36L, 22L), intArrayOf(0, 120, 0, 170), -1)
        }
        if (effect == null) return
        runCatching { v.vibrate(effect) }
    }

    private fun predefinedOr(predefined: Int, fallbackMs: Long, fallbackAmplitude: Int): VibrationEffect =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            VibrationEffect.createPredefined(predefined)
        } else {
            VibrationEffect.createOneShot(fallbackMs, fallbackAmplitude)
        }
}
