package com.nexofiles.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

private val Light = lightColorScheme(
    onPrimary = Color.White, secondary = Color(0xFF5B5868), secondaryContainer = Color(0xFFE6E3EE), onSecondaryContainer = Color(0xFF1D1B26),
    background = Color(0xFFF5F4F8), surface = Color(0xFFFCFBFE), onSurface = Color(0xFF1B1922), onBackground = Color(0xFF1B1922),
    surfaceVariant = Color(0xFFE6E3EC), onSurfaceVariant = Color(0xFF494656), outline = Color(0xFF7A7688),
    outlineVariant = Color(0xFFD8D5E0), tertiary = Color(0xFF8A5410),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAF9FC), surfaceContainer = Color(0xFFF4F2F8),
    surfaceContainerHigh = Color(0xFFEEECF3), surfaceContainerHighest = Color(0xFFE6E3EC)
)
private val Dark = darkColorScheme(
    onPrimary = Color(0xFF1C1118), secondary = Color(0xFFC6C2D6), secondaryContainer = Color(0xFF34303F), onSecondaryContainer = Color(0xFFF1EFF7),
    background = Color(0xFF14121A), surface = Color(0xFF1C1A22), onSurface = Color(0xFFF4F2FA), onBackground = Color(0xFFF4F2FA),
    surfaceVariant = Color(0xFF302D3A), onSurfaceVariant = Color(0xFFD0CDDD), outline = Color(0xFF9793A6),
    outlineVariant = Color(0xFF3B3846), tertiary = Color(0xFFFFC476),
    surfaceContainerLowest = Color(0xFF100E15), surfaceContainerLow = Color(0xFF1C1A22), surfaceContainer = Color(0xFF211F29),
    surfaceContainerHigh = Color(0xFF282531), surfaceContainerHighest = Color(0xFF312E3B)
)

val ACCENTS = listOf("Verde", "Azul", "Violeta", "Rojo", "Ámbar", "Pizarra", "Rosa")
private val seeds = listOf(Color(0xFF0D6754), Color(0xFF315DA8), Color(0xFF8250A4), Color(0xFFB34E48), Color(0xFF9A5A17), Color(0xFF426B86), Color(0xFFC22A5C))
private val brightSeeds = seeds.map { lerp(it, Color.White, .48f) }.toMutableList().also { it[0] = Color(0xFF83D8B9); it[6] = Color(0xFFFF6B94) }

@Composable
fun isNexoDark(mode: String) = when (mode) { "Oscuro" -> true; "Claro" -> false; else -> isSystemInDarkTheme() }

@Composable
fun NexoTheme(mode: String, accent: Int = 6, content: @Composable () -> Unit) {
    val dark = isNexoDark(mode)
    val index = accent.coerceIn(0, seeds.lastIndex)
    val seed = seeds[index]
    val scheme = if (dark) Dark.copy(primary = brightSeeds[index], primaryContainer = lerp(seed, Color.Black, .45f), onPrimaryContainer = lerp(seed, Color.White, .85f))
        else Light.copy(primary = seed, primaryContainer = lerp(seed, Color.White, .82f), onPrimaryContainer = lerp(seed, Color.Black, .55f))
    MaterialTheme(colorScheme = scheme, content = content)
}
