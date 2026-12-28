package com.saoma.quickwheel.scanner

import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.repo.ScanResultSink
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShortcutScanCoordinatorTest {

    private class FakeSink : ScanResultSink {
        val applied = mutableListOf<List<Entry>>()
        override suspend fun applyScan(scanned: List<Entry>): MergePlan {
            applied += scanned
            return MergePlan(
                upserts = scanned,
                removedIds = emptyList(),
                addedCount = scanned.size,
                mergedCount = 0,
                removedCount = 0,
                totalScanned = scanned.size,
            )
        }
    }

    private class FakeGateway(
        var permitted: Boolean = true,
        var packages: List<LauncherPackage> = emptyList(),
        var shortcuts: Map<String, List<RawShortcut>> = emptyMap(),
        var error: Exception? = null,
    ) : ShortcutGateway {
        var shortcutsOfCalls = 0
        override fun hasShortcutHostPermission(): Boolean = permitted
        override fun launcherPackages(): List<LauncherPackage> = packages
        override fun shortcutsOf(packageName: String): List<RawShortcut> {
            shortcutsOfCalls++
            error?.let { throw it }
            return shortcuts[packageName].orEmpty()
        }
    }

    private val wechatScan = RawShortcut(
        packageName = "com.tencent.mm",
        appLabel = "微信",
        shortcutId = "launch_type_scan_qrcode",
        shortLabel = "扫一扫",
    )

    private fun launcherGateway() = FakeGateway(
        permitted = true,
        packages = listOf(LauncherPackage("com.tencent.mm", "微信")),
        shortcuts = mapOf("com.tencent.mm" to listOf(wechatScan)),
    )

    @Test
    fun refreshInNormalMode_doesNotWriteSink() = runTest {
        val sink = FakeSink()
        val gateway = FakeGateway(permitted = false, packages = listOf(LauncherPackage("com.tencent.mm", "微信")))
        val coordinator = ShortcutScanCoordinator(sink, ShortcutScanner(gateway), this, ioDispatcher = StandardTestDispatcher(testScheduler))

        val result = coordinator.refreshNow()

        assertEquals(ScanMode.NORMAL, result.mode)
        assertTrue(sink.applied.isEmpty())
        assertEquals(0, gateway.shortcutsOfCalls)
        assertEquals(ScanMode.NORMAL, coordinator.state.value.lastResult?.mode)
        assertTrue(coordinator.state.value.lastMerge == null)
        assertNull(coordinator.state.value.lastError)
        assertTrue(!coordinator.state.value.running)
    }

    @Test
    fun refreshInLauncherMode_scansAndApplies() = runTest {
        val sink = FakeSink()
        val coordinator = ShortcutScanCoordinator(sink, ShortcutScanner(launcherGateway(), now = { 42L }), this, ioDispatcher = StandardTestDispatcher(testScheduler))

        val result = coordinator.refreshNow()

        assertEquals(ScanMode.LAUNCHER, result.mode)
        assertEquals(1, sink.applied.size)
        assertEquals(listOf("com.tencent.mm#launch_type_scan_qrcode"), sink.applied.single().map { it.id })
        val merge = coordinator.state.value.lastMerge
        assertNotNull(merge)
        assertEquals(1, merge!!.addedCount)
    }

    @Test
    fun packageChange_isDebouncedOneSecondAndCoalesced() = runTest {
        val sink = FakeSink()
        val coordinator = ShortcutScanCoordinator(sink, ShortcutScanner(launcherGateway()), this, ioDispatcher = StandardTestDispatcher(testScheduler))

        coordinator.onPackageChanged()
        advanceTimeBy(500)
        runCurrent()
        assertTrue(sink.applied.isEmpty())

        // 500ms 后再来一次变动，重置 1s 计时
        coordinator.onPackageChanged()
        advanceTimeBy(900)
        runCurrent()
        assertTrue(sink.applied.isEmpty())

        advanceTimeBy(200)
        runCurrent()
        assertEquals(1, sink.applied.size)

        // 继续推进时间不会重复扫描
        advanceTimeBy(5000)
        runCurrent()
        assertEquals(1, sink.applied.size)
    }

    @Test
    fun manualRefresh_runsImmediatelyAndCancelsPendingDebounce() = runTest {
        val sink = FakeSink()
        val coordinator = ShortcutScanCoordinator(sink, ShortcutScanner(launcherGateway()), this, ioDispatcher = StandardTestDispatcher(testScheduler))

        coordinator.onPackageChanged()
        advanceTimeBy(300)
        coordinator.refreshManual()
        runCurrent()
        assertEquals(1, sink.applied.size)

        advanceTimeBy(5000)
        runCurrent()
        assertEquals(1, sink.applied.size)
    }

    @Test
    fun securityExceptionDuringScan_isRecordedAsNormalMode() = runTest {
        val sink = FakeSink()
        val gateway = FakeGateway(
            permitted = true,
            packages = listOf(LauncherPackage("com.unionpay", "云闪付")),
            error = SecurityException("Caller can't access shortcut information"),
        )
        val coordinator = ShortcutScanCoordinator(sink, ShortcutScanner(gateway), this, ioDispatcher = StandardTestDispatcher(testScheduler))

        val result = coordinator.refreshNow()

        assertEquals(ScanMode.NORMAL, result.mode)
        assertNotNull(coordinator.state.value.lastError)
        assertTrue(sink.applied.isEmpty())
    }

    @Test
    fun startWatching_forwardsCallbackAndStopClosesHandle() = runTest {
        val sink = FakeSink()
        val coordinator = ShortcutScanCoordinator(sink, ShortcutScanner(launcherGateway()), this, ioDispatcher = StandardTestDispatcher(testScheduler))
        var callback: (() -> Unit)? = null
        var closed = false
        val watcher = PackageChangeWatcher { onChange ->
            callback = onChange
            AutoCloseable { closed = true }
        }

        coordinator.startWatching(watcher)
        assertNotNull(callback)
        callback!!.invoke()
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(1, sink.applied.size)

        coordinator.stopWatching()
        assertTrue(closed)
    }
}
