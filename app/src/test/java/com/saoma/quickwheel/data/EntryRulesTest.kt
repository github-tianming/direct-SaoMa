package com.saoma.quickwheel.data

import com.saoma.quickwheel.data.db.toEntity
import com.saoma.quickwheel.data.db.toModel
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.EntryOverride
import com.saoma.quickwheel.data.model.EntryStatus
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.NodeBounds
import com.saoma.quickwheel.data.model.NodeSelector
import com.saoma.quickwheel.data.model.ShortcutRef
import com.saoma.quickwheel.data.model.UsageRecord
import com.saoma.quickwheel.data.model.Verification
import com.saoma.quickwheel.data.model.WheelSide
import com.saoma.quickwheel.data.repo.EntryRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EntryRulesTest {

    private fun entry(
        id: String,
        wheel: WheelSide = WheelSide.LEFT,
        sortOrder: Int = 0,
        enabled: Boolean = true,
        lastUsedAt: Long = 0L,
        packageName: String? = "com.example." + id,
    ) = Entry(
        id = id,
        wheel = wheel,
        kind = EntryKind.BUILTIN,
        label = id,
        packageName = packageName,
        enabled = enabled,
        sortOrder = sortOrder,
        lastUsedAt = lastUsedAt,
    )

    @Test
    fun applyState_mergesOverrideAndUsage() {
        val base = entry("a", sortOrder = 3)
        val merged = EntryRules.applyState(
            entry = base,
            override = EntryOverride(entryId = "a", enabled = false, wheel = WheelSide.RIGHT, sortOrder = 7),
            usage = UsageRecord(entryId = "a", lastUsedAt = 999L, useCount = 4),
        )
        assertEquals(false, merged.enabled)
        assertEquals(WheelSide.RIGHT, merged.wheel)
        assertEquals(7, merged.sortOrder)
        assertEquals(999L, merged.lastUsedAt)
        assertEquals(4, merged.useCount)
    }

    @Test
    fun applyState_partialOverrideKeepsUnsetFields() {
        val base = entry("a", wheel = WheelSide.LEFT, sortOrder = 2)
        val merged = EntryRules.applyState(base, EntryOverride(entryId = "a", enabled = false), null)
        assertEquals(false, merged.enabled)
        assertEquals(WheelSide.LEFT, merged.wheel)
        assertEquals(2, merged.sortOrder)
        assertEquals(0L, merged.lastUsedAt)
    }

    @Test
    fun merge_sortsBySortOrderThenLabelThenId() {
        val entries = listOf(
            entry("c", sortOrder = 5),
            entry("b", sortOrder = 1),
            entry("a", sortOrder = 5).copy(label = "a"),
        )
        val merged = EntryRules.merge(
            entries = entries,
            overrides = mapOf("c" to EntryOverride(entryId = "c", sortOrder = 0)),
        )
        assertEquals(listOf("c", "b", "a"), merged.map { it.id })
    }

    @Test
    fun entriesForWheel_filtersSideAndExcludesPending() {
        val entries = listOf(
            entry("l2", WheelSide.LEFT, sortOrder = 2),
            entry("l1", WheelSide.LEFT, sortOrder = 1),
            entry("r1", WheelSide.RIGHT, sortOrder = 0),
            entry("p1", WheelSide.PENDING, sortOrder = 0),
        )
        assertEquals(listOf("l1", "l2"), EntryRules.entriesForWheel(entries, WheelSide.LEFT).map { it.id })
        assertEquals(listOf("r1"), EntryRules.entriesForWheel(entries, WheelSide.RIGHT).map { it.id })
        assertEquals(emptyList<String>(), EntryRules.entriesForWheel(entries, WheelSide.PENDING).map { it.id })
    }

    @Test
    fun pickLatestUsable_prefersMostRecentEnabledAndInstalled() {
        val entries = listOf(
            entry("old", lastUsedAt = 100L),
            entry("new", lastUsedAt = 300L),
            entry("mid", lastUsedAt = 200L),
            entry("never", lastUsedAt = 0L),
        )
        assertEquals("new", EntryRules.pickLatestUsable(entries)?.id)
        assertEquals("mid", EntryRules.pickLatestUsable(entries) { it.id != "new" }?.id)
    }

    @Test
    fun pickLatestUsable_skipsDisabledPendingAndUninstalled() {
        val entries = listOf(
            entry("disabled", lastUsedAt = 900L, enabled = false),
            entry("pending", wheel = WheelSide.PENDING, lastUsedAt = 800L),
            entry("uninstalled", lastUsedAt = 700L),
            entry("ok", lastUsedAt = 600L),
        )
        val picked = EntryRules.pickLatestUsable(entries) { it.id != "uninstalled" }
        assertEquals("ok", picked?.id)
    }

    @Test
    fun pickLatestUsable_scopedToWheel() {
        val entries = listOf(
            entry("leftRecent", WheelSide.LEFT, lastUsedAt = 500L),
            entry("rightRecent", WheelSide.RIGHT, lastUsedAt = 400L),
        )
        assertEquals("rightRecent", EntryRules.pickLatestUsable(entries, WheelSide.RIGHT)?.id)
        assertEquals("leftRecent", EntryRules.pickLatestUsable(entries, WheelSide.LEFT)?.id)
    }

    @Test
    fun pickLatestUsable_nullWhenNoUsage() {
        assertNull(EntryRules.pickLatestUsable(listOf(entry("a"), entry("b", lastUsedAt = 0L))))
    }

    @Test
    fun entryEntityRoundTrip_preservesAllFields() {
        val original = Entry(
            id = "wechat_scan",
            wheel = WheelSide.LEFT,
            kind = EntryKind.BUILTIN,
            label = "扫一扫",
            appName = "微信",
            packageName = "com.tencent.mm",
            icon = "app",
            status = EntryStatus.VERIFIED,
            marker = null,
            fallback = null,
            launch = LaunchSpec.Intent(
                action = "com.tencent.mm.ui.ShortCutDispatchAction",
                component = "com.tencent.mm/com.tencent.mm.ui.LauncherUI",
                extras = mapOf("LauncherUI.Shortcut.LaunchType" to "launch_type_scan_qrcode"),
                flags = listOf("FLAG_ACTIVITY_NEW_TASK", "FLAG_ACTIVITY_CLEAR_TOP"),
            ),
            fallbacks = listOf(LaunchSpec.Shortcut(packageName = "com.tencent.mm", shortcutId = "launch_type_scan_qrcode")),
            shortcutRef = ShortcutRef(shortcutId = "id0", shortLabel = "扫一扫"),
            verification = Verification(date = "2026-12-28", result = "ok", evidence = "BaseScanUI", note = "n"),
            enabled = true,
            sortOrder = 4,
            lastUsedAt = 0L,
            useCount = 0,
            createdAt = 1000L,
            updatedAt = 2000L,
        )
        assertEquals(original, original.toEntity().toModel())
    }

    @Test
    fun entryEntityRoundTrip_withMacroLaunchAndNodeStep() {
        val original = Entry(
            id = "macro_entry",
            wheel = WheelSide.RIGHT,
            kind = EntryKind.MACRO,
            label = "麦当劳点餐码",
            launch = LaunchSpec.MacroRef("macro-1"),
            fallbacks = listOf(
                LaunchSpec.DeepLink(uri = "alipays://platformapi/startapp?saId=1", packageName = "com.eg.android.AlipayGphone"),
                LaunchSpec.Intent(action = "A", component = "p/.c", extras = mapOf("k" to "v"), flags = listOf("FLAG")),
            ),
            createdAt = 5L,
            updatedAt = 6L,
        )
        assertEquals(original, original.toEntity().toModel())
        // 节点步骤单独验证 NodeSelector 的 bounds 往返
        val selector = NodeSelector(
            viewId = "id/x",
            text = "收钱",
            contentDescription = "d",
            className = "android.widget.TextView",
            bounds = NodeBounds(1, 2, 3, 4),
        )
        val step = com.saoma.quickwheel.data.model.MacroStep.TapNode(selector, delayBeforeMs = 250L)
        val encoded = com.saoma.quickwheel.data.model.MacroCodec.encodeSteps(listOf(step))
        assertEquals(listOf(step), com.saoma.quickwheel.data.model.MacroCodec.decodeSteps(encoded))
    }
}
