package com.saoma.quickwheel.scanner

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Handler
import android.os.Looper
import android.os.UserHandle

/**
 * 基于 LauncherApps.Callback 的包变动监听（任务 3.4）：
 * 监听安装 / 卸载 / 更新 / 快捷方式变更 / 可用性变化，统一回调给协调器（由协调器做 1s 防抖）。
 */
class LauncherAppsChangeWatcher(context: Context) : PackageChangeWatcher {

    private val appContext = context.applicationContext

    override fun watch(onChange: () -> Unit): AutoCloseable {
        val launcherApps = appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            ?: return AutoCloseable { }
        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String?, user: UserHandle?) = fire()
            override fun onPackageAdded(packageName: String?, user: UserHandle?) = fire()
            override fun onPackageChanged(packageName: String?, user: UserHandle?) = fire()
            override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = fire()
            override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = fire()
            override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) = fire()

            private fun fire() {
                onChange()
            }
        }
        launcherApps.registerCallback(callback, mainHandler)
        return AutoCloseable { runCatching { launcherApps.unregisterCallback(callback) } }
    }
}
