package com.saoma.quickwheel.scanner

import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.EntryStatus
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.WheelSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutScannerTest {

    private class FakeGateway(
        var permitted: Boolean = true,
        var packages: List<LauncherPackage> = emptyList(),
        var shortcuts: Map<String, List<RawShortcut>> = emptyMap(),
        var errorsOnPackage: Map<String, Exception> = emptyMap(),
        var permissionError: Exception? = null,
        var packagesError: Exception? = null,
    ) : ShortcutGateway {
        var shortcutsOfCalls = 0

        override fun hasShortcutHostPermission(): Boolean {
            permissionError?.let { throw it }
            return permitted
        }

        override fun launcherPackages(): List<LauncherPackage> {
            packagesError?.let { throw it }
            return packages
        }

        override fun shortcutsOf(packageName: String): List<RawShortcut> {
            shortcutsOfCalls++
            errorsOnPackage[packageName]?.let { throw it }
            return shortcuts[packageName].orEmpty()
        }
    }

    private val wechatScan = RawShortcut(
        packageName = "com.tencent.mm",
        appLabel = "微信",
        shortcutId = "launch_type_scan_qrcode",
        shortLabel = "扫一扫",
        intentAction = "com.tencent.mm.ui.ShortCutDispatchAction",
        intentComponent = "com.tencent.mm/com.tencent.mm.ui.LauncherUI",
        intentExtras = mapOf("LauncherUI.Shortcut.LaunchType" to "launch_type_scan_qrcode"),
    )
    private val wechatPay = RawShortcut(
        packageName = "com.tencent.mm",
        appLabel = "微信",
        shortcutId = "launch_type_offline_wallet",
        shortLabel = "收付款",
    )
    private val alipayScan = RawShortcut(
        packageName = "com.eg.android.AlipayGphone",
        appLabel = "支付宝",
        shortcutId = "1001",
        shortLabel = "扫一扫",
    )

    @Test
    fun normalMode_withoutHostPermission_skipsScanning() {
        val gateway = FakeGateway(
            permitted = false,
            packages = listOf(LauncherPackage("com.tencent.mm", "微信")),
            shortcuts = mapOf("com.tencent.mm" to listOf(wechatScan)),
        )
        val result = ShortcutScanner(gateway, now = { 1000L }).scan()

        assertEquals(ScanMode.NORMAL, result.mode)
        assertTrue(result.entries.isEmpty())
        assertEquals(0, result.packagesScanned)
        assertEquals(0, gateway.shortcutsOfCalls)
    }

    @Test
    fun permissionCheckThrows_degradesToNormal() {
        val gateway = FakeGateway(permissionError = SecurityException("boom"))
        val result = ShortcutScanner(gateway).scan()
        assertEquals(ScanMode.NORMAL, result.mode)
        assertTrue(result.entries.isEmpty())
    }

    @Test
    fun launcherMode_scansClassifiesAndMapsEntries() {
        val gateway = FakeGateway(
            permitted = true,
            packages = listOf(
                LauncherPackage("com.tencent.mm", "微信"),
                LauncherPackage("com.eg.android.AlipayGphone", "支付宝"),
            ),
            shortcuts = mapOf(
                "com.tencent.mm" to listOf(wechatScan, wechatPay),
                "com.eg.android.AlipayGphone" to listOf(alipayScan),
            ),
        )
        val result = ShortcutScanner(gateway, now = { 5000L }).scan()

        assertEquals(ScanMode.LAUNCHER, result.mode)
        assertEquals(2, result.packagesScanned)
        assertEquals(3, result.shortcutsSeen)
        assertEquals(3, result.entries.size)
        assertNull(result.error)

        val entries = result.entries
        // 顺序与扫描顺序一致，sortOrder 依次为 0..n
        assertEquals(listOf(0, 1, 2), entries.map { it.sortOrder })
        assertTrue(entries.all { it.kind == EntryKind.SCANNED })
        assertTrue(entries.all { it.status == EntryStatus.UNKNOWN })
        assertTrue(entries.all { it.createdAt == 5000L && it.updatedAt == 5000L })
        assertTrue(entries.all { it.icon == "app" })

        val scan = entries[0]
        assertEquals("com.tencent.mm#launch_type_scan_qrcode", scan.id)
        assertEquals(WheelSide.LEFT, scan.wheel)
        assertEquals("扫一扫", scan.label)
        assertEquals("微信", scan.appName)
        assertEquals("com.tencent.mm", scan.packageName)
        assertEquals(LaunchSpec.Shortcut(packageName = "com.tencent.mm", shortcutId = "launch_type_scan_qrcode"), scan.launch)
        val ref = scan.shortcutRef
        assertNotNull(ref)
        assertEquals("launch_type_scan_qrcode", ref!!.shortcutId)
        assertEquals("扫一扫", ref.shortLabel)
        assertEquals("com.tencent.mm.ui.ShortCutDispatchAction", ref.intentAction)
        assertEquals("com.tencent.mm/com.tencent.mm.ui.LauncherUI", ref.component)
        assertEquals("launch_type_scan_qrcode", ref.extras["LauncherUI.Shortcut.LaunchType"])

        assertEquals(WheelSide.RIGHT, entries[1].wheel)
        assertEquals("com.tencent.mm#launch_type_offline_wallet", entries[1].id)

        val pay = entries[2]
        assertEquals("com.eg.android.AlipayGphone#1001", pay.id)
        assertEquals(WheelSide.LEFT, pay.wheel)
        assertEquals("支付宝", pay.appName)
        assertEquals(LaunchSpec.Shortcut(packageName = "com.eg.android.AlipayGphone", shortcutId = "1001"), pay.launch)
    }

    @Test
    fun duplicateShortcutIds_areDropped() {
        val gateway = FakeGateway(
            permitted = true,
            packages = listOf(LauncherPackage("com.tencent.mm", "微信")),
            shortcuts = mapOf("com.tencent.mm" to listOf(wechatScan, wechatScan)),
        )
        val result = ShortcutScanner(gateway, now = { 1L }).scan()
        assertEquals(1, result.entries.size)
        assertEquals(1, result.shortcutsSeen)
    }

    @Test
    fun unmatchedKeyword_goesPendingAndBlankIdIgnored() {
        val gateway = FakeGateway(
            permitted = true,
            packages = listOf(LauncherPackage("com.example.app", "示例")),
            shortcuts = mapOf(
                "com.example.app" to listOf(
                    RawShortcut(packageName = "com.example.app", shortcutId = "shortcut_77", shortLabel = "快捷方式"),
                    RawShortcut(packageName = "com.example.app", shortcutId = " ", shortLabel = "空 id"),
                )
            ),
        )
        val result = ShortcutScanner(gateway, now = { 1L }).scan()
        assertEquals(1, result.entries.size)
        assertEquals(WheelSide.PENDING, result.entries[0].wheel)
        assertEquals("com.example.app#shortcut_77", result.entries[0].id)
    }

    @Test
    fun blankShortLabel_fallsBackToLongLabelThenId() {
        val gateway = FakeGateway(
            permitted = true,
            packages = listOf(LauncherPackage("com.example.app", "示例")),
            shortcuts = mapOf(
                "com.example.app" to listOf(
                    RawShortcut(packageName = "com.example.app", shortcutId = "a1", shortLabel = "", longLabel = "乘车码"),
                    RawShortcut(packageName = "com.example.app", shortcutId = "a2", shortLabel = "", longLabel = " "),
                )
            ),
        )
        val result = ShortcutScanner(gateway, now = { 1L }).scan()
        assertEquals("乘车码", result.entries[0].label)
        assertEquals(WheelSide.RIGHT, result.entries[0].wheel)
        assertEquals("a2", result.entries[1].label)
        assertEquals("示例", result.entries[1].appName)
    }

    @Test
    fun securityExceptionDuringScan_degradesToNormalWithoutCrash() {
        val gateway = FakeGateway(
            permitted = true,
            packages = listOf(
                LauncherPackage("com.tencent.mm", "微信"),
                LauncherPackage("com.unionpay", "云闪付"),
            ),
            shortcuts = mapOf("com.tencent.mm" to listOf(wechatScan)),
            errorsOnPackage = mapOf(
                "com.unionpay" to SecurityException("Caller can't access shortcut information")
            ),
        )
        val result = ShortcutScanner(gateway, now = { 1L }).scan()
        assertEquals(ScanMode.NORMAL, result.mode)
        assertNotNull(result.error)
        assertTrue(result.error!!.contains("Caller can't access"))
        // 已扫描到的保留，不崩溃
        assertEquals(1, result.entries.size)
    }

    @Test
    fun otherExceptionOnOnePackage_skipsItAndContinues() {
        val gateway = FakeGateway(
            permitted = true,
            packages = listOf(
                LauncherPackage("com.tencent.mm", "微信"),
                LauncherPackage("com.broken.app", "坏应用"),
            ),
            shortcuts = mapOf("com.tencent.mm" to listOf(wechatScan)),
            errorsOnPackage = mapOf("com.broken.app" to IllegalStateException("boom")),
        )
        val result = ShortcutScanner(gateway, now = { 1L }).scan()
        assertEquals(ScanMode.LAUNCHER, result.mode)
        assertEquals(1, result.entries.size)
        assertEquals(1, result.packagesScanned)
        assertEquals("boom", result.error)
    }

    @Test
    fun launcherPackagesThrowsSecurityException_degradesToNormal() {
        val gateway = FakeGateway(
            permitted = true,
            packagesError = SecurityException("denied"),
        )
        val result = ShortcutScanner(gateway).scan()
        assertEquals(ScanMode.NORMAL, result.mode)
        assertTrue(result.entries.isEmpty())
        assertNotNull(result.error)
    }

    @Test
    fun noShortcuts_returnsEmptyLauncherResult() {
        val gateway = FakeGateway(
            permitted = true,
            packages = listOf(LauncherPackage("com.tencent.mm", "微信")),
            shortcuts = emptyMap(),
        )
        val result = ShortcutScanner(gateway).scan()
        assertEquals(ScanMode.LAUNCHER, result.mode)
        assertTrue(result.entries.isEmpty())
        assertEquals(1, result.packagesScanned)
        assertNull(result.error)
    }

    @Test
    fun shortcutEntryId_usesPackageAndShortcutId() {
        assertEquals("com.tencent.mm#id", shortcutEntryId("com.tencent.mm", "id"))
    }

}
