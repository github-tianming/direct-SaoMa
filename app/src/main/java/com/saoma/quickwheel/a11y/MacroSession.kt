package com.saoma.quickwheel.a11y

import com.saoma.quickwheel.data.model.Macro
import com.saoma.quickwheel.data.model.MacroStep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 录制 / 回放会话的跨界面状态（UI 与无障碍服务桥接）：
 * 录制在后台（目标 App）进行，MacroCreateScreen 通过这里的 StateFlow 感知结束与步数。
 */
object MacroSession {

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    private val _stepCount = MutableStateFlow(0)
    val stepCount: StateFlow<Int> = _stepCount.asStateFlow()

    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    private val _lastPlaybackMessage = MutableStateFlow<String?>(null)
    val lastPlaybackMessage: StateFlow<String?> = _lastPlaybackMessage.asStateFlow()

    /** 最近一次录制的步骤（结束时写入）。 */
    @Volatile
    var recordedSteps: List<MacroStep> = emptyList()

    /** 最近一次录制是否被取消。 */
    @Volatile
    var lastCancelled: Boolean = false

    /** 进行中的录制状态机（系统重建无障碍服务时用于恢复录制，任务 7.4）。 */
    internal var activeRecorder: MacroRecorderState? = null

    fun service(): SaoMaAccessibilityService? = SaoMaAccessibilityService.instance

    fun startRecording(): Boolean {
        val svc = service() ?: return false
        lastCancelled = false
        recordedSteps = emptyList()
        return svc.startRecording()
    }

    fun stopRecording(): List<MacroStep> {
        val svc = service()
        if (svc != null) return svc.stopRecording()
        _recording.value = false
        return recordedSteps
    }

    fun cancelRecording() {
        service()?.cancelRecording()
        lastCancelled = true
    }

    /** 启动回放（宏步骤由调用方从仓库读出）。服务未连接 / 无步骤返回 false。 */
    fun startPlayback(macro: Macro): Boolean {
        val svc = service() ?: return false
        if (macro.steps.isEmpty()) return false
        return svc.startPlayback(macro)
    }

    fun cancelPlayback() {
        service()?.cancelPlayback()
    }

    // ---- 仅由 SaoMaAccessibilityService 调用 ----

    internal fun onRecordingStarted() {
        lastCancelled = false
        recordedSteps = emptyList()
        _recording.value = true
        _stepCount.value = 0
    }

    internal fun onStepsChanged(count: Int) {
        _stepCount.value = count
    }

    internal fun onRecordingStopped(steps: List<MacroStep>) {
        recordedSteps = steps
        _recording.value = false
        _stepCount.value = steps.size
    }

    internal fun onRecordingCancelled() {
        lastCancelled = true
        recordedSteps = emptyList()
        _recording.value = false
        _stepCount.value = 0
    }

    internal fun onPlaybackStarted() {
        _playing.value = true
        _lastPlaybackMessage.value = null
    }

    internal fun onPlaybackFinished(result: PlaybackResult) {
        _playing.value = false
        _lastPlaybackMessage.value = result.message
    }
}
