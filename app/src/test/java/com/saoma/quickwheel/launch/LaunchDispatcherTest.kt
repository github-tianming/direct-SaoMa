package com.saoma.quickwheel.launch

import com.saoma.quickwheel.data.catalog.CatalogLoader
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.Macro
import com.saoma.quickwheel.data.model.WheelSide
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchDispatcherTest {

    private class FakeExecutor(
        var installed: Set<String> = setOf("com.tencent.mm", "com.eg.android.AlipayGphone", "com.unionpay"),
        var explicitOk: Boolean = true,
        var deepLinkOk: Boolean = true,
        var shortcutOk: Boolean = true,
        var homeOk: Boolean = true,
        var accessibilityReady: Boolean = true,
        var macroStartOk: Boolean = true,
        var throwOnExplicit: Exception? = null,
        var throwOnShortcut: Exception? = null,
    ) : LaunchExecutor {
        val explicitCalls = mutableListOf<LaunchSpec.Intent>()
        val deepLinkCalls = mutableListOf<LaunchSpec.DeepLink>()
        val shortcutCalls = mutableListOf<Pair<String, String>>()
        val homeCalls = mutableListOf<String>()
        val macroCalls = mutableListOf<String>()

        override fun isInstalled(packageName: String): Boolean = packageName in installed
        override fun startExplicit(spec: LaunchSpec.Intent): Boolean {
            explicitCalls += spec
            throwOnExplicit?.let { throw it }
            return explicitOk
        }
        override fun startDeepLink(spec: LaunchSpec.DeepLink): Boolean {
            deepLinkCalls += spec
            return deepLinkOk
        }
        override fun startShortcut(packageName: String, shortcutId: String): Boolean {
            shortcutCalls += packageName to shortcutId
            throwOnShortcut?.let { throw it }
            return shortcutOk
        }
        override fun openAppHome(packageName: String): Boolean {
            homeCalls += packageName
            return homeOk
        }
        override fun isAccessibilityReady(): Boolean = accessibilityReady
        override fun startMacro(macroId: String): Boolean {
            macroCalls += macroId
            return macroStartOk
        }
    }

    private fun catalogEntries(): Map<String, Entry> {
        val file = listOf(File("src/main/assets/catalog.json"), File("app/src/main/assets/catalog.json")).first { it.exists() }
        return CatalogLoader.parseCatalog(file.readText(Charsets.UTF_8), now = 1L).entries.associateBy { it.id }
    }

    private fun macroEntry(id: String = "macro_entry") = Entry(
        id = id,
        wheel = WheelSide.RIGHT,
        kind = EntryKind.MACRO,
        label = "我的宏",
        launch = LaunchSpec.MacroRef("macro-1"),
    )

    @Test
    fun intentEntry_launchesAndRecordsUsage() = runTest {
        val executor = FakeExecutor()
        val recorded = mutableListOf<String>()
        val dispatcher = LaunchDispatcher(executor, onLaunched = { recorded += it.id })

        val outcome = dispatcher.launch(catalogEntries().getValue("wechat_scan"))

        assertTrue(outcome is LaunchOutcome.Launched)
        val intent = executor.explicitCalls.single()
        assertEquals("com.tencent.mm.ui.ShortCutDispatchAction", intent.action)
        assertEquals("com.tencent.mm/com.tencent.mm.ui.LauncherUI", intent.component)
        assertEquals("launch_type_scan_qrcode", intent.extras["LauncherUI.Shortcut.LaunchType"])
        assertEquals(listOf("wechat_scan"), recorded)
        assertTrue(executor.homeCalls.isEmpty())
    }

    @Test
    fun deepLinkEntry_launchesAndRecordsUsage() = runTest {
        val executor = FakeExecutor()
        val recorded = mutableListOf<String>()
        val dispatcher = LaunchDispatcher(executor, onLaunched = { recorded += it.id })

        val outcome = dispatcher.launch(catalogEntries().getValue("alipay_paycode"))

        assertTrue(outcome is LaunchOutcome.Launched)
        assertEquals("alipays://platformapi/startapp?appId=20000056", executor.deepLinkCalls.single().uri)
        assertEquals(listOf("alipay_paycode"), recorded)
    }

    @Test
    fun notInstalled_failsWithoutAnyLaunchAndNoUsage() = runTest {
        val executor = FakeExecutor(installed = setOf("com.tencent.mm"))
        val recorded = mutableListOf<String>()
        val dispatcher = LaunchDispatcher(executor, onLaunched = { recorded += it.id })

        val outcome = dispatcher.launch(catalogEntries().getValue("alipay_paycode"))

        val failed = outcome as LaunchOutcome.Failed
        assertEquals(LaunchFailureReason.NOT_INSTALLED, failed.reason)
        assertTrue(failed.message.contains("未安装支付宝"))
        assertTrue(executor.deepLinkCalls.isEmpty())
        assertTrue(executor.homeCalls.isEmpty())
        assertTrue(recorded.isEmpty())
    }

    @Test
    fun disabledEntry_failsAsDisabled() = runTest {
        val executor = FakeExecutor()
        val dispatcher = LaunchDispatcher(executor)
        val outcome = dispatcher.launch(catalogEntries().getValue("wechat_scan").copy(enabled = false))
        assertEquals(LaunchFailureReason.DISABLED, (outcome as LaunchOutcome.Failed).reason)
        assertTrue(executor.explicitCalls.isEmpty())
    }

    @Test
    fun explicitThrowsSecurityException_fallsBackToNextSpec() = runTest {
        val executor = FakeExecutor(throwOnExplicit = SecurityException("not exported"))
        val recorded = mutableListOf<String>()
        val dispatcher = LaunchDispatcher(executor, onLaunched = { recorded += it.id })
        val entry = Entry(
            id = "e1",
            wheel = WheelSide.LEFT,
            kind = EntryKind.BUILTIN,
            label = "扫一扫",
            appName = "示例",
            packageName = "com.example",
            launch = LaunchSpec.Intent(action = "A", component = "com.example/.Nope"),
            fallbacks = listOf(LaunchSpec.DeepLink("example://scan")),
        )
        executor.installed = setOf("com.example")

        val outcome = dispatcher.launch(entry)

        assertTrue(outcome is LaunchOutcome.Launched)
        assertEquals(LaunchSpec.DeepLink("example://scan"), (outcome as LaunchOutcome.Launched).via)
        assertEquals("example://scan", executor.deepLinkCalls.single().uri)
        assertEquals(listOf("e1"), recorded)
    }

    @Test
    fun shortcutFallback_skippedWithoutHostPermission() = runTest {
        val executor = FakeExecutor(shortcutOk = true)
        val dispatcher = LaunchDispatcher(executor, hasShortcutHostPermission = { false })
        val entry = Entry(
            id = "e2",
            wheel = WheelSide.LEFT,
            kind = EntryKind.BUILTIN,
            label = "扫一扫",
            packageName = "com.tencent.mm",
            launch = LaunchSpec.Shortcut("com.tencent.mm", "launch_type_scan_qrcode"),
        )

        val outcome = dispatcher.launch(entry)

        // 普通模式不尝试 shortcut → 没有可执行路径 → 不发起注定被拒的调用，直接提示录制宏
        assertTrue(executor.shortcutCalls.isEmpty())
        val failed = outcome as LaunchOutcome.Failed
        assertEquals(LaunchFailureReason.ALL_FAILED, failed.reason)
        assertTrue(failed.message.contains("录制宏"))
        assertTrue(executor.homeCalls.isEmpty())
    }

    @Test
    fun shortcutSkippedWithoutHostPermission_stillTriesDeepLinkFallback() = runTest {
        val executor = FakeExecutor(deepLinkOk = true, homeOk = true)
        val dispatcher = LaunchDispatcher(executor, hasShortcutHostPermission = { false })
        val entry = Entry(
            id = "e3",
            wheel = WheelSide.LEFT,
            kind = EntryKind.BUILTIN,
            label = "扫一扫",
            packageName = "com.tencent.mm",
            launch = LaunchSpec.Shortcut("com.tencent.mm", "launch_type_scan_qrcode"),
            fallbacks = listOf(LaunchSpec.DeepLink("example://scan")),
        )

        val outcome = dispatcher.launch(entry)

        assertTrue(outcome is LaunchOutcome.Launched)
        assertTrue(executor.shortcutCalls.isEmpty())
        assertEquals("example://scan", executor.deepLinkCalls.single().uri)
        assertTrue(executor.homeCalls.isEmpty())
    }

    @Test
    fun shortcutSkippedAndDeepLinkFails_degradeToAppHome() = runTest {
        val executor = FakeExecutor(deepLinkOk = false, homeOk = true)
        val dispatcher = LaunchDispatcher(executor, hasShortcutHostPermission = { false })
        val entry = Entry(
            id = "e4",
            wheel = WheelSide.LEFT,
            kind = EntryKind.BUILTIN,
            label = "扫一扫",
            packageName = "com.tencent.mm",
            launch = LaunchSpec.Shortcut("com.tencent.mm", "launch_type_scan_qrcode"),
            fallbacks = listOf(LaunchSpec.DeepLink("example://scan")),
        )

        val outcome = dispatcher.launch(entry)

        assertTrue(outcome is LaunchOutcome.DegradedToAppHome)
        assertEquals(listOf("com.tencent.mm"), executor.homeCalls)
    }

    @Test
    fun shortcutWithHostPermission_launches() = runTest {
        val executor = FakeExecutor()
        val recorded = mutableListOf<String>()
        val dispatcher = LaunchDispatcher(
            executor,
            hasShortcutHostPermission = { true },
            onLaunched = { recorded += it.id },
        )
        val entry = Entry(
            id = "e2",
            wheel = WheelSide.LEFT,
            kind = EntryKind.SCANNED,
            label = "扫一扫",
            packageName = "com.tencent.mm",
            launch = LaunchSpec.Shortcut("com.tencent.mm", "launch_type_scan_qrcode"),
        )

        val outcome = dispatcher.launch(entry)

        assertTrue(outcome is LaunchOutcome.Launched)
        assertEquals(listOf("com.tencent.mm" to "launch_type_scan_qrcode"), executor.shortcutCalls)
        assertEquals(listOf("e2"), recorded)
    }

    @Test
    fun shortcutThrowsSecurityException_fallsBackToAppHome() = runTest {
        val executor = FakeExecutor(throwOnShortcut = SecurityException("Caller can't access"))
        val recorded = mutableListOf<String>()
        val dispatcher = LaunchDispatcher(
            executor,
            hasShortcutHostPermission = { true },
            onLaunched = { recorded += it.id },
        )
        val entry = Entry(
            id = "e2",
            wheel = WheelSide.LEFT,
            kind = EntryKind.SCANNED,
            label = "扫一扫",
            packageName = "com.tencent.mm",
            launch = LaunchSpec.Shortcut("com.tencent.mm", "launch_type_scan_qrcode"),
        )

        val outcome = dispatcher.launch(entry)

        assertTrue(outcome is LaunchOutcome.DegradedToAppHome)
        assertEquals(listOf("com.tencent.mm"), executor.homeCalls)
        assertTrue(recorded.isEmpty())
    }

    @Test
    fun allPathsFail_returnsFailureWithMacroHintAndNoUsage() = runTest {
        val executor = FakeExecutor(explicitOk = false, homeOk = false)
        val recorded = mutableListOf<String>()
        val dispatcher = LaunchDispatcher(executor, onLaunched = { recorded += it.id })

        val outcome = dispatcher.launch(catalogEntries().getValue("wechat_scan"))

        val failed = outcome as LaunchOutcome.Failed
        assertEquals(LaunchFailureReason.ALL_FAILED, failed.reason)
        assertTrue(failed.message.contains("录制宏"))
        assertTrue(executor.homeCalls.contains("com.tencent.mm"))
        assertTrue(recorded.isEmpty())
    }

    @Test
    fun shortcutOnlyEntryInNormalMode_doesNotAttemptRejectedIntent() = runTest {
        val executor = FakeExecutor()
        val dispatcher = LaunchDispatcher(executor, hasShortcutHostPermission = { false })
        val recorded = mutableListOf<String>()
        val dispatcher2 = LaunchDispatcher(executor, hasShortcutHostPermission = { false }, onLaunched = { recorded += it.id })

        val outcome = dispatcher2.launch(catalogEntries().getValue("unionpay_scan"))

        val failed = outcome as LaunchOutcome.Failed
        assertEquals(LaunchFailureReason.ALL_FAILED, failed.reason)
        assertTrue(failed.message.contains("录制宏"))
        assertTrue(executor.explicitCalls.isEmpty())
        assertTrue(executor.deepLinkCalls.isEmpty())
        assertTrue(executor.homeCalls.isEmpty())
        assertTrue(recorded.isEmpty())
    }

    @Test
    fun macroEntry_requiresAccessibilityThenStartsPlayback() = runTest {
        val executor = FakeExecutor(accessibilityReady = false)
        val dispatcher = LaunchDispatcher(executor, findMacro = { Macro(it, "我的宏") })
        val entry = macroEntry()

        val blocked = dispatcher.launch(entry)
        assertEquals(LaunchFailureReason.NO_ACCESSIBILITY, (blocked as LaunchOutcome.Failed).reason)

        executor.accessibilityReady = true
        val recorded = mutableListOf<String>()
        val dispatcher2 = LaunchDispatcher(executor, onLaunched = { recorded += it.id }, findMacro = { Macro(it, "我的宏") })
        val ok = dispatcher2.launch(entry)

        assertTrue(ok is LaunchOutcome.Launched)
        assertEquals(listOf("macro-1"), executor.macroCalls)
        assertEquals(listOf("macro_entry"), recorded)
        assertTrue(executor.explicitCalls.isEmpty())
    }

    @Test
    fun macroEntry_missingMacroOrFailStart_reportsFailure() = runTest {
        val executor = FakeExecutor()
        val entry = macroEntry()

        val missing = LaunchDispatcher(executor, findMacro = { null }).launch(entry)
        assertEquals(LaunchFailureReason.MACRO_NOT_FOUND, (missing as LaunchOutcome.Failed).reason)

        executor.macroStartOk = false
        val failed = LaunchDispatcher(executor, findMacro = { Macro(it, "我的宏") }).launch(entry)
        assertEquals(LaunchFailureReason.ALL_FAILED, (failed as LaunchOutcome.Failed).reason)
    }

    @Test
    fun recordUsageFailure_doesNotCrashLaunch() = runTest {
        val executor = FakeExecutor()
        val dispatcher = LaunchDispatcher(executor, onLaunched = { error("db down") })
        val outcome = dispatcher.launch(catalogEntries().getValue("wechat_scan"))
        assertTrue(outcome is LaunchOutcome.Launched)
    }
}
