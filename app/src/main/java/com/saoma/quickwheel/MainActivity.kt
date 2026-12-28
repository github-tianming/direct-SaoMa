package com.saoma.quickwheel

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.saoma.quickwheel.ui.SaoMaRoot
import com.saoma.quickwheel.ui.theme.SaoMaTheme

/**
 * 单 Activity 入口：edge-to-edge + Compose。
 * 主界面为左右双半轮盘（[com.saoma.quickwheel.ui.wheel.WheelScreen]），路由与依赖装配见 [SaoMaRoot]。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as SaoMaApp
        setContent {
            SaoMaTheme {
                SaoMaRoot(app)
            }
        }
    }
}
