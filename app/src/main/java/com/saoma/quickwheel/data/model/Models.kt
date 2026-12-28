package com.saoma.quickwheel.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 轮盘归属：LEFT = 扫一扫集合，RIGHT = 码集合，PENDING = 待确认（不上盘，仅管理页展示）。 */
enum class WheelSide {
    LEFT, RIGHT, PENDING;

    companion object {
        fun fromStorage(raw: String?): WheelSide = values().firstOrNull { it.name == raw } ?: PENDING
    }
}

/** 条目来源：内置目录 / 本机快捷方式扫描 / 用户宏。 */
enum class EntryKind {
    BUILTIN, SCANNED, MACRO;

    companion object {
        fun fromStorage(raw: String?): EntryKind = values().firstOrNull { it.name == raw } ?: BUILTIN
    }
}

/** 目录里的真机验证状态（scanned / macro 条目为 UNKNOWN）。 */
enum class EntryStatus {
    VERIFIED, SHORTCUT_ONLY, MACRO_HINT, UNKNOWN;

    companion object {
        fun fromStorage(raw: String?): EntryStatus = when (raw?.lowercase()) {
            "verified" -> VERIFIED
            "shortcut_only" -> SHORTCUT_ONLY
            "macro_hint" -> MACRO_HINT
            else -> UNKNOWN
        }
    }
}

/**
 * 启动方式（design.md §3 的四种形态）：
 * - INTENT：显式 Intent（action + component + 字符串 extras + flags），如微信扫一扫 / 收付款；
 * - DEEPLINK：ACTION_VIEW + Uri，如 alipays://...；
 * - SHORTCUT：LauncherApps.startShortcut（仅默认桌面高级模式可用）；
 * - MACRO：无障碍回放宏（macroId 指向 macros 表）。
 */
@Serializable
sealed interface LaunchSpec {

    @Serializable
    @SerialName("INTENT")
    data class Intent(
        val action: String? = null,
        val component: String? = null,
        val extras: Map<String, String> = emptyMap(),
        val flags: List<String> = emptyList(),
    ) : LaunchSpec

    @Serializable
    @SerialName("DEEPLINK")
    data class DeepLink(
        val uri: String,
        val packageName: String? = null,
        val component: String? = null,
    ) : LaunchSpec

    @Serializable
    @SerialName("SHORTCUT")
    data class Shortcut(
        val packageName: String? = null,
        val shortcutId: String,
    ) : LaunchSpec

    @Serializable
    @SerialName("MACRO")
    data class MacroRef(val macroId: String) : LaunchSpec
}

/** SHORTCUT_ONLY 条目保存的长按快捷方式模板（供默认桌面高级模式使用）。 */
@Serializable
data class ShortcutRef(
    val shortcutId: String,
    val shortLabel: String? = null,
    val intentAction: String? = null,
    val component: String? = null,
    val extras: Map<String, String> = emptyMap(),
)

/** 内置目录的真机验证信息。 */
@Serializable
data class Verification(
    val date: String? = null,
    val result: String? = null,
    val evidence: String? = null,
    val note: String? = null,
)

/**
 * 轮盘条目（领域模型，已合并用户覆盖与最近使用记录）。
 * 内置目录 / 扫描 / 宏三类条目共用同一结构。
 */
data class Entry(
    val id: String,
    val wheel: WheelSide,
    val kind: EntryKind,
    val label: String,
    val appName: String = "",
    val packageName: String? = null,
    val icon: String? = null,
    val status: EntryStatus = EntryStatus.UNKNOWN,
    val marker: String? = null,
    val fallback: String? = null,
    val launch: LaunchSpec? = null,
    val fallbacks: List<LaunchSpec> = emptyList(),
    val shortcutRef: ShortcutRef? = null,
    val verification: Verification? = null,
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
    val lastUsedAt: Long = 0L,
    val useCount: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    /** 是否具备任一可尝试的启动路径（launch / fallbacks / 快捷方式模板）。 */
    val hasAnyLaunchPath: Boolean
        get() = launch != null || fallbacks.isNotEmpty() || shortcutRef != null || kind == EntryKind.MACRO
}

/**
 * 用户覆盖（design.md §4）：重新扫描不得覆盖用户调整。
 * 字段为 null 表示该维度未覆盖，沿用条目自身值。
 */
data class EntryOverride(
    val entryId: String,
    val enabled: Boolean? = null,
    val wheel: WheelSide? = null,
    val sortOrder: Int? = null,
    val updatedAt: Long = 0L,
)

/** 最近使用记录：仅启动成功后写入（quick-code-launch 规格）。 */
data class UsageRecord(
    val entryId: String,
    val lastUsedAt: Long,
    val useCount: Int = 0,
)

/** 宏：步骤序列 + 名称，仅存本地 Room。 */
data class Macro(
    val id: String,
    val name: String,
    val steps: List<MacroStep> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)
