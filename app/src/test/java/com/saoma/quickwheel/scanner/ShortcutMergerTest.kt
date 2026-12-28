package com.saoma.quickwheel.scanner

import com.saoma.quickwheel.data.catalog.CatalogLoader
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.ShortcutRef
import com.saoma.quickwheel.data.model.WheelSide
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutMergerTest {

    private fun builtinEntries(): List<Entry> {
        val file = listOf(File("src/main/assets/catalog.json"), File("app/src/main/assets/catalog.json")).first { it.exists() }
        return CatalogLoader.parseCatalog(file.readText(Charsets.UTF_8), now = 100L).entries
    }

    private fun scanned(
        pkg: String,
        id: String,
        label: String,
        wheel: WheelSide = ShortcutClassifier.classify(label),
        sortOrder: Int = 0,
    ) = Entry(
        id = shortcutEntryId(pkg, id),
        wheel = wheel,
        kind = EntryKind.SCANNED,
        label = label,
        appName = "示例应用",
        packageName = pkg,
        icon = "app",
        launch = LaunchSpec.Shortcut(packageName = pkg, shortcutId = id),
        shortcutRef = ShortcutRef(shortcutId = id, shortLabel = label),
        sortOrder = sortOrder,
        createdAt = 500L,
        updatedAt = 500L,
    )

    @Test
    fun newScannedShortcut_isAddedAfterExistingMaxSortOrder() {
        val existing = builtinEntries() // max sortOrder = 10
        val plan = ShortcutMerger.plan(existing, listOf(scanned("com.example.app", "s1", "扫一扫")), now = 999L)

        assertEquals(1, plan.addedCount)
        assertEquals(0, plan.mergedCount)
        assertEquals(0, plan.removedCount)
        val added = plan.upserts.single()
        assertEquals("com.example.app#s1", added.id)
        assertEquals(EntryKind.SCANNED, added.kind)
        assertEquals(WheelSide.LEFT, added.wheel)
        assertEquals(11, added.sortOrder)
        assertEquals(999L, added.createdAt)
        assertEquals(999L, added.updatedAt)
        assertTrue(plan.removedIds.isEmpty())
    }

    @Test
    fun sameScannedId_refreshesDefinitionAndKeepsSortOrder() {
        val old = scanned("com.example.app", "s1", "旧标签", WheelSide.LEFT, sortOrder = 3).copy(createdAt = 100L)
        val fresh = scanned("com.example.app", "s1", "扫一扫", WheelSide.LEFT, sortOrder = 0)
        val plan = ShortcutMerger.plan(listOf(old), listOf(fresh), now = 777L)

        assertEquals(0, plan.addedCount)
        assertEquals(0, plan.mergedCount)
        val updated = plan.upserts.single()
        assertEquals("com.example.app#s1", updated.id)
        assertEquals("扫一扫", updated.label)
        assertEquals(3, updated.sortOrder)
        assertEquals(100L, updated.createdAt)
        assertEquals(777L, updated.updatedAt)
        assertTrue(plan.removedIds.isEmpty())
    }

    @Test
    fun scannedShortcutMatchingBuiltinByExactLabel_isMergedIntoBuiltin() {
        val existing = builtinEntries()
        val wechatScanned = scanned("com.tencent.mm", "launch_type_scan_qrcode", "扫一扫")
        val plan = ShortcutMerger.plan(existing, listOf(wechatScanned), now = 999L)

        assertEquals(1, plan.mergedCount)
        assertEquals(0, plan.addedCount)
        val merged = plan.upserts.single()
        assertEquals("wechat_scan", merged.id)
        assertEquals(EntryKind.BUILTIN, merged.kind)
        // 启动指针改成快捷方式
        assertEquals(
            LaunchSpec.Shortcut(packageName = "com.tencent.mm", shortcutId = "launch_type_scan_qrcode"),
            merged.launch,
        )
        // 原 INTENT 下沉到 fallbacks 首部（普通模式仍可用）
        val firstFallback = merged.fallbacks.first() as LaunchSpec.Intent
        assertEquals("launch_type_scan_qrcode", firstFallback.extras["LauncherUI.Shortcut.LaunchType"])
        assertTrue(merged.fallbacks.any { it is LaunchSpec.Shortcut })
        assertNotNull(merged.shortcutRef)
        assertEquals("wechat_scan", merged.id)
        assertTrue(plan.removedIds.isEmpty())
    }

    @Test
    fun scannedShortcutMatchingBuiltinByCapabilityBucket_isMerged() {
        // 支付宝扫描到「收付款」，内置条目叫「付款码」→ 归入同一 PAYCODE 能力桶
        val existing = builtinEntries()
        val alipayPay = scanned("com.eg.android.AlipayGphone", "1002", "收付款")
        val plan = ShortcutMerger.plan(existing, listOf(alipayPay), now = 999L)

        assertEquals(1, plan.mergedCount)
        val merged = plan.upserts.single()
        assertEquals("alipay_paycode", merged.id)
        assertEquals(LaunchSpec.Shortcut(packageName = "com.eg.android.AlipayGphone", shortcutId = "1002"), merged.launch)
        val fallbackDeepLink = merged.fallbacks.first() as LaunchSpec.DeepLink
        assertEquals("alipays://platformapi/startapp?appId=20000056", fallbackDeepLink.uri)
        // 乘车码条目不受影响
        assertTrue(plan.removedIds.isEmpty())
    }

    @Test
    fun ambiguousBuiltinCandidates_doNotMerge() {
        // 同包同能力桶有两个候选（构造）→ 不合并，作为新扫描条目加入
        val b1 = Entry(id = "b1", wheel = WheelSide.RIGHT, kind = EntryKind.BUILTIN, label = "付款码", packageName = "com.x")
        val b2 = Entry(id = "b2", wheel = WheelSide.RIGHT, kind = EntryKind.BUILTIN, label = "收付款", packageName = "com.x")
        val plan = ShortcutMerger.plan(listOf(b1, b2), listOf(scanned("com.x", "s1", "支付码")), now = 1L)
        assertEquals(0, plan.mergedCount)
        assertEquals(1, plan.addedCount)
        assertEquals("com.x#s1", plan.upserts.single().id)
    }

    @Test
    fun unrelatedBuiltin_doesNotMerge() {
        val existing = builtinEntries()
        // 云闪付扫一扫（内置是 SHORTCUT_ONLY 模板）→ 标签一致合并进内置条目
        val unionScan = scanned("com.unionpay", "shortcut_scan_real", "扫一扫")
        val plan = ShortcutMerger.plan(existing, listOf(unionScan), now = 999L)
        assertEquals(1, plan.mergedCount)
        val merged = plan.upserts.single()
        assertEquals("unionpay_scan", merged.id)
        assertEquals(LaunchSpec.Shortcut("com.unionpay", "shortcut_scan_real"), merged.launch)
        assertTrue(merged.fallbacks.isEmpty())
    }

    @Test
    fun staleScannedEntries_areRemoved_butBuiltinAndMacroStay() {
        val existing = listOf(
            scanned("com.old.app", "gone", "扫一扫"),
            Entry(id = "m1", wheel = WheelSide.RIGHT, kind = EntryKind.MACRO, label = "我的宏", launch = LaunchSpec.MacroRef("macro-1")),
            builtinEntries().first { it.id == "wechat_scan" },
        )
        val plan = ShortcutMerger.plan(existing, emptyList(), now = 5L)

        assertEquals(listOf("com.old.app#gone"), plan.removedIds)
        assertEquals(1, plan.removedCount)
        assertTrue(plan.upserts.isEmpty())
        assertEquals(0, plan.totalScanned)
    }

    @Test
    fun previouslyScannedDuplicate_isMergedIntoBuiltinAndRemoved() {
        // 旧版本曾把该快捷方式存成独立的 SCANNED 条目；现在应合并进内置条目并清理旧 SCANNED
        val oldScanned = scanned("com.tencent.mm", "launch_type_scan_qrcode", "扫一扫")
        val existing = builtinEntries() + oldScanned
        val plan = ShortcutMerger.plan(existing, listOf(scanned("com.tencent.mm", "launch_type_scan_qrcode", "扫一扫")), now = 2L)

        assertEquals(1, plan.mergedCount)
        assertEquals(0, plan.addedCount)
        assertEquals(listOf("wechat_scan"), plan.upserts.map { it.id })
        assertEquals(listOf("com.tencent.mm#launch_type_scan_qrcode"), plan.removedIds)
        assertEquals(1, plan.removedCount)
        // 旧 SCANNED 条目的用户覆盖 / 使用记录迁移到内置条目
        assertEquals(mapOf("com.tencent.mm#launch_type_scan_qrcode" to "wechat_scan"), plan.movedOverrides)
    }

    @Test
    fun mergeIntoBuiltinWithoutPriorScanned_hasNoOverrideMove() {
        val plan = ShortcutMerger.plan(
            builtinEntries(),
            listOf(scanned("com.tencent.mm", "launch_type_scan_qrcode", "扫一扫")),
            now = 2L,
        )
        assertTrue(plan.movedOverrides.isEmpty())
    }

    @Test
    fun summaryText() {
        val empty = ShortcutMerger.plan(emptyList(), emptyList()).let { ShortcutMerger.summary(it) }
        assertEquals("未发现快捷方式", empty)
        val plan = ShortcutMerger.plan(emptyList(), listOf(scanned("com.a", "1", "扫一扫"), scanned("com.b", "2", "付款码")))
        assertEquals("新增 2 · 合并 0 · 移除 0", ShortcutMerger.summary(plan))
    }
}
