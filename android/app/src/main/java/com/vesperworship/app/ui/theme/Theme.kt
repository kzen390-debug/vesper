package com.vesperworship.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val SanctuaryPine = Color(0xFF0F241D)
val DeepSanctuary = Color(0xFF0B1A15)
val MossGlass = Color(0xFF17352B)
val MossBorder = Color(0xFF285445)
val WarmParchment = Color(0xFFF6F1E7)
val MutedSage = Color(0xFFA2BDB2)
val BurnishedGold = Color(0xFFC89B3C)
val LiveCrimson = Color(0xFFD64545)
val StandbyAmber = Color(0xFFD9822B)

private val VesperColorScheme = darkColorScheme(
    primary = BurnishedGold,
    onPrimary = DeepSanctuary,
    secondary = MossGlass,
    onSecondary = WarmParchment,
    background = DeepSanctuary,
    onBackground = WarmParchment,
    surface = SanctuaryPine,
    onSurface = WarmParchment,
    surfaceVariant = MossGlass,
    onSurfaceVariant = MutedSage,
    error = LiveCrimson
)

@Composable
fun VesperTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VesperColorScheme,
        content = content
    )
}
