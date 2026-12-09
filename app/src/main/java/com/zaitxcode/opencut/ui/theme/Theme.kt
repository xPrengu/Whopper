package com.zaitxcode.opencut.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val WhopperColors = darkColorScheme(
    primary = Color(0xFF233490),
    onPrimary = Color.White,
    secondary = Color(0xFF00B060),
    onSecondary = Color(0xFF071A12),
    tertiary = Color(0xFF6F8CFF),
    background = Color(0xFF11151D),
    onBackground = Color(0xFFF4F6FA),
    surface = Color(0xFF202733),
    onSurface = Color(0xFFF4F6FA),
    surfaceVariant = Color(0xFF2A3443),
    onSurfaceVariant = Color(0xFFADB8C8),
    outline = Color(0xFF465265),
    error = Color(0xFFFF6B6B),
)

/** Whopper's dark editing workspace with indigo navigation and green actions. */
@Composable
fun OpenCutTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WhopperColors,
        typography = Typography(),
        content = content,
    )
}
