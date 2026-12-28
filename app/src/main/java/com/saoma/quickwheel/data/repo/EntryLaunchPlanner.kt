package com.saoma.quickwheel.data.repo

import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryStatus
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.WheelSide

/** 条目在当前模式下的可启动能力（管理页徽标与兜底逻辑共用）。 */
enum class EntryCapability {
    /** 普通模式可直接启动：INTENT / DEEPLINK 内置模板，或具备宿主权限时的 SHORTCUT。 */
    DIRECT,

    /** 宏条目：启动即走无障碍回放。 */
    MACRO,

    /** 只有快捷方式模板 / 快捷方式启动指针，但当前不是默认桌面（普通模式需宏补齐）。 */
    SHORTCUT_ONLY,

    /** 既无直达参数也无可用快捷方式（MACRO_HINT / 未验证）：只能靠录制宏补齐。 */
    NEEDS_MACRO,
}

/** 从轮盘条目「一键新建自定义 + 录制宏」时预填的草稿（任务 3.7 的交接数据）。 */
data class MacroFallbackDraft(
    val sourceEntryId: String,
    val suggestedName: String,
    val wheel: WheelSide,
    val packageName: String?,
    val icon: String?,
)

/**
 * 普通模式兜底规划（任务 3.7）：
 * - 内置目录的 INTENT / DEEPLINK 条目 → DIRECT，可直接启动；
 * - 宏条目 → MACRO；
 * - SHORTCUT_ONLY（含扫描到的快捷方式条目在普通模式下）→ 提示用宏补齐；
 * - MACRO_HINT（微信乘车码、医保码等）→ NEEDS_MACRO。
 * 纯函数，便于单元测试（不依赖 Android / Room）。
 */
object EntryLaunchPlanner {

    const val MAX_NAME_LENGTH = 20

    /** 普通模式下可直接执行的启动路径：优先 launch，其次 fallbacks 中的 INTENT / DEEPLINK / 宏引用；否则 null。 */
    fun normalModeLaunch(entry: Entry): LaunchSpec? {
        val candidates = listOfNotNull(entry.launch) + entry.fallbacks
        return candidates.firstOrNull {
            it is LaunchSpec.Intent || it is LaunchSpec.DeepLink || it is LaunchSpec.MacroRef
        }
    }

    fun capabilityOf(entry: Entry, hasShortcutHostPermission: Boolean): EntryCapability {
        when (normalModeLaunch(entry)) {
            is LaunchSpec.MacroRef -> return EntryCapability.MACRO
            null -> Unit
            else -> return EntryCapability.DIRECT
        }
        val hasShortcutLaunch = entry.launch is LaunchSpec.Shortcut ||
            entry.fallbacks.any { it is LaunchSpec.Shortcut }
        if (hasShortcutLaunch && hasShortcutHostPermission) return EntryCapability.DIRECT

        val hasShortcutTemplate = hasShortcutLaunch ||
            entry.shortcutRef != null ||
            entry.status == EntryStatus.SHORTCUT_ONLY ||
            entry.marker == "SHORTCUT_ONLY"
        return if (hasShortcutTemplate) EntryCapability.SHORTCUT_ONLY else EntryCapability.NEEDS_MACRO
    }

    /** 该条目在当前模式下是否需要「录制宏补齐」。 */
    fun needsMacroFallback(entry: Entry, hasShortcutHostPermission: Boolean): Boolean =
        capabilityOf(entry, hasShortcutHostPermission).let {
            it == EntryCapability.SHORTCUT_ONLY || it == EntryCapability.NEEDS_MACRO
        }

    /** 生成「新建自定义」草稿：名称优先 应用名+能力名（如「云闪付扫一扫」），超长截断到 20 字；PENDING 默认放右轮盘。 */
    fun macroDraftFor(entry: Entry): MacroFallbackDraft {
        val app = entry.appName.trim()
        val label = entry.label.trim()
        val combined = when {
            app.isEmpty() -> label
            label.isEmpty() || label.startsWith(app) -> if (label.isEmpty()) app else label
            else -> app + label
        }
        val fallbackName = entry.id.ifBlank { "自定义入口" }
        val name = combined.ifBlank { fallbackName }.take(MAX_NAME_LENGTH)
        return MacroFallbackDraft(
            sourceEntryId = entry.id,
            suggestedName = name,
            wheel = if (entry.wheel == WheelSide.PENDING) WheelSide.RIGHT else entry.wheel,
            packageName = entry.packageName,
            icon = entry.icon,
        )
    }

    /** 批量输出能力（保持输入顺序）。 */
    fun planAll(entries: List<Entry>, hasShortcutHostPermission: Boolean): List<Pair<Entry, EntryCapability>> =
        entries.map { it to capabilityOf(it, hasShortcutHostPermission) }
}
