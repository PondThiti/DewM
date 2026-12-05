package com.nomedesu.minidew.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Black & Mint ("ดำมิ้น") Palette for MiniDew
val ObsidianBg = Color(0xFF0B0F12)
val ObsidianSurface = Color(0xFF12191E)
val ObsidianCard = Color(0xFF182228)
val ObsidianBorder = Color(0xFF26383E)

val MintNeon = Color(0xFF4FFFB0)
val MintPrimary = Color(0xFF2EE59D)
val MintSoft = Color(0xFF98FFD4)
val MintContainer = Color(0xFF11382B)

val ConsoleText = Color(0xFFDDEEE6)
val ConsoleTrace = Color(0xFF7D9A90)
val ConsoleWarn = Color(0xFFFFD166)
val ConsoleError = Color(0xFFFF6B6B)

private val MiniDewColorScheme = darkColorScheme(
    primary = MintNeon,
    onPrimary = ObsidianBg,
    primaryContainer = MintContainer,
    onPrimaryContainer = MintSoft,
    secondary = MintPrimary,
    onSecondary = ObsidianBg,
    background = ObsidianBg,
    onBackground = ConsoleText,
    surface = ObsidianSurface,
    onSurface = ConsoleText,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = ConsoleTrace,
    outline = ObsidianBorder,
    error = ConsoleError,
    onError = ObsidianBg
)

@Composable
fun MiniDewTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MiniDewColorScheme,
        content = content
    )
}
