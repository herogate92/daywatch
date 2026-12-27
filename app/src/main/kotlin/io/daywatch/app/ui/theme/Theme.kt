package io.daywatch.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object DaywatchColors {
    val Bg = Color(0xFF0C0A09)
    val Surface = Color(0xFF151210)
    val SurfaceElevated = Color(0xFF1F1A17)
    val Border = Color(0x1FF7F3EE)
    val Cream = Color(0xFFF7F3EE)
    val Sub = Color(0xB3F7F3EE)
    val Faint = Color(0x75F7F3EE)
    val Peach = Color(0xFFF3B796)
    val Violet = Color(0xFF8E74FF)
    val Rose = Color(0xFFE85D8A)
    val Coral = Color(0xFFF65863)
    val Success = Color(0xFF70D6A3)

    val WaveGradient = Brush.horizontalGradient(
        listOf(Violet, Color(0xFFB47BFA), Rose, Peach)
    )
}

private val DarkColors = darkColorScheme(
    primary = DaywatchColors.Peach,
    onPrimary = DaywatchColors.Bg,
    secondary = DaywatchColors.Violet,
    onSecondary = DaywatchColors.Cream,
    tertiary = DaywatchColors.Coral,
    background = DaywatchColors.Bg,
    onBackground = DaywatchColors.Cream,
    surface = DaywatchColors.Surface,
    onSurface = DaywatchColors.Cream,
    surfaceVariant = DaywatchColors.SurfaceElevated,
    onSurfaceVariant = DaywatchColors.Sub,
    outline = DaywatchColors.Border
)

@Composable
fun DaywatchTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
