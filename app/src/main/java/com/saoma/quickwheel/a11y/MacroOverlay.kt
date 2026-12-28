package com.saoma.quickwheel.a11y

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 悬浮控制条（任务 7.3 / 7.6）：TYPE_ACCESSIBILITY_OVERLAY，不抢焦点、不挡目标操作区。
 * - 录制条：● 录制中 · N 步　[结束] [取消]；
 * - 回放条：正在执行 / 失败提示　[停止]。
 * 全部在主线程调用（服务事件与回放协程均在 Main）。
 *
 * Android 11+ 上 TYPE_ACCESSIBILITY_OVERLAY 需要带无障碍窗口 token：
 * 首选 createWindowContext(TYPE_ACCESSIBILITY_OVERLAY) 的 WindowManager，失败再退回
 * AccessibilityService.getSystemService(WINDOW_SERVICE)（自带服务 token）；
 * 若系统仍拒绝（部分 ROM 行为），且用户已授予「显示在其他应用上层」，则退回 TYPE_APPLICATION_OVERLAY。
 */
class MacroOverlay(private val service: AccessibilityService) {

    private class Target(val label: String, val wm: WindowManager, val type: Int)

    // 无障碍服务不是视觉 Context：必须显式指定 Display.DEFAULT_DISPLAY，
    // 否则 createWindowContext(type, options) 内部 getDisplayId() 会抛 UnsupportedOperationException。
    private val windowContext: Context? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            val dm = service.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val display = dm.getDisplay(Display.DEFAULT_DISPLAY)
                ?: throw IllegalStateException("no default display")
            val ctx = service.createWindowContext(
                display,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                null,
            )
            Log.d("SaoMaWheel", "createWindowContext ok: ${ctx.javaClass.name}")
            ctx
        } catch (e: Exception) {
            Log.w("SaoMaWheel", "createWindowContext failed: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    } else {
        null
    }

    private val uiContext: Context = windowContext ?: service
    private val density = uiContext.resources.displayMetrics.density

    // 每次添加窗口时按需取 WindowManager：AccessibilityService 的默认 token 在服务刚连接时可能尚未就绪
    private fun freshTargets(): List<Target> {
        val list = ArrayList<Target>(3)
        windowContext?.let { ctx ->
            runCatching { ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager }.getOrNull()?.let {
                list.add(Target("windowContext", it, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY))
            }
        }
        runCatching { service.getSystemService(Context.WINDOW_SERVICE) as WindowManager }.getOrNull()?.let {
            list.add(Target("service", it, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY))
        }
        if (runCatching { Settings.canDrawOverlays(service) }.getOrDefault(false)) {
            runCatching { service.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager }.getOrNull()?.let {
                list.add(Target("appOverlay", it, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY))
            }
        }
        return list
    }

    private var recordBar: View? = null
    private var recordTarget: Target? = null
    private var recordText: TextView? = null
    private var playBar: View? = null
    private var playTarget: Target? = null
    private var playText: TextView? = null

    private fun dp(v: Int): Int = (v * density).toInt()

    private fun paramsFor(type: Int): WindowManager.LayoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        type,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        y = dp(64)
    }

    private fun pillBackground(): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(22).toFloat()
        setColor(Color.argb(232, 16, 24, 40))
        setStroke(dp(1), Color.argb(90, 255, 255, 255))
    }

    private fun actionButton(label: String, color: Int, onClick: () -> Unit): TextView =
        TextView(uiContext).apply {
            text = label
            textSize = 14f
            setTextColor(color)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { onClick() }
        }

    private fun label(text: String, color: Int = Color.WHITE): TextView =
        TextView(uiContext).apply {
            this.text = text
            textSize = 13f
            setTextColor(color)
            setPadding(dp(14), dp(8), dp(8), dp(8))
            maxLines = 1
        }

    private fun addBar(view: View, tag: String): Target? {
        val targets = freshTargets()
        for (t in targets) {
            try {
                t.wm.addView(view, paramsFor(t.type))
                Log.d("SaoMaWheel", "overlay $tag added via ${t.label} type=${t.type}")
                return t
            } catch (e: Exception) {
                Log.w("SaoMaWheel", "overlay $tag failed via ${t.label}: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        Log.w("SaoMaWheel", "overlay $tag: all targets failed (targets=${targets.size})")
        return null
    }

    fun showRecording(onStop: () -> Unit, onCancel: () -> Unit) {
        hideRecording()
        val row = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBackground()
            elevation = dp(6).toFloat()
            addView(label("● 录制中 · 0 步", Color.parseColor("#FFB4A2")).also { recordText = it })
            addView(actionButton("结束", Color.parseColor("#FF5A1F"), onStop))
            addView(actionButton("取消", Color.parseColor("#C9D2E3"), onCancel))
        }
        val t = addBar(row, "showRecording")
        if (t != null) {
            recordBar = row
            recordTarget = t
        }
    }

    fun updateRecordingCount(count: Int) {
        recordText?.text = "● 录制中 · ${count} 步"
    }

    fun hideRecording() {
        val v = recordBar
        val t = recordTarget
        if (v != null && t != null) runCatching { t.wm.removeView(v) }
        recordBar = null
        recordTarget = null
        recordText = null
    }

    fun showPlaying(text: String, onStop: () -> Unit) {
        hidePlaying()
        val row = LinearLayout(uiContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBackground()
            elevation = dp(6).toFloat()
            addView(label(text).also { playText = it })
            addView(actionButton("停止", Color.parseColor("#FF5A1F"), onStop))
        }
        val t = addBar(row, "showPlaying")
        if (t != null) {
            playBar = row
            playTarget = t
        }
    }

    fun updatePlaying(text: String) {
        playText?.text = text
    }

    fun hidePlaying() {
        val v = playBar
        val t = playTarget
        if (v != null && t != null) runCatching { t.wm.removeView(v) }
        playBar = null
        playTarget = null
        playText = null
    }

    fun hideAll() {
        hideRecording()
        hidePlaying()
    }
}
