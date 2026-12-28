package com.saoma.quickwheel.ui.wheel

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.saoma.quickwheel.data.model.Entry
import com.saoma.quickwheel.data.model.EntryKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 应用图标内存缓存（按包名），IO 线程加载一次后复用。 */
object AppIconCache {
    private val cache = HashMap<String, ImageBitmap?>()

    fun peek(packageName: String?): ImageBitmap? = if (packageName == null) null else cache[packageName]

    fun load(context: Context, packageName: String): ImageBitmap? {
        cache[packageName]?.let { return it }
        val bitmap = runCatching {
            val drawable = context.applicationContext.packageManager.getApplicationIcon(packageName)
            drawable.toBitmap(96, 96, Bitmap.Config.ARGB_8888).asImageBitmap()
        }.getOrNull()
        cache[packageName] = bitmap
        return bitmap
    }

    fun clear() = cache.clear()
}

/**
 * 条目图标：宏条目 / 显式 emoji 用文字图标；其余按包名加载应用图标（失败时回退首字）。
 * [size] 为外框边长。
 */
@Composable
fun EntryIcon(
    entry: Entry,
    size: Dp,
    modifier: Modifier = Modifier,
    textSize: TextUnit = (size.value * 0.42f).sp,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val useTextIcon = entry.kind == EntryKind.MACRO || (entry.icon != null && entry.icon.length <= 3 && entry.icon != "app")
    var bitmap by remember(entry.packageName, entry.icon) { mutableStateOf(AppIconCache.peek(entry.packageName)) }

    LaunchedEffect(entry.packageName, useTextIcon) {
        if (!useTextIcon && entry.packageName != null && bitmap == null) {
            bitmap = withContext(Dispatchers.IO) { AppIconCache.load(context, entry.packageName) }
        }
    }

    val glyph = remember(entry) {
        when {
            useTextIcon && !entry.icon.isNullOrBlank() && entry.icon != "app" -> entry.icon
            entry.appName.isNotBlank() -> entry.appName.take(1)
            entry.label.isNotBlank() -> entry.label.take(1)
            else -> "码"
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (useTextIcon) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (!useTextIcon && bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = entry.label,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                text = glyph,
                color = if (useTextIcon) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = textSize,
                fontWeight = FontWeight.Black,
                maxLines = 1,
            )
        }
    }
}
