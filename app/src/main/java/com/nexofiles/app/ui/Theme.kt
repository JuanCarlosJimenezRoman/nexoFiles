package com.nexofiles.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF0D6754), onPrimary = Color.White, primaryContainer = Color(0xFFD0F3E2),
    onPrimaryContainer = Color(0xFF00382D), secondary = Color(0xFF4F645B), secondaryContainer = Color(0xFFE1ECE6),
    background = Color(0xFFF4F7F5), surface = Color(0xFFFBFDFB), onSurface = Color(0xFF18231F),
    surfaceVariant = Color(0xFFE4EBE6), onSurfaceVariant = Color(0xFF52625A), outline = Color(0xFF8B9C93),
    outlineVariant = Color(0xFFDCE5DF), tertiary = Color(0xFF996118)
)
private val Dark = darkColorScheme(
    primary = Color(0xFF83D8B9), onPrimary = Color(0xFF00382D), primaryContainer = Color(0xFF174E40),
    onPrimaryContainer = Color(0xFFD0F3E2), secondary = Color(0xFFA9C7B7), secondaryContainer = Color(0xFF2B3D34),
    background = Color(0xFF101916), surface = Color(0xFF17211C), onSurface = Color(0xFFE4EEE8),
    surfaceVariant = Color(0xFF293A31), onSurfaceVariant = Color(0xFFB4C7BA), outline = Color(0xFF819589),
    outlineVariant = Color(0xFF35483D), tertiary = Color(0xFFFFC476)
)
@Composable
fun NexoTheme(mode: String, accent: Int = 0, content: @Composable () -> Unit) {
    val dark = when (mode) { "Oscuro" -> true; "Claro" -> false; else -> isSystemInDarkTheme() }
    val palettes = listOf(Color(0xFF0D6754), Color(0xFF315DA8), Color(0xFF8250A4), Color(0xFFB34E48), Color(0xFF9A5A17), Color(0xFF426B86))
    val seed = palettes[accent.coerceIn(0, palettes.lastIndex)]
    val scheme = (if (dark) Dark else Light).copy(primary = seed, primaryContainer = if (dark) seed.copy(red = seed.red * .48f, green = seed.green * .48f, blue = seed.blue * .48f) else seed.copy(red = .80f + seed.red * .15f, green = .80f + seed.green * .15f, blue = .80f + seed.blue * .15f))
    MaterialTheme(colorScheme = scheme, content = content)
}
