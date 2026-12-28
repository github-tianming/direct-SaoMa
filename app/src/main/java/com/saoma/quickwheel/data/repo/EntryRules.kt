package com.saoma.quickwheel.data.repo

import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryOverride
import com.saoma.quickwheel.data.model.UsageRecord
import com.saoma.quickwheel.data.model.WheelSide

/**
 * 条目合并 / 排序 / 「最近使用」选择的纯规则（便于单元测试，不依赖 Android）。
 */
object EntryRules {

    private val entryOrder = compareBy<Entry>({ it.sortOrder }, { it.label }, { it.id })

    /** 把用户覆盖与最近使用记录合并到条目自身定义上。 */
    fun applyState(entry: Entry, override: EntryOverride?, usage: UsageRecord?): Entry {
        val base = if (override == null) entry else entry.copy(
            enabled = override.enabled ?: entry.enabled,
            wheel = override.wheel ?: entry.wheel,
            sortOrder = override.sortOrder ?: entry.sortOrder,
        )
        return if (usage == null) base else base.copy(
            lastUsedAt = usage.lastUsedAt,
            useCount = usage.useCount,
        )
    }

    /** 合并全部条目并按 sortOrder → label → id 排序。 */
    fun merge(
        entries: List<Entry>,
        overrides: Map<String, EntryOverride> = emptyMap(),
        usages: Map<String, UsageRecord> = emptyMap(),
    ): List<Entry> = entries
        .map { applyState(it, overrides[it.id], usages[it.id]) }
        .sortedWith(entryOrder)

    /** 某侧轮盘的条目（按排序），PENDING 不入盘。 */
    fun entriesForWheel(entries: List<Entry>, wheel: WheelSide): List<Entry> =
        entries.filter { it.wheel == wheel && wheel != WheelSide.PENDING }.sortedWith(entryOrder)

    /**
     * 「最新（最近使用）且可用」的条目：启用、已安装、非待确认、lastUsedAt > 0。
     * [wheel] 非空时限定该轮盘（展开轮盘时的默认居中项）。
     */
    fun pickLatestUsable(
        entries: List<Entry>,
        wheel: WheelSide? = null,
        isInstalled: (Entry) -> Boolean = { true },
    ): Entry? = entries
        .asSequence()
        .filter { it.wheel != WheelSide.PENDING }
        .filter { wheel == null || it.wheel == wheel }
        .filter { it.enabled }
        .filter { it.lastUsedAt > 0L }
        .filter(isInstalled)
        .maxByOrNull { it.lastUsedAt }
}
