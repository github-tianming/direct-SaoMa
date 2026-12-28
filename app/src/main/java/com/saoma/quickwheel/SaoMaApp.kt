package com.saoma.quickwheel

import android.app.Application
import com.saoma.quickwheel.a11y.MacroSession
import com.saoma.quickwheel.a11y.PlaybackResult
import com.saoma.quickwheel.a11y.SaoMaAccessibilityService
import com.saoma.quickwheel.data.catalog.CatalogLoader
import com.saoma.quickwheel.data.db.SaoMaDatabase
import com.saoma.quickwheel.data.repo.EntryRepository
import com.saoma.quickwheel.data.repo.PackageManagerAvailability
import com.saoma.quickwheel.data.settings.UserSettings
import com.saoma.quickwheel.launch.AndroidLaunchExecutor
import com.saoma.quickwheel.launch.LaunchDispatcher
import com.saoma.quickwheel.scanner.LauncherAppsChangeWatcher
import com.saoma.quickwheel.scanner.LauncherAppsGateway
import com.saoma.quickwheel.scanner.ShortcutScanCoordinator
import com.saoma.quickwheel.scanner.ShortcutScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 应用入口：轻量手工依赖（无 DI 框架）。
 * 启动流程：加载内置目录（assets/catalog.json，真机验证过的 INTENT / DEEPLINK 模板）幂等写入 Room；
 * 随后在 IO 线程做一次快捷方式扫描（普通模式自动跳过），并注册包变动监听（防抖 1s 增量刷新）。
 */
class SaoMaApp : Application() {

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settings: UserSettings by lazy { UserSettings(this) }

    val database: SaoMaDatabase by lazy { SaoMaDatabase.get(this) }

    val repository: EntryRepository by lazy {
        EntryRepository(database, PackageManagerAvailability(this))
    }

    val launcherGateway: LauncherAppsGateway by lazy { LauncherAppsGateway(this) }

    val scanCoordinator: ShortcutScanCoordinator by lazy {
        ShortcutScanCoordinator(
            repository = repository,
            scanner = ShortcutScanner(launcherGateway),
            scope = appScope,
        )
    }

    val launchDispatcher: LaunchDispatcher by lazy {
        LaunchDispatcher(
            executor = AndroidLaunchExecutor(
                context = this,
                accessibilityReady = { SaoMaAccessibilityService.isConnected() },
                startMacroAction = { macroId ->
                    val svc = SaoMaAccessibilityService.instance
                    if (svc == null) {
                        false
                    } else {
                        appScope.launch {
                            val macro = repository.getMacro(macroId)
                            if (macro == null || !svc.startPlayback(macro)) {
                                MacroSession.onPlaybackFinished(PlaybackResult(false, message = "找不到宏数据，请重新录制"))
                            }
                        }
                        true
                    }
                },
            ),
            hasShortcutHostPermission = { runCatching { launcherGateway.hasShortcutHostPermission() }.getOrDefault(false) },
            onLaunched = { entry -> repository.recordUsage(entry.id) },
            findMacro = { macroId -> repository.getMacro(macroId) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            runCatching {
                val catalog = CatalogLoader.loadFromAssets(this@SaoMaApp)
                repository.seedBuiltin(catalog)
            }
            runCatching { scanCoordinator.refreshNow() }
        }
        runCatching { scanCoordinator.startWatching(LauncherAppsChangeWatcher(this)) }
    }
}
