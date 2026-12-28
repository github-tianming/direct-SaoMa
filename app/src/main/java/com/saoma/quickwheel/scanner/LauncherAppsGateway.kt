package com.saoma.quickwheel.scanner

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Process

/**
 * [ShortcutGateway] 的真机实现：基于系统 LauncherApps。
 * 只有本应用为默认桌面（HOME role）时 hasShortcutHostPermission() 才为 true；
 * 普通模式下 getShortcuts 会抛 SecurityException: Caller can't access shortcut information，
 * 因此调用方应先看 [ShortcutScanner] 的模式判断。
 */
class LauncherAppsGateway(context: Context) : ShortcutGateway {

    private val appContext = context.applicationContext
    private val launcherApps: LauncherApps? =
        appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps

    override fun hasShortcutHostPermission(): Boolean = try {
        launcherApps?.hasShortcutHostPermission() == true
    } catch (e: Exception) {
        false
    }

    override fun launcherPackages(): List<LauncherPackage> {
        val launcher = launcherApps ?: return emptyList()
        val activities = launcher.getActivityList(null, Process.myUserHandle()) ?: return emptyList()
        val pm = appContext.packageManager
        return activities.mapNotNull { info ->
            val appInfo = info.applicationInfo ?: return@mapNotNull null
            val label = runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault("")
            LauncherPackage(packageName = appInfo.packageName, appLabel = label)
        }.distinctBy { it.packageName }
    }

    override fun shortcutsOf(packageName: String): List<RawShortcut> {
        val launcher = launcherApps ?: return emptyList()
        val query = LauncherApps.ShortcutQuery().apply {
            setPackage(packageName)
            setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                    or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                    or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
            )
        }
        val shortcuts = launcher.getShortcuts(query, Process.myUserHandle()) ?: return emptyList()
        val appLabel = runCatching {
            val appInfo = launcher.getApplicationInfo(packageName, 0, Process.myUserHandle())
            appInfo.loadLabel(appContext.packageManager).toString()
        }.getOrDefault("")
        return shortcuts.mapNotNull { info ->
            val shortcutId: String = info.id ?: return@mapNotNull null
            val intent: Intent? = info.intent
            RawShortcut(
                packageName = packageName,
                appLabel = appLabel,
                shortcutId = shortcutId,
                shortLabel = info.shortLabel?.toString() ?: "",
                longLabel = info.longLabel?.toString(),
                intentAction = intent?.action,
                intentComponent = intent?.component?.let { c -> "${c.packageName}/${c.className}" },
                intentExtras = stringExtras(intent),
            )
        }
    }

    private fun stringExtras(intent: Intent?): Map<String, String> {
        val extras = runCatching { intent?.extras }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (key in extras.keySet()) {
            val value = runCatching { extras.getString(key) }.getOrNull() ?: continue
            out[key] = value
        }
        return out
    }
}
