package com.saoma.quickwheel.a11y

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** 无障碍服务开启状态检测与设置页跳转（任务 7.2）。 */
object AccessibilityState {

    fun componentName(context: Context): ComponentName =
        ComponentName(context.applicationContext, SaoMaAccessibilityService::class.java)

    fun isServiceEnabled(context: Context): Boolean {
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull() ?: return false
        if (enabled.isBlank()) return false
        val cn = componentName(context)
        val flat = cn.flattenToString()
        val short = cn.flattenToShortString()
        return enabled.split(':').any { it.equals(flat, ignoreCase = true) || it.equals(short, ignoreCase = true) }
    }

    fun openSettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
