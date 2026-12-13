package dev.vesper.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Brand scheme from the design doc (section 6.2): deep night navy
// surfaces with the warm "evening star" accent. Dynamic Color via
// Material You is planned for a later version (F-roadmap).
private val NightColors = darkColorScheme(
    primary = Color(0xFFE9B368),
    onPrimary = Color(0xFF23170A),
    secondary = Color(0xFF7EA6E8),
    onSecondary = Color(0xFF0C1526),
    background = Color(0xFF0F172A),
    onBackground = Color(0xFFE8ECF6),
    surface = Color(0xFF131C30),
    onSurface = Color(0xFFE8ECF6),
    surfaceVariant = Color(0xFF182440),
    onSurfaceVariant = Color(0xFF93A1BF),
    outline = Color(0xFF33425F),
    error = Color(0xFFE8A0A0),
)

@Composable
fun VesperTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = NightColors, content = content)
