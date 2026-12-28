package com.saoma.quickwheel.launch

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import com.saoma.quickwheel.data.model.LaunchSpec

/**
 * [LaunchExecutor] 的真机实现：显式 Intent / DEEPLINK / LauncherApps.startShortcut / 应用首页 / 宏回放。
 * 宏回放能力通过构造参数注入（macros 在 7.x 接入 [startMacroAction] / [accessibilityReady]）。
 */
class AndroidLaunchExecutor(
    context: Context,
    private val accessibilityReady: () -> Boolean = { false },
    private val startMacroAction: (String) -> Boolean = { false },
) : LaunchExecutor {

    private val appContext = context.applicationContext
    private val pm: PackageManager = appContext.packageManager

    override fun isInstalled(packageName: String): Boolean = try {
        pm.getApplicationInfo(packageName, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    override fun startExplicit(spec: LaunchSpec.Intent): Boolean {
        val intent = Intent()
        var hasTarget = false
        if (!spec.action.isNullOrBlank()) {
            intent.action = spec.action
            hasTarget = true
        }
        if (!spec.component.isNullOrBlank()) {
            val cn = ComponentName.unflattenFromString(spec.component) ?: return false
            intent.component = cn
            hasTarget = true
        }
        if (!hasTarget) return false
        spec.extras.forEach { (key, value) -> intent.putExtra(key, value) }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        spec.flags.forEach { name -> flagByName(name)?.let { intent.addFlags(it) } }
        appContext.startActivity(intent)
        return true
    }

    override fun startDeepLink(spec: LaunchSpec.DeepLink): Boolean {
        val uri = runCatching { Uri.parse(spec.uri) }.getOrNull() ?: return false
        val intent = Intent(Intent.ACTION_VIEW, uri)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!spec.component.isNullOrBlank()) {
            val cn = ComponentName.unflattenFromString(spec.component) ?: return false
            intent.component = cn
        } else if (!spec.packageName.isNullOrBlank()) {
            intent.setPackage(spec.packageName)
        }
        if (intent.resolveActivity(pm) == null) return false
        appContext.startActivity(intent)
        return true
    }

    override fun startShortcut(packageName: String, shortcutId: String): Boolean {
        val launcher = appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps ?: return false
        if (!launcher.hasShortcutHostPermission()) return false
        val user = Process.myUserHandle()
        val query = LauncherApps.ShortcutQuery().apply {
            setPackage(packageName)
            setShortcutIds(listOf(shortcutId))
            setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                    or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                    or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
            )
        }
        val exists = launcher.getShortcuts(query, user)?.any { it.id == shortcutId } == true
        if (!exists) return false
        launcher.startShortcut(packageName, shortcutId, null, null, user)
        return true
    }

    override fun openAppHome(packageName: String): Boolean {
        val intent = pm.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
        return true
    }

    override fun isAccessibilityReady(): Boolean = runCatching { accessibilityReady() }.getOrDefault(false)

    override fun startMacro(macroId: String): Boolean = runCatching { startMacroAction(macroId) }.getOrDefault(false)

    private fun flagByName(name: String): Int? = when (name) {
        "FLAG_ACTIVITY_NEW_TASK" -> Intent.FLAG_ACTIVITY_NEW_TASK
        "FLAG_ACTIVITY_CLEAR_TOP" -> Intent.FLAG_ACTIVITY_CLEAR_TOP
        "FLAG_ACTIVITY_SINGLE_TOP" -> Intent.FLAG_ACTIVITY_SINGLE_TOP
        "FLAG_ACTIVITY_CLEAR_TASK" -> Intent.FLAG_ACTIVITY_CLEAR_TASK
        "FLAG_ACTIVITY_RESET_TASK_IF_NEEDED" -> Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        "FLAG_ACTIVITY_BROUGHT_TO_FRONT" -> Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT
        "FLAG_ACTIVITY_REORDER_TO_FRONT" -> Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        "FLAG_ACTIVITY_NO_HISTORY" -> Intent.FLAG_ACTIVITY_NO_HISTORY
        else -> null
    }
}
