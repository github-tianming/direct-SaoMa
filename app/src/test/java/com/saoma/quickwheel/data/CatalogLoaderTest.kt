package com.saoma.quickwheel.data

import com.saoma.quickwheel.data.catalog.CatalogLoader
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.EntryStatus
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.WheelSide
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogLoaderTest {

    private fun readRealCatalog(): String {
        val candidates = listOf(
            File("src/main/assets/catalog.json"),
            File("app/src/main/assets/catalog.json"),
        )
        return candidates.first { it.exists() }.readText(Charsets.UTF_8)
    }

    @Test
    fun parsesVerifiedCatalog() {
        val now = 1_700_000_000_000L
        val catalog = CatalogLoader.parseCatalog(readRealCatalog(), now = now)

        assertEquals(1, catalog.schemaVersion)
        assertEquals("2026-12-28", catalog.updatedAt)
        assertEquals(11, catalog.entries.size)
        val byId = catalog.entries.associateBy { it.id }

        // 微信扫一扫：INTENT + SHORTCUT 兜底
        val wechatScan = byId.getValue("wechat_scan")
        assertEquals(WheelSide.LEFT, wechatScan.wheel)
        assertEquals(EntryKind.BUILTIN, wechatScan.kind)
        assertEquals(EntryStatus.VERIFIED, wechatScan.status)
        assertTrue(wechatScan.enabled)
        assertEquals(0, wechatScan.sortOrder)
        assertEquals(now, wechatScan.createdAt)
        val intent = wechatScan.launch as LaunchSpec.Intent
        assertEquals("com.tencent.mm.ui.ShortCutDispatchAction", intent.action)
        assertEquals("com.tencent.mm/com.tencent.mm.ui.LauncherUI", intent.component)
        assertEquals("launch_type_scan_qrcode", intent.extras["LauncherUI.Shortcut.LaunchType"])
        assertEquals(listOf("FLAG_ACTIVITY_NEW_TASK", "FLAG_ACTIVITY_CLEAR_TOP"), intent.flags)
        assertEquals(
            LaunchSpec.Shortcut(packageName = "com.tencent.mm", shortcutId = "launch_type_scan_qrcode"),
            wechatScan.fallbacks.single(),
        )

        // 支付宝扫一扫：主 DEEPLINK + 备用 DEEPLINK + SHORTCUT 兜底（包名由条目补齐）
        val alipayScan = byId.getValue("alipay_scan")
        assertEquals("alipays://platformapi/startapp?saId=10000007", (alipayScan.launch as LaunchSpec.DeepLink).uri)
        assertEquals(2, alipayScan.fallbacks.size)
        assertEquals(
            "alipays://platformapi/startapp?appId=10000007&sourceId=scan3dtouch",
            (alipayScan.fallbacks[0] as LaunchSpec.DeepLink).uri,
        )
        val shortcutFallback = alipayScan.fallbacks[1] as LaunchSpec.Shortcut
        assertEquals("com.eg.android.AlipayGphone", shortcutFallback.packageName)
        assertEquals("1001", shortcutFallback.shortcutId)

        // 支付宝乘车码：间接验证 ok_indirect
        val alipayRide = byId.getValue("alipay_ride")
        assertEquals(WheelSide.RIGHT, alipayRide.wheel)
        assertEquals("ok_indirect", alipayRide.verification?.result)
        assertEquals("alipays://platformapi/startapp?saId=200011235", (alipayRide.launch as LaunchSpec.DeepLink).uri)

        // 云闪付扫一扫：SHORTCUT_ONLY + MACRO_HINT + shortcutRef
        val unionpayScan = byId.getValue("unionpay_scan")
        assertEquals(EntryStatus.SHORTCUT_ONLY, unionpayScan.status)
        assertEquals("SHORTCUT_ONLY", unionpayScan.marker)
        assertEquals("MACRO_HINT", unionpayScan.fallback)
        assertNull(unionpayScan.launch)
        assertTrue(unionpayScan.fallbacks.isEmpty())
        val ref = unionpayScan.shortcutRef
        assertNotNull(ref)
        assertEquals("id0", ref!!.shortcutId)
        assertEquals("com.unionpay/com.unionpay.activity.UPActivity3DTouch", ref.component)
        assertTrue(ref.extras.getValue("shortcur_extra").contains("/upwallet/scan"))

        // 医保码：MACRO_HINT + not_tested
        val medical = byId.getValue("alipay_medical")
        assertEquals(EntryStatus.MACRO_HINT, medical.status)
        assertEquals("not_tested", medical.verification?.result)
        assertNull(medical.launch)

        // 全部条目 wheel 仅 LEFT / RIGHT，sortOrder 等于数组下标
        assertEquals((0..10).toList(), catalog.entries.map { it.sortOrder })
        assertTrue(catalog.entries.all { it.wheel == WheelSide.LEFT || it.wheel == WheelSide.RIGHT })
    }

    @Test
    fun parsesMinimalCatalogWithUnknownFields() {
        val json = """
            {
              "schemaVersion": 2,
              "unknownTop": true,
              "entries": [
                {
                  "id": "custom_scan",
                  "wheel": "left",
                  "label": "扫一扫",
                  "packageName": "com.example.app",
                  "status": "verified",
                  "launch": { "type": "INTENT", "action": "com.example.SCAN", "component": "com.example.app/.ScanActivity", "extras": { "k": "v" }, "secretField": 1 }
                },
                {
                  "id": "custom_macro",
                  "wheel": "??",
                  "label": "自定义",
                  "status": "whatever",
                  "launch": { "type": "MACRO", "macroId": "m1" }
                }
              ]
            }
        """.trimIndent()
        val catalog = CatalogLoader.parseCatalog(json, now = 5L)
        assertEquals(2, catalog.schemaVersion)
        assertEquals(2, catalog.entries.size)

        val scan = catalog.entries[0]
        assertEquals(WheelSide.LEFT, scan.wheel)
        assertEquals(EntryStatus.VERIFIED, scan.status)
        assertEquals(LaunchSpec.Intent(action = "com.example.SCAN", component = "com.example.app/.ScanActivity", extras = mapOf("k" to "v")), scan.launch)

        val macro = catalog.entries[1]
        assertEquals(WheelSide.PENDING, macro.wheel)
        assertEquals(EntryStatus.UNKNOWN, macro.status)
        assertEquals(LaunchSpec.MacroRef("m1"), macro.launch)
        assertEquals(1, macro.sortOrder)
    }
}
