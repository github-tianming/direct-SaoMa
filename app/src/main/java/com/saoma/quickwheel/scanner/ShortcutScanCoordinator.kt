package com.saoma.quickwheel.scanner

import com.saoma.quickwheel.data.repo.ScanResultSink
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 扫描状态（UI 可观察：普通模式降级 / 上次扫描统计）。 */
data class ScanUiState(
    val lastResult: ScanResult? = null,
    val lastMerge: MergePlan? = null,
    val running: Boolean = false,
    val lastError: String? = null,
)

/** 包变动监听的可替换接口（真机实现见 [LauncherAppsChangeWatcher]，测试用假实现）。 */
fun interface PackageChangeWatcher {
    /** 开始监听安装 / 更新 / 卸载 / 快捷方式变更；返回句柄用于停止监听。 */
    fun watch(onChange: () -> Unit): AutoCloseable
}

/**
 * 扫描协调器（任务 3.3 / 3.4）：
 * - [refreshNow]：在 IO 线程执行 ShortcutScanner.scan() 并合并进 Room（去重、保留用户覆盖与最近使用）；
 *   普通模式下扫描器直接返回 NORMAL，不写库也不报错。
 * - [onPackageChanged]：包变动回调 → 防抖 1s（[debounceMs]）后自动刷新，多次变动合并为一次。
 * - [refreshManual]：管理页「重新扫描」立即执行，不经防抖。
 * 同一时刻只允许一次扫描（Mutex 串行）。
 */
class ShortcutScanCoordinator(
    private val repository: ScanResultSink,
    private val scanner: ShortcutScanner,
    private val scope: CoroutineScope,
    private val debounceMs: Long = 1000L,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()
    private var debounceJob: Job? = null
    private var watcherHandle: AutoCloseable? = null

    private val _state = MutableStateFlow(ScanUiState())
    val state: StateFlow<ScanUiState> = _state.asStateFlow()

    /** 冷启动 / 首次初始化调用：异步刷新（不阻塞主线程）。 */
    fun refreshAsync(): Job = scope.launch { refreshNow() }

    /** 管理页「重新扫描」：立即执行，跳过防抖。 */
    fun refreshManual(): Job {
        debounceJob?.cancel()
        debounceJob = null
        return scope.launch { refreshNow() }
    }

    suspend fun refreshNow(): ScanResult = mutex.withLock {
        _state.value = _state.value.copy(running = true, lastError = null)
        try {
            val result = withContext(ioDispatcher) { scanner.scan() }
            val merge = if (result.mode == ScanMode.LAUNCHER) {
                withContext(ioDispatcher) { repository.applyScan(result.entries) }
            } else {
                null
            }
            _state.value = _state.value.copy(
                lastResult = result,
                lastMerge = merge,
                running = false,
                lastError = result.error,
            )
            result
        } catch (e: SecurityException) {
            // 权限被收回：不崩溃、不重试循环，按普通模式记录
            val normal = ScanResult(mode = ScanMode.NORMAL, error = e.message)
            _state.value = _state.value.copy(lastResult = normal, running = false, lastError = e.message)
            normal
        } catch (e: Exception) {
            _state.value = _state.value.copy(running = false, lastError = e.message)
            throw e
        }
    }

    /** 包变动回调：防抖 [debounceMs]（默认 1s）后刷新；重复回调重置计时。 */
    fun onPackageChanged() {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(debounceMs)
            refreshNow()
        }
    }

    fun startWatching(watcher: PackageChangeWatcher) {
        watcherHandle?.close()
        watcherHandle = watcher.watch { onPackageChanged() }
    }

    fun stopWatching() {
        watcherHandle?.close()
        watcherHandle = null
        debounceJob?.cancel()
        debounceJob = null
    }
}
