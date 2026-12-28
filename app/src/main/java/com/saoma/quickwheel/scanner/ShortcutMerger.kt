package com.saoma.quickwheel.scanner

import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.WheelSide

/** 一次扫描合并的结果：需 upsert 的条目定义 + 需清理的旧扫描条目 + 统计（管理页「重新扫描」展示）。 */
data class MergePlan(
    val upserts: List<Entry>,
    val removedIds: List<String>,
    val addedCount: Int,
    val mergedCount: Int,
    val removedCount: Int,
    val totalScanned: Int,
    /** 合并进内置条目后，旧 SCANNED 条目的用户覆盖 / 使用记录需要迁移到的目标（fromId -> toId）。 */
    val movedOverrides: Map<String, String> = emptyMap(),
)

/**
 * 扫描结果合并（任务 3.3，纯函数便于单测）：
 * 1. 与已有 SCANNED 条目同 id（pkg#shortcutId）→ 刷新定义（保留原 sortOrder）；
 * 2. 与内置条目（BUILTIN）同包名且「同一能力」（同轮盘 / 同类关键词）→ 合并到内置条目：启动指针改为快捷方式，原 launch 下沉到 fallbacks 首部；
 * 3. 其余作为新 SCANNED 条目加入（sortOrder 接在现有最大值之后）；
 * 4. 本次未出现的旧 SCANNED 条目 → 移除（应用卸载 / 快捷方式取消时）。
 * 用户覆盖（禁用 / 归类 / 排序）与最近使用记录存在独立表，合并不会触碰。
 */
object ShortcutMerger {

    fun plan(existing: List<Entry>, scanned: List<Entry>, now: Long = 0L): MergePlan {
        val existingScanned = existing.filter { it.kind == EntryKind.SCANNED }.associateBy { it.id }
        val existingBuiltin = existing.filter { it.kind == EntryKind.BUILTIN }
        val existingById = existing.associateBy { it.id }

        val upserts = LinkedHashMap<String, Entry>()
        var added = 0
        var merged = 0
        var nextSort = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val consumedBuiltinIds = HashSet<String>()
        val movedOverrides = LinkedHashMap<String, String>()

        for (raw in scanned) {
            val scannedEntry = raw.copy(updatedAt = if (now > 0L) now else raw.updatedAt)
            // 1) 与内置条目同包同能力 → 合并进内置（若此前以 SCANNED 形式存在过，旧记录在下方 removedIds 中清理）
            val builtin = findBuiltinMatch(existingBuiltin, scannedEntry, consumedBuiltinIds)
            if (builtin != null) {
                consumedBuiltinIds += builtin.id
                upserts[builtin.id] = mergeIntoBuiltin(builtin, scannedEntry, now)
                if (existingScanned.containsKey(scannedEntry.id) && scannedEntry.id != builtin.id) {
                    movedOverrides[scannedEntry.id] = builtin.id
                }
                merged++
                continue
            }
            // 2) 与已有 SCANNED 同 id → 刷新定义并保留排序
            val sameScanned = existingScanned[scannedEntry.id]
            if (sameScanned != null) {
                upserts[scannedEntry.id] = scannedEntry.copy(
                    sortOrder = sameScanned.sortOrder,
                    createdAt = sameScanned.createdAt,
                )
                continue
            }
            // 3) 其余作为新 SCANNED 条目
            val newEntry = scannedEntry.copy(
                sortOrder = nextSort++,
                createdAt = if (now > 0L) now else scannedEntry.createdAt,
                updatedAt = if (now > 0L) now else scannedEntry.updatedAt,
            )
            upserts[newEntry.id] = newEntry
            added++
        }

        // 旧 SCANNED 条目中本次既未刷新、也未保留（含已合并进内置的重复项）的全部移除
        val removedIds = existingScanned.keys.filter { it !in upserts.keys }

        return MergePlan(
            upserts = upserts.values.toList(),
            removedIds = removedIds,
            addedCount = added,
            mergedCount = merged,
            removedCount = removedIds.size,
            totalScanned = scanned.size,
            movedOverrides = movedOverrides,
        )
    }

    /** 同包名 + 同一能力的 BUILTIN 条目（先按能力桶匹配，再退回标签完全相等）。 */
    internal fun findBuiltinMatch(existingBuiltin: List<Entry>, scanned: Entry, consumed: Set<String>): Entry? {
        val pkg = scanned.packageName ?: return null
        val candidates = existingBuiltin.filter { it.packageName == pkg && it.id !in consumed }
        if (candidates.isEmpty()) return null
        candidates.firstOrNull { it.label == scanned.label }?.let { return it }
        val bucket = capabilityBucket(scanned.label)
        if (bucket == CapabilityBucket.OTHER) return null
        val bucketMatches = candidates.filter { capabilityBucket(it.label) == bucket }
        return bucketMatches.singleOrNull()
    }

    internal fun mergeIntoBuiltin(builtin: Entry, scanned: Entry, now: Long): Entry {
        val shortcutPointer = scanned.launch as? LaunchSpec.Shortcut
            ?: LaunchSpec.Shortcut(packageName = scanned.packageName, shortcutId = scanned.shortcutRef?.shortcutId ?: scanned.id.substringAfter('#'))
        val fallbacks = buildList {
            builtin.launch?.let { if (it !is LaunchSpec.Shortcut) add(it) }
            addAll(builtin.fallbacks)
        }.distinct()
        return builtin.copy(
            launch = shortcutPointer,
            fallbacks = fallbacks,
            shortcutRef = scanned.shortcutRef ?: builtin.shortcutRef,
            updatedAt = if (now > 0L) now else builtin.updatedAt,
        )
    }

    /** 同能力归类桶：用于把扫描到的「收付款」与内置「付款码」等不同叫法归并。 */
    internal enum class CapabilityBucket { SCAN, PAYCODE, RIDE, MEDICAL, OTHER }

    private val paycodeWords = listOf("付款码", "收付款", "收款", "支付码", "pay", "payment")
    private val rideWords = listOf("乘车码", "出行码", "乘车", "地铁", "公交", "ride", "transit")
    private val medicalWords = listOf("医保码", "医保", "health")

    internal fun capabilityBucket(label: String): CapabilityBucket {
        val text = ShortcutClassifier.normalize(label)
        if (text.isEmpty()) return CapabilityBucket.OTHER
        if (ShortcutClassifier.classifyText(label) == WheelSide.LEFT) return CapabilityBucket.SCAN
        if (paycodeWords.any { text.contains(it) }) return CapabilityBucket.PAYCODE
        if (rideWords.any { text.contains(it) }) return CapabilityBucket.RIDE
        if (medicalWords.any { text.contains(it) }) return CapabilityBucket.MEDICAL
        return CapabilityBucket.OTHER
    }

    /** 供 3.4 手动刷新统计文案使用。 */
    fun summary(plan: MergePlan): String =
        if (plan.totalScanned == 0) "未发现快捷方式" else "新增 ${plan.addedCount} · 合并 ${plan.mergedCount} · 移除 ${plan.removedCount}"
}
