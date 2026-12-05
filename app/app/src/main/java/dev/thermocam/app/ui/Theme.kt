package dev.thermocam.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Ink = Color(0xFF0B0D12)
val Panel = Color(0xFF141821)
val Card = Color(0xFF1C2230)
val Accent = Color(0xFFFF8A4C)
val Hot = Color(0xFFFF5D5D)
val Cold = Color(0xFF4CC9FF)
val Good = Color(0xFF4ADE80)
val Muted = Color(0xFF98A1B3)

@Composable
fun ThermoTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Accent, onPrimary = Color(0xFF2A1000), primaryContainer = Color(0xFF4A2410), onPrimaryContainer = Color(0xFFFFDBC8),
        secondary = Cold, secondaryContainer = Color(0xFF4A2410), onSecondaryContainer = Color(0xFFFFDBC8),
        background = Ink, surface = Panel, surfaceVariant = Card, onSurface = Color(0xFFE8ECF4), onBackground = Color(0xFFE8ECF4),
        onSurfaceVariant = Muted, outline = Color(0xFF333B4D), surfaceContainer = Panel, surfaceContainerHigh = Card,
        surfaceContainerHighest = Card, surfaceContainerLow = Panel, error = Hot,
    ),
    content = content,
)
