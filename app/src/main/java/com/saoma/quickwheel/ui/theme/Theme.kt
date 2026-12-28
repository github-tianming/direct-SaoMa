package com.saoma.quickwheel.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 品牌色：深墨蓝底 + 暖白字 + 橙红强调（与 design.md §6 一致）。 */
val InkDeep = Color(0xFF0B1020)
val InkSurface = Color(0xFF1A2233)
val WarmWhite = Color(0xFFF5F7FA)
val AccentOrange = Color(0xFFFF5A1F)
val AccentOrangeDark = Color(0xFFD9430E)

private val DarkColors = darkColorScheme(
    primary = AccentOrange,
    onPrimary = Color.White,
    secondary = Color(0xFF6FA8FF),
    onSecondary = InkDeep,
    background = InkDeep,
    onBackground = WarmWhite,
    surface = InkSurface,
    onSurface = WarmWhite,
    surfaceVariant = Color(0xFF232D42),
    onSurfaceVariant = WarmWhite,
    outline = Color(0xFF3A4660)
)

private val LightColors = lightColorScheme(
    primary = AccentOrangeDark,
    onPrimary = Color.White,
    secondary = Color(0xFF2F6BD8),
    onSecondary = Color.White,
    background = WarmWhite,
    onBackground = InkDeep,
    surface = Color.White,
    onSurface = InkDeep,
    surfaceVariant = Color(0xFFE9EDF4),
    onSurfaceVariant = Color(0xFF3C465A),
    outline = Color(0xFFC3CBDA)
)

@Composable
fun SaoMaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
