package com.powerbeats.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = AccentAmber,
    onPrimary = SlateDark,
    primaryContainer = AccentAmberSubtle,
    onPrimaryContainer = AccentAmber,
    secondary = VideoTrackColor,
    onSecondary = SlateDark,
    tertiary = AudioTrackColor,
    background = SlateDark,
    surface = PanelBackground,
    surfaceVariant = PanelElevated,
    onSurface = TextPrimary,
    onSurfaceVariant = TextSecondary,
    outline = PanelBorder,
    error = ErrorRed
)

@Composable
fun PowerBeatsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        shapes = Shapes(small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp)),
        content = content
    )
}
