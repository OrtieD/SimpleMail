package de.simplemail.tablet.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFF0A84FF)

fun parseColor(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Gray)

@Composable
fun SimpleMailTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) darkColorScheme(primary = Accent) else lightColorScheme(
        primary = Accent,
        surface = Color.White,
        surfaceContainerLow = Color(0xFFF4F5F7),
        onSurfaceVariant = Color(0xFF4A4D52),
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
