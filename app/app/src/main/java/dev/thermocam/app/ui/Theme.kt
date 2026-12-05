package dev.thermocam.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Ink = Color(0xFF090B10)
val Panel = Color(0xFF121620)
val Card = Color(0xFF1A202E)
val CardElevated = Color(0xFF232B3D)
val Hairline = Color(0xFF283044)
val Accent = Color(0xFFFF8A4C)
val Hot = Color(0xFFFF5A5F)
val Cold = Color(0xFF38BDF8)
val Good = Color(0xFF4ADE80)
val Muted = Color(0xFF8E99AD)
val DangerSurface = Color(0xFF3A181C)

@Composable
fun ThermoTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Accent, onPrimary = Color(0xFF2A1000), primaryContainer = Color(0xFF4A2410), onPrimaryContainer = Color(0xFFFFDBC8),
        secondary = Cold, secondaryContainer = Color(0xFF172D3D), onSecondaryContainer = Color(0xFFD0EFFF),
        background = Ink, surface = Panel, surfaceVariant = Card, onSurface = Color(0xFFE8ECF4), onBackground = Color(0xFFE8ECF4),
        onSurfaceVariant = Muted, outline = Hairline, outlineVariant = Color(0xFF1F2636), surfaceContainer = Panel, surfaceContainerHigh = Card,
        surfaceContainerHighest = CardElevated, surfaceContainerLow = Panel, error = Hot,
    ),
    content = content,
)
