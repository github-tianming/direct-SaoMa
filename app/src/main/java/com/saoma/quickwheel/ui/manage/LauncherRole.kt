package com.saoma.quickwheel.ui.manage

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

/**
 * 默认桌面（HOME role）高级模式入口（任务 3.5）：
 * - 只有用户明确确认「设为默认桌面（高级模式）」后才启用 LauncherHomeAlias 并申请 ROLE_HOME；
 * - 普通模式（默认）不启用 HOME alias、不申请 role，本应用保持为普通 App。
 */
object LauncherRole {

    /** Manifest 中的 activity-alias 全名（带 HOME / DEFAULT category）。 */
    const val HOME_ALIAS = "com.saoma.quickwheel.LauncherHomeAlias"

    private fun roleManager(context: Context): RoleManager? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { context.applicationContext.getSystemService(RoleManager::class.java) }.getOrNull()
        } else {
            null
        }

    fun isAvailable(context: Context): Boolean =
        roleManager(context)?.let { runCatching { it.isRoleAvailable(RoleManager.ROLE_HOME) }.getOrDefault(false) } ?: true

    fun isHeld(context: Context): Boolean = runCatching {
        roleManager(context)?.isRoleHeld(RoleManager.ROLE_HOME) ?: false
    }.getOrDefault(false)

    fun setHomeAliasEnabled(context: Context, enabled: Boolean) {
        val cn = ComponentName(context.packageName, HOME_ALIAS)
        val state = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        runCatching {
            context.applicationContext.packageManager.setComponentEnabledSetting(cn, state, PackageManager.DONT_KILL_APP)
        }
    }

    /** API 29+ 用 ROLE_HOME 申请弹窗；更低版本退回家设置页。 */
    fun requestIntent(context: Context): Intent? {
        val rm = roleManager(context)
        if (rm != null) {
            return runCatching { rm.createRequestRoleIntent(RoleManager.ROLE_HOME) }.getOrNull()
        }
        return Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
