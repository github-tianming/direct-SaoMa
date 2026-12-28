package com.saoma.quickwheel.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.EntryOverride
import com.saoma.quickwheel.data.model.EntryStatus
import com.saoma.quickwheel.data.model.Macro
import com.saoma.quickwheel.data.model.MacroCodec
import com.saoma.quickwheel.data.model.UsageRecord
import com.saoma.quickwheel.data.model.WheelSide

@Entity(tableName = "entries")
data class EntryEntity(
    @PrimaryKey val id: String,
    val wheel: String,
    val kind: String,
    val label: String,
    val appName: String,
    val packageName: String?,
    val icon: String?,
    val status: String,
    val marker: String?,
    val fallback: String?,
    val launchJson: String?,
    val fallbacksJson: String?,
    val shortcutRefJson: String?,
    val verificationJson: String?,
    val enabled: Boolean,
    val sortOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "entry_overrides")
data class EntryOverrideEntity(
    @PrimaryKey val entryId: String,
    val enabled: Boolean?,
    val wheel: String?,
    val sortOrder: Int?,
    val updatedAt: Long,
)

@Entity(tableName = "usage_records")
data class UsageEntity(
    @PrimaryKey val entryId: String,
    val lastUsedAt: Long,
    val useCount: Int,
)

@Entity(tableName = "macros")
data class MacroEntity(
    @PrimaryKey val id: String,
    val name: String,
    val stepsJson: String,
    val createdAt: Long,
    val updatedAt: Long,
)

// ---------------------------------------------------------------- mapping

fun Entry.toEntity(): EntryEntity = EntryEntity(
    id = id,
    wheel = wheel.name,
    kind = kind.name,
    label = label,
    appName = appName,
    packageName = packageName,
    icon = icon,
    status = status.name,
    marker = marker,
    fallback = fallback,
    launchJson = DataCodec.encodeLaunch(launch),
    fallbacksJson = DataCodec.encodeLaunchList(fallbacks),
    shortcutRefJson = DataCodec.encodeShortcutRef(shortcutRef),
    verificationJson = DataCodec.encodeVerification(verification),
    enabled = enabled,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

/** 还原条目自身定义（不含用户覆盖与最近使用，需由 EntryRules.applyState 合并）。 */
fun EntryEntity.toModel(): Entry = Entry(
    id = id,
    wheel = WheelSide.fromStorage(wheel),
    kind = EntryKind.fromStorage(kind),
    label = label,
    appName = appName,
    packageName = packageName,
    icon = icon,
    status = EntryStatus.fromStorage(status),
    marker = marker,
    fallback = fallback,
    launch = DataCodec.decodeLaunch(launchJson),
    fallbacks = DataCodec.decodeLaunchList(fallbacksJson),
    shortcutRef = DataCodec.decodeShortcutRef(shortcutRefJson),
    verification = DataCodec.decodeVerification(verificationJson),
    enabled = enabled,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun EntryOverrideEntity.toModel(): EntryOverride = EntryOverride(
    entryId = entryId,
    enabled = enabled,
    wheel = wheel?.let { raw -> WheelSide.values().firstOrNull { it.name == raw } },
    sortOrder = sortOrder,
    updatedAt = updatedAt,
)

fun EntryOverride.toEntity(): EntryOverrideEntity = EntryOverrideEntity(
    entryId = entryId,
    enabled = enabled,
    wheel = wheel?.name,
    sortOrder = sortOrder,
    updatedAt = updatedAt,
)

fun UsageEntity.toModel(): UsageRecord = UsageRecord(
    entryId = entryId,
    lastUsedAt = lastUsedAt,
    useCount = useCount,
)

fun Macro.toEntity(): MacroEntity = MacroEntity(
    id = id,
    name = name,
    stepsJson = MacroCodec.encodeSteps(steps),
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun MacroEntity.toModel(): Macro = Macro(
    id = id,
    name = name,
    steps = runCatching { MacroCodec.decodeSteps(stepsJson) }.getOrDefault(emptyList()),
    createdAt = createdAt,
    updatedAt = updatedAt,
)
