package com.saoma.quickwheel.data

import com.saoma.quickwheel.data.catalog.CatalogLoader
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.EntryStatus
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.WheelSide
import com.saoma.quickwheel.data.repo.EntryCapability
import com.saoma.quickwheel.data.repo.EntryLaunchPlanner
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryLaunchPlannerTest {

    private fun catalogEntries(): List<Entry> {
        val file = listOf(
            File("src/main/assets/catalog.json"),
            File("app/src/main/assets/catalog.json"),
        ).first { it.exists() }
        return CatalogLoader.parseCatalog(file.readText(Charsets.UTF_8), now = 1L).entries
    }

    @Test
    fun normalMode_realCatalogCapabilities() {
        val byId = catalogEntries().associateBy { it.id }
        val expected = mapOf(
            "wechat_scan" to EntryCapability.DIRECT,
            "alipay_scan" to EntryCapability.DIRECT,
            "unionpay_scan" to EntryCapability.SHORTCUT_ONLY,
            "wechat_paycode" to EntryCapability.DIRECT,
            "alipay_paycode" to EntryCapability.DIRECT,
            "alipay_ride" to EntryCapability.DIRECT,
            "wechat_ride" to EntryCapability.NEEDS_MACRO,
            "unionpay_paycode" to EntryCapability.SHORTCUT_ONLY,
            "unionpay_ride" to EntryCapability.SHORTCUT_ONLY,
            "alipay_medical" to EntryCapability.NEEDS_MACRO,
            "wechat_medical" to EntryCapability.NEEDS_MACRO,
        )
        assertEquals(byId.keys, expected.keys)
        expected.forEach { (id, capability) ->
            assertEquals(id, capability, EntryLaunchPlanner.capabilityOf(byId.getValue(id), hasShortcutHostPermission = false))
        }
    }

    @Test
    fun normalModeLaunch_resolvesIntentDeepLinkAndMacroOnly() {
        val byId = catalogEntries().associateBy { it.id }

        val wechatScan = EntryLaunchPlanner.normalModeLaunch(byId.getValue("wechat_scan"))
        assertTrue(wechatScan is LaunchSpec.Intent)
        assertEquals("launch_type_scan_qrcode", (wechatScan as LaunchSpec.Intent).extras["LauncherUI.Shortcut.LaunchType"])

        val alipayPay = EntryLaunchPlanner.normalModeLaunch(byId.getValue("alipay_paycode"))
        assertEquals("alipays://platformapi/startapp?appId=20000056", (alipayPay as LaunchSpec.DeepLink).uri)

        // SHORTCUT_ONLY / MACRO_HINT 条目在普通模式下没有可直接执行的启动路径
        assertNull(EntryLaunchPlanner.normalModeLaunch(byId.getValue("unionpay_scan")))
        assertNull(EntryLaunchPlanner.normalModeLaunch(byId.getValue("wechat_ride")))

        val macroEntry = Entry(
            id = "m1",
            wheel = WheelSide.RIGHT,
            kind = EntryKind.MACRO,
            label = "自定义",
            launch = LaunchSpec.MacroRef("macro-1"),
        )
        assertEquals(LaunchSpec.MacroRef("macro-1"), EntryLaunchPlanner.normalModeLaunch(macroEntry))
        assertEquals(EntryCapability.MACRO, EntryLaunchPlanner.capabilityOf(macroEntry, hasShortcutHostPermission = false))
    }

    @Test
    fun fallbackDeepLink_isUsedWhenPrimaryLaunchMissing() {
        val entry = Entry(
            id = "x",
            wheel = WheelSide.LEFT,
            kind = EntryKind.SCANNED,
            label = "扫一扫",
            fallbacks = listOf(LaunchSpec.DeepLink("alipays://platformapi/startapp?saId=10000007")),
        )
        assertEquals(EntryCapability.DIRECT, EntryLaunchPlanner.capabilityOf(entry, hasShortcutHostPermission = false))
        assertTrue(EntryLaunchPlanner.normalModeLaunch(entry) is LaunchSpec.DeepLink)
    }

    @Test
    fun scannedShortcutEntry_shortcutOnlyInNormalMode_directInLauncherMode() {
        val scanned = Entry(
            id = "com.tencent.mm#launch_type_scan_qrcode",
            wheel = WheelSide.LEFT,
            kind = EntryKind.SCANNED,
            label = "扫一扫",
            packageName = "com.tencent.mm",
            launch = LaunchSpec.Shortcut(packageName = "com.tencent.mm", shortcutId = "launch_type_scan_qrcode"),
        )
        assertEquals(EntryCapability.SHORTCUT_ONLY, EntryLaunchPlanner.capabilityOf(scanned, hasShortcutHostPermission = false))
        assertEquals(EntryCapability.DIRECT, EntryLaunchPlanner.capabilityOf(scanned, hasShortcutHostPermission = true))
        assertNull(EntryLaunchPlanner.normalModeLaunch(scanned))
        assertTrue(EntryLaunchPlanner.needsMacroFallback(scanned, hasShortcutHostPermission = false))
        assertFalse(EntryLaunchPlanner.needsMacroFallback(scanned, hasShortcutHostPermission = true))
    }

    @Test
    fun builtinShortcutTemplate_staysShortcutOnlyEvenWithPermission() {
        // 内置云闪付条目只有快捷方式模板（非系统快捷方式 id），要等 3.3 与扫描结果合并后才具备真实启动指针
        val unionpayScan = catalogEntries().first { it.id == "unionpay_scan" }
        assertEquals(EntryCapability.SHORTCUT_ONLY, EntryLaunchPlanner.capabilityOf(unionpayScan, hasShortcutHostPermission = true))
    }

    @Test
    fun needsMacroFallback_matchesCapability() {
        val byId = catalogEntries().associateBy { it.id }
        assertFalse(EntryLaunchPlanner.needsMacroFallback(byId.getValue("wechat_scan"), hasShortcutHostPermission = false))
        assertFalse(EntryLaunchPlanner.needsMacroFallback(byId.getValue("alipay_ride"), hasShortcutHostPermission = false))
        assertTrue(EntryLaunchPlanner.needsMacroFallback(byId.getValue("unionpay_scan"), hasShortcutHostPermission = false))
        assertTrue(EntryLaunchPlanner.needsMacroFallback(byId.getValue("unionpay_ride"), hasShortcutHostPermission = false))
        assertTrue(EntryLaunchPlanner.needsMacroFallback(byId.getValue("wechat_ride"), hasShortcutHostPermission = false))
        assertTrue(EntryLaunchPlanner.needsMacroFallback(byId.getValue("alipay_medical"), hasShortcutHostPermission = false))
    }

    @Test
    fun macroDraftFor_buildsSuggestedNameAndKeepsWheelAndPackage() {
        val byId = catalogEntries().associateBy { it.id }

        val unionpay = EntryLaunchPlanner.macroDraftFor(byId.getValue("unionpay_scan"))
        assertEquals("unionpay_scan", unionpay.sourceEntryId)
        assertEquals("云闪付扫一扫", unionpay.suggestedName)
        assertEquals(WheelSide.LEFT, unionpay.wheel)
        assertEquals("com.unionpay", unionpay.packageName)
        assertEquals("app", unionpay.icon)

        val wechatRide = EntryLaunchPlanner.macroDraftFor(byId.getValue("wechat_ride"))
        assertEquals("微信乘车码", wechatRide.suggestedName)
        assertEquals(WheelSide.RIGHT, wechatRide.wheel)
        assertEquals("com.tencent.mm", wechatRide.packageName)
    }

    @Test
    fun macroDraftFor_edgeCases() {
        // 名称已以应用名开头：不重复拼接
        val prefixed = EntryLaunchPlanner.macroDraftFor(
            Entry(id = "a", wheel = WheelSide.RIGHT, kind = EntryKind.BUILTIN, label = "支付宝付款", appName = "支付宝")
        )
        assertEquals("支付宝付款", prefixed.suggestedName)

        // appName 为空：只用 label；超长截断到 20 字
        val tooLong = EntryLaunchPlanner.macroDraftFor(
            Entry(id = "b", wheel = WheelSide.LEFT, kind = EntryKind.MACRO, label = "一".repeat(30))
        )
        assertEquals(20, tooLong.suggestedName.length)

        // PENDING 条目默认放到右轮盘
        val pending = EntryLaunchPlanner.macroDraftFor(
            Entry(id = "c", wheel = WheelSide.PENDING, kind = EntryKind.BUILTIN, label = "我的二维码", appName = "微信")
        )
        assertEquals(WheelSide.RIGHT, pending.wheel)
        assertEquals("微信我的二维码", pending.suggestedName)
        assertNull(pending.icon)

        // 全空名称兜底用 id
        val empty = EntryLaunchPlanner.macroDraftFor(
            Entry(id = "entry-x", wheel = WheelSide.LEFT, kind = EntryKind.BUILTIN, label = " ", appName = " ")
        )
        assertEquals("entry-x", empty.suggestedName)
    }

    @Test
    fun planAll_preservesOrder() {
        val entries = catalogEntries()
        val plan = EntryLaunchPlanner.planAll(entries, hasShortcutHostPermission = false)
        assertEquals(entries.map { it.id }, plan.map { it.first.id })
        assertEquals(11, plan.size)
        assertEquals(
            5,
            plan.count { it.second == EntryCapability.DIRECT },
        )
    }
}
