package com.saoma.quickwheel.data.repo

import android.content.Context
import android.content.pm.PackageManager
import androidx.room.withTransaction
import com.saoma.quickwheel.data.catalog.Catalog
import com.saoma.quickwheel.data.db.DataCodec
import com.saoma.quickwheel.data.db.EntryOverrideEntity
import com.saoma.quickwheel.data.db.SaoMaDatabase
import com.saoma.quickwheel.data.db.UsageEntity
import com.saoma.quickwheel.data.db.toEntity
import com.saoma.quickwheel.data.db.toModel
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.Macro
import com.saoma.quickwheel.data.model.WheelSide
import com.saoma.quickwheel.scanner.MergePlan
import com.saoma.quickwheel.scanner.ShortcutMerger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** 目标应用是否已安装（可替换实现便于单元测试）。 */
fun interface PackageAvailability {
    fun isInstalled(packageName: String?): Boolean

    companion object {
        fun alwaysTrue(): PackageAvailability = PackageAvailability { true }
    }
}

class PackageManagerAvailability(context: Context) : PackageAvailability {
    private val pm: PackageManager = context.applicationContext.packageManager

    override fun isInstalled(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return true
        return try {
            pm.getApplicationInfo(packageName, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }
}

/**
 * 条目 / 用户覆盖 / 最近使用 / 宏 的统一仓库（任务 2.5）。
 * 合并规则见 [EntryRules]；重新扫描（[upsertEntries] / [seedBuiltin]）不会覆盖用户覆盖与使用记录。
 */
class EntryRepository(
    private val db: SaoMaDatabase,
    private val availability: PackageAvailability = PackageAvailability.alwaysTrue(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ScanResultSink {
    private val entryDao = db.entryDao()
    private val overrideDao = db.overrideDao()
    private val usageDao = db.usageDao()
    private val macroDao = db.macroDao()

    // ------------------------------------------------------------ observe

    /** 全部条目（已合并覆盖与最近使用，按 sortOrder 排序）。 */
    fun observeEntries(): Flow<List<Entry>> = combine(
        entryDao.observeAll(),
        overrideDao.observeAll(),
        usageDao.observeAll(),
    ) { entries, overrides, usages ->
        EntryRules.merge(
            entries = entries.map { it.toModel() },
            overrides = overrides.associate { it.entryId to it.toModel() },
            usages = usages.associate { it.entryId to it.toModel() },
        )
    }

    /** 某侧轮盘条目（PENDING 不返回）。 */
    fun observeWheel(wheel: WheelSide): Flow<List<Entry>> =
        observeEntries().map { EntryRules.entriesForWheel(it, wheel) }

    /** 「最新（最近使用）且可用」条目；[wheel] 非空时限定轮盘。 */
    fun observeLatestUsable(wheel: WheelSide? = null): Flow<Entry?> =
        observeEntries().map { entries ->
            EntryRules.pickLatestUsable(entries, wheel) { e -> availability.isInstalled(e.packageName) }
        }

    fun observeMacros(): Flow<List<Macro>> =
        macroDao.observeAll().map { list -> list.map { it.toModel() } }

    // ------------------------------------------------------------ read

    suspend fun getEntry(id: String): Entry? {
        val entity = entryDao.getById(id) ?: return null
        val override = overrideDao.getById(id)?.toModel()
        val usage = usageDao.getById(id)?.toModel()
        return EntryRules.applyState(entity.toModel(), override, usage)
    }

    suspend fun getEntries(): List<Entry> = EntryRules.merge(
        entries = entryDao.getAll().map { it.toModel() },
        overrides = overrideDao.getAll().associate { it.entryId to it.toModel() },
        usages = usageDao.getAll().associate { it.entryId to it.toModel() },
    )

    // ------------------------------------------------------------ write

    /** 写入内置目录（首次初始化 / 版本更新回填）。保留已有 createdAt，不触碰覆盖与使用记录。 */
    suspend fun seedBuiltin(catalog: Catalog) = upsertEntries(catalog.entries)

    /** 新增 / 更新条目（扫描器与自定义入口共用）。 */
    suspend fun upsertEntry(entry: Entry) = upsertEntries(listOf(entry))

    suspend fun upsertEntries(entries: List<Entry>) = db.withTransaction {
        val now = clock()
        val existing = entryDao.getAll().associateBy { it.id }
        val rows = entries.map { entry ->
            val createdAt = existing[entry.id]?.createdAt
                ?: entry.createdAt.takeIf { it > 0L }
                ?: now
            entry.copy(createdAt = createdAt, updatedAt = now).toEntity()
        }
        if (rows.isNotEmpty()) entryDao.upsertAll(rows)
    }

    /**
     * 合并一次本机快捷方式扫描结果（任务 3.3）：
     * 同 id 刷新、与内置同能力合并（启动指针改快捷方式、原 launch 下沉 fallbacks）、新条目追加、
     * 本次消失的旧 SCANNED 条目连同覆盖与使用记录一起清理；用户覆盖与最近使用记录本身不受影响。
     */
    override suspend fun applyScan(scanned: List<Entry>): MergePlan = db.withTransaction {
        val existing = entryDao.getAll().map { it.toModel() }
        val plan = ShortcutMerger.plan(existing, scanned, now = clock())
        if (plan.upserts.isNotEmpty()) upsertEntries(plan.upserts)
        // 旧 SCANNED 条目合并进内置条目：把用户覆盖 / 最近使用迁移到内置条目，避免重新扫描丢失用户调整
        plan.movedOverrides.forEach { (fromId, toId) ->
            overrideDao.getById(fromId)?.let { from ->
                if (overrideDao.getById(toId) == null) {
                    overrideDao.upsert(from.copy(entryId = toId))
                }
            }
            usageDao.getById(fromId)?.let { from ->
                val target = usageDao.getById(toId)
                when {
                    target == null -> usageDao.upsert(from.copy(entryId = toId))
                    from.lastUsedAt > target.lastUsedAt -> usageDao.upsert(
                        target.copy(lastUsedAt = from.lastUsedAt, useCount = target.useCount + from.useCount)
                    )
                }
            }
        }
        plan.removedIds.forEach { id ->
            entryDao.deleteById(id)
            overrideDao.deleteById(id)
            usageDao.deleteById(id)
        }
        plan
    }

    /** 删除条目：同步清理覆盖与使用记录；宏条目且无其他条目引用其宏时一并删除宏数据。 */
    suspend fun deleteEntry(id: String) = db.withTransaction {
        val entity = entryDao.getById(id)
        entryDao.deleteById(id)
        overrideDao.deleteById(id)
        usageDao.deleteById(id)
        val macroId = (DataCodec.decodeLaunch(entity?.launchJson) as? LaunchSpec.MacroRef)?.macroId
        if (macroId != null && !isMacroReferenced(macroId)) {
            macroDao.deleteById(macroId)
        }
    }

    // ------------------------------------------------------------ 用户覆盖

    suspend fun setEnabled(entryId: String, enabled: Boolean) = db.withTransaction {
        val now = clock()
        val existing = overrideDao.getById(entryId)
        val updated = existing?.copy(enabled = enabled, updatedAt = now)
            ?: EntryOverrideEntity(entryId = entryId, enabled = enabled, wheel = null, sortOrder = null, updatedAt = now)
        overrideDao.upsert(updated)
    }

    suspend fun setWheel(entryId: String, wheel: WheelSide) = db.withTransaction {
        val now = clock()
        val existing = overrideDao.getById(entryId)
        val updated = existing?.copy(wheel = wheel.name, updatedAt = now)
            ?: EntryOverrideEntity(entryId = entryId, enabled = null, wheel = wheel.name, sortOrder = null, updatedAt = now)
        overrideDao.upsert(updated)
    }

    /** 按给定顺序重排某侧轮盘（下标写入 sortOrder 覆盖）。 */
    suspend fun reorderWheel(wheel: WheelSide, orderedIds: List<String>) = db.withTransaction {
        val now = clock()
        orderedIds.forEachIndexed { index, id ->
            val existing = overrideDao.getById(id)
            val updated = existing?.copy(sortOrder = index, updatedAt = now)
                ?: EntryOverrideEntity(entryId = id, enabled = null, wheel = null, sortOrder = index, updatedAt = now)
            overrideDao.upsert(updated)
        }
    }

    /** 清除某条目的全部用户覆盖（恢复默认归类 / 排序 / 启用状态）。 */
    suspend fun clearOverride(entryId: String) = overrideDao.deleteById(entryId)

    // ------------------------------------------------------------ 最近使用

    /** 仅启动成功后调用：lastUsedAt = now，useCount + 1。 */
    suspend fun recordUsage(entryId: String) = db.withTransaction {
        val existing = usageDao.getById(entryId)
        usageDao.upsert(
            UsageEntity(
                entryId = entryId,
                lastUsedAt = clock(),
                useCount = (existing?.useCount ?: 0) + 1,
            )
        )
    }

    // ------------------------------------------------------------ 宏

    suspend fun getMacro(id: String): Macro? = macroDao.getById(id)?.toModel()

    suspend fun saveMacro(macro: Macro): Macro {
        val now = clock()
        val existing = macroDao.getById(macro.id)
        val toSave = macro.copy(
            createdAt = existing?.createdAt ?: macro.createdAt.takeIf { it > 0L } ?: now,
            updatedAt = now,
        )
        macroDao.upsert(toSave.toEntity())
        return toSave
    }

    /** 删除宏及其引用的全部条目（宏条目连同覆盖与使用记录一起清理）。 */
    suspend fun deleteMacro(id: String) = db.withTransaction {
        macroDao.deleteById(id)
        val referencing = entryDao.getAll().filter {
            (DataCodec.decodeLaunch(it.launchJson) as? LaunchSpec.MacroRef)?.macroId == id
        }
        referencing.forEach { entity ->
            entryDao.deleteById(entity.id)
            overrideDao.deleteById(entity.id)
            usageDao.deleteById(entity.id)
        }
    }

    private suspend fun isMacroReferenced(macroId: String): Boolean =
        entryDao.getAll().any {
            (DataCodec.decodeLaunch(it.launchJson) as? LaunchSpec.MacroRef)?.macroId == macroId
        }
}
