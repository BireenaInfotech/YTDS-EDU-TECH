package com.ytdsedutech.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFB2C5FF),
    onPrimary = Color(0xFF112759),
    primaryContainer = Color(0xFF294481),
    onPrimaryContainer = Color(0xFFE5ECFF),
    background = Color(0xFF10192E),
    onBackground = Color(0xFFF0F3FC),
    surface = Color(0xFF18233B),
    onSurface = Color(0xFFF0F3FC),
    surfaceVariant = Color(0xFF26334F),
    onSurfaceVariant = Color(0xFFC1CBE1),
    surfaceContainer = Color(0xFF1E2B46),
    surfaceContainerHigh = Color(0xFF283653),
    outline = Color(0xFF8695B3),
    outlineVariant = Color(0xFF3C4C69),
    error = Color(0xFFFFB4AB)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF244CC5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FF),
    onPrimaryContainer = Color(0xFF102B78),
    background = Color(0xFFF1F5FF),
    onBackground = Color(0xFF17264A),
    surface = Color.White,
    onSurface = Color(0xFF17264A),
    surfaceVariant = Color(0xFFE8EEFC),
    onSurfaceVariant = Color(0xFF4A5C7E),
    surfaceContainer = Color(0xFFE4ECFF),
    surfaceContainerHigh = Color(0xFFDBE5FB),
    outline = Color(0xFF627496),
    outlineVariant = Color(0xFFD1DCF2),
    error = Color(0xFFB3261E)
)

@Composable
fun YTDSEDUTECHTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        content = content
    )
}
