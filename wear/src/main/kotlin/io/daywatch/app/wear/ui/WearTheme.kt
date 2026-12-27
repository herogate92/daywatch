package io.daywatch.app.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme

object WearPalette {
    val Bg = Color(0xFF0C0A09)
    val Card = Color(0xFF1A1614)
    val Cream = Color(0xFFF7F3EE)
    val Sub = Color(0xB3F7F3EE)
    val Peach = Color(0xFFF3B796)
    val Violet = Color(0xFF8E74FF)
    val Rose = Color(0xFFE85D8A)
    val Coral = Color(0xFFF65863)
}

private val DaywatchWearColors = Colors(
    primary = WearPalette.Coral,
    primaryVariant = WearPalette.Rose,
    secondary = WearPalette.Peach,
    secondaryVariant = WearPalette.Violet,
    background = WearPalette.Bg,
    surface = WearPalette.Card,
    error = WearPalette.Coral,
    onPrimary = WearPalette.Cream,
    onSecondary = WearPalette.Bg,
    onBackground = WearPalette.Cream,
    onSurface = WearPalette.Cream,
    onSurfaceVariant = WearPalette.Sub,
    onError = WearPalette.Cream
)

@Composable
fun DaywatchWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colors = DaywatchWearColors,
        content = content
    )
}
