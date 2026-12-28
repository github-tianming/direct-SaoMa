package com.saoma.quickwheel.launch

import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.Macro

/** 一次启动的结果。 */
sealed interface LaunchOutcome {
    /** 目标页面启动成功（launch / fallback / 宏回放），已计入最近使用。 */
    data class Launched(val entryId: String, val via: LaunchSpec) : LaunchOutcome

    /** 所有直达方式失败后打开了目标应用首页（降级成功，不计入最近使用）。 */
    data class DegradedToAppHome(val entryId: String, val packageName: String) : LaunchOutcome

    data class Failed(
        val entryId: String,
        val reason: LaunchFailureReason,
        val message: String,
    ) : LaunchOutcome
}

enum class LaunchFailureReason {
    DISABLED,
    NOT_INSTALLED,
    NO_ACCESSIBILITY,
    MACRO_NOT_FOUND,
    ALL_FAILED,
}

/** 启动执行器：把具体 Android 动作抽象出来便于单测（真机实现见 [AndroidLaunchExecutor]）。 */
interface LaunchExecutor {
    fun isInstalled(packageName: String): Boolean
    fun startExplicit(spec: LaunchSpec.Intent): Boolean
    fun startDeepLink(spec: LaunchSpec.DeepLink): Boolean
    fun startShortcut(packageName: String, shortcutId: String): Boolean
    fun openAppHome(packageName: String): Boolean
    fun isAccessibilityReady(): Boolean
    fun startMacro(macroId: String): Boolean
}

/**
 * 统一启动链路（任务 6.1 / 6.2）：
 * - 先校验已启用、目标已安装（宏条目除外，宏的包名可空）；
 * - 宏条目：检查宏存在 + 无障碍服务已开启 → 回放；
 * - 其他条目：按 entry.launch → fallbacks 逐级尝试（SHORTCUT 仅在 hasShortcutHostPermission() 为 true 时尝试）；
 *   单次异常（含 SecurityException：组件未导出）只算失败，不崩溃；
 * - 全部直达方式失败 → 打开目标应用首页（[LaunchOutcome.DegradedToAppHome]，不计最近使用）；
 * - 没有任何可执行路径（如普通模式下的 SHORTCUT_ONLY 模板条目）→ 不发起注定被拒的 Intent，直接提示录制宏；
 * - 仅 [LaunchOutcome.Launched] 触发 onLaunched（写 lastUsedAt / useCount）。
 */
class LaunchDispatcher(
    private val executor: LaunchExecutor,
    private val hasShortcutHostPermission: () -> Boolean = { false },
    private val onLaunched: suspend (Entry) -> Unit = {},
    private val findMacro: suspend (String) -> Macro? = { null },
) {

    suspend fun launch(entry: Entry): LaunchOutcome {
        if (!entry.enabled) {
            return LaunchOutcome.Failed(entry.id, LaunchFailureReason.DISABLED, "「${entry.label}」已禁用")
        }
        val pkg = entry.packageName?.takeIf { it.isNotBlank() }
        val primary = entry.launch
        val isMacroEntry = primary is LaunchSpec.MacroRef || entry.kind == com.saoma.quickwheel.data.model.EntryKind.MACRO
        if (!isMacroEntry && pkg != null && !safeBool { executor.isInstalled(pkg) }) {
            val appName = entry.appName.ifBlank { entry.label }
            return LaunchOutcome.Failed(entry.id, LaunchFailureReason.NOT_INSTALLED, "未安装$appName")
        }

        if (primary is LaunchSpec.MacroRef) return launchMacro(entry, primary.macroId)

        val attempts = buildList {
            primary?.let { add(it) }
            addAll(entry.fallbacks)
        }

        if (attempts.isEmpty()) {
            return LaunchOutcome.Failed(
                entry.id,
                LaunchFailureReason.ALL_FAILED,
                if (entry.shortcutRef != null || entry.marker == "SHORTCUT_ONLY") {
                    "该入口需在默认桌面模式下使用快捷方式，或用「新建自定义 + 录制宏」补齐"
                } else {
                    "该入口尚无可用启动方式，可用「新建自定义 + 录制宏」补齐"
                },
            )
        }

        var anyAttempted = false
        for (spec in attempts) {
            if (spec is LaunchSpec.MacroRef) return launchMacro(entry, spec.macroId)
            if (spec is LaunchSpec.Shortcut && !safeBool { hasShortcutHostPermission() }) continue
            anyAttempted = true
            val ok = try {
                when (spec) {
                    is LaunchSpec.Intent -> executor.startExplicit(spec)
                    is LaunchSpec.DeepLink -> executor.startDeepLink(spec)
                    is LaunchSpec.Shortcut -> {
                        val targetPkg = spec.packageName ?: pkg
                        targetPkg != null && executor.startShortcut(targetPkg, spec.shortcutId)
                    }
                    is LaunchSpec.MacroRef -> false
                }
            } catch (e: SecurityException) {
                false
            } catch (e: Exception) {
                false
            }
            if (ok) {
                recordSafely(entry)
                return LaunchOutcome.Launched(entry.id, spec)
            }
        }

        // 逐级降级最后一步：打开目标应用首页（降级成功不计最近使用）
        if (anyAttempted && pkg != null && safeBool { executor.openAppHome(pkg) }) {
            return LaunchOutcome.DegradedToAppHome(entry.id, pkg)
        }

        return LaunchOutcome.Failed(
            entry.id,
            LaunchFailureReason.ALL_FAILED,
            "启动失败，可用「新建自定义 + 录制宏」补齐",
        )
    }

    private suspend fun launchMacro(entry: Entry, macroId: String): LaunchOutcome {
        val macro = runCatching { findMacro(macroId) }.getOrNull()
            ?: return LaunchOutcome.Failed(entry.id, LaunchFailureReason.MACRO_NOT_FOUND, "找不到宏数据，请重新录制")
        if (!safeBool { executor.isAccessibilityReady() }) {
            return LaunchOutcome.Failed(entry.id, LaunchFailureReason.NO_ACCESSIBILITY, "无障碍服务未开启，无法回放宏")
        }
        val ok = safeBool { executor.startMacro(macro.id) }
        return if (ok) {
            recordSafely(entry)
            LaunchOutcome.Launched(entry.id, LaunchSpec.MacroRef(macro.id))
        } else {
            LaunchOutcome.Failed(entry.id, LaunchFailureReason.ALL_FAILED, "宏回放启动失败")
        }
    }

    private suspend fun recordSafely(entry: Entry) {
        runCatching { onLaunched(entry) }
    }

    private inline fun safeBool(block: () -> Boolean): Boolean = try {
        block()
    } catch (e: Exception) {
        false
    }
}
