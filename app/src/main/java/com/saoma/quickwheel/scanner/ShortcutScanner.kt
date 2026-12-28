package com.saoma.quickwheel.scanner

import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import com.saoma.quickwheel.data.model.EntryStatus
import com.saoma.quickwheel.data.model.LaunchSpec
import com.saoma.quickwheel.data.model.ShortcutRef

/** 有桌面入口的包。 */
data class LauncherPackage(
    val packageName: String,
    val appLabel: String = "",
)

/** 一条系统长按快捷方式的原始数据（由 [ShortcutGateway] 读出）。 */
data class RawShortcut(
    val packageName: String,
    val appLabel: String = "",
    val shortcutId: String,
    val shortLabel: String = "",
    val longLabel: String? = null,
    val intentAction: String? = null,
    val intentComponent: String? = null,
    val intentExtras: Map<String, String> = emptyMap(),
)

/** 可替换的系统快捷方式数据源：真机实现见 [LauncherAppsGateway]，单元测试用假实现。 */
interface ShortcutGateway {
    /** LauncherApps.hasShortcutHostPermission()：普通 App 为 false，默认桌面为 true。 */
    fun hasShortcutHostPermission(): Boolean

    /** 本机有桌面入口的包。 */
    fun launcherPackages(): List<LauncherPackage>

    /** 某包的动态 / 静态 / 已固定长按快捷方式；无权限时可能抛 SecurityException。 */
    fun shortcutsOf(packageName: String): List<RawShortcut>
}

enum class ScanMode {
    /** 具备快捷方式宿主权限（默认桌面高级模式）：执行了扫描。 */
    LAUNCHER,

    /** 普通模式（无宿主权限）：跳过扫描，降级为内置模板 + 自定义宏。 */
    NORMAL,
}

data class ScanResult(
    val mode: ScanMode,
    val entries: List<Entry> = emptyList(),
    val packagesScanned: Int = 0,
    val shortcutsSeen: Int = 0,
    val error: String? = null,
)

/** 快捷方式条目的稳定 id：packageName + "#" + shortcutId（与 EntryRules 去重键一致）。 */
fun shortcutEntryId(packageName: String, shortcutId: String): String = "$packageName#$shortcutId"

/**
 * 本机长按快捷方式扫描器（任务 3.1）：
 * 先查 hasShortcutHostPermission()；为 false（普通模式）直接返回 [ScanMode.NORMAL] 不调用 getShortcuts；
 * 为 true（默认桌面）时遍历有桌面入口的包读取快捷方式，按 [ShortcutClassifier] 归类并映射为 SCANNED 条目。
 * 任何 SecurityException 都不崩溃：权限中途失效按普通模式降级；单包其他异常只跳过该包并记录 error。
 */
class ShortcutScanner(
    private val gateway: ShortcutGateway,
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    fun scan(): ScanResult {
        val permitted = try {
            gateway.hasShortcutHostPermission()
        } catch (e: Exception) {
            false
        }
        if (!permitted) return ScanResult(mode = ScanMode.NORMAL)

        val packages = try {
            gateway.launcherPackages()
        } catch (e: SecurityException) {
            return ScanResult(mode = ScanMode.NORMAL, error = e.message)
        } catch (e: Exception) {
            return ScanResult(mode = ScanMode.LAUNCHER, error = e.message)
        }

        val entries = ArrayList<Entry>()
        val seenIds = HashSet<String>()
        var packagesScanned = 0
        var shortcutsSeen = 0
        var error: String? = null

        for (pkg in packages) {
            val shortcuts = try {
                gateway.shortcutsOf(pkg.packageName)
            } catch (e: SecurityException) {
                // 权限中途失效：不再重试，按普通模式降级
                return ScanResult(mode = ScanMode.NORMAL, entries = entries, packagesScanned = packagesScanned, shortcutsSeen = shortcutsSeen, error = e.message)
            } catch (e: Exception) {
                if (error == null) error = e.message
                continue
            }
            packagesScanned++
            for (raw in shortcuts) {
                if (raw.shortcutId.isBlank()) continue
                if (!seenIds.add(shortcutEntryId(raw.packageName, raw.shortcutId))) continue
                shortcutsSeen++
                entries += raw.toEntry(sortOrder = entries.size, timestamp = now(), appLabelFallback = pkg.appLabel)
            }
        }

        return ScanResult(
            mode = ScanMode.LAUNCHER,
            entries = entries,
            packagesScanned = packagesScanned,
            shortcutsSeen = shortcutsSeen,
            error = error,
        )
    }
}

/** 把系统快捷方式映射为 SCANNED 条目：启动指针为 LaunchSpec.Shortcut，快捷方式原文保存在 shortcutRef。 */
fun RawShortcut.toEntry(
    sortOrder: Int,
    timestamp: Long,
    appLabelFallback: String = "",
): Entry {
    val label = shortLabel.ifBlank { longLabel?.takeIf { it.isNotBlank() } ?: shortcutId }
    return Entry(
        id = shortcutEntryId(packageName, shortcutId),
        wheel = ShortcutClassifier.classify(shortLabel, longLabel, shortcutId),
        kind = EntryKind.SCANNED,
        label = label,
        appName = appLabel.ifBlank { appLabelFallback },
        packageName = packageName,
        icon = "app",
        status = EntryStatus.UNKNOWN,
        launch = LaunchSpec.Shortcut(packageName = packageName, shortcutId = shortcutId),
        shortcutRef = ShortcutRef(
            shortcutId = shortcutId,
            shortLabel = label,
            intentAction = intentAction,
            component = intentComponent,
            extras = intentExtras,
        ),
        sortOrder = sortOrder,
        createdAt = timestamp,
        updatedAt = timestamp,
    )
}
