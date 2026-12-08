package com.vesperworship.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Quiet 4-tier dark obsidian tonal hierarchy (no heavy neon borders)
val ObsidianCanvas = Color(0xFF0B0E11)
val SlateCard = Color(0xFF12171D)
val SlateElevated = Color(0xFF1A2129)
val SlatePressed = Color(0xFF242D38)
val SubtleHairline = Color(0x12FFFFFF) // 7% white hairline

val TextPrimary = Color(0xFFF5F2EB)
val TextSecondary = Color(0xFF9BA6B2)
val TextTertiary = Color(0xFF6B7685)

// Dual-Mode Identity Accents
val ChoirCobalt = Color(0xFF3B82F6)
val ChoirCobaltSurface = Color(0xFF132238)
val ChoirCobaltBorder = Color(0x333B82F6)

val WorshipGold = Color(0xFFD4A359)
val WorshipGoldSurface = Color(0xFF2A2114)
val WorshipGoldBorder = Color(0x33D4A359)

// Signal Red strictly reserved for active LIVE status
val LiveRed = Color(0xFFE5484D)
val StandbyAmber = Color(0xFFE09F3E)

data class StageThemePalette(
    val id: String,
    val name: String,
    val bg: Color,
    val text: Color,
    val accent: Color
)

val StageThemes = listOf(
    StageThemePalette("obsidian", "Obsidian Slate", Color(0xFF0B0E11), Color(0xFFF5F2EB), Color(0xFFD4A359)),
    StageThemePalette("cobalt", "Midnight Cobalt", Color(0xFF0C192C), Color(0xFFF2F6FC), Color(0xFF60A5FA)),
    StageThemePalette("amber", "Warm Sanctuary", Color(0xFF1C140B), Color(0xFFFAF3E6), Color(0xFFE0A84B)),
    StageThemePalette("forest", "Deep Pine", Color(0xFF0D1F18), Color(0xFFF4F1E8), Color(0xFFC89B3C)),
    StageThemePalette("parchment", "Parchment Light", Color(0xFFF6F1E7), Color(0xFF16191D), Color(0xFF9E6F24))
)

fun stageThemeById(id: String): StageThemePalette =
    StageThemes.firstOrNull { it.id == id } ?: StageThemes.first()

private val VesperTypography = Typography(
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.4.sp)
)

private val VesperColorScheme = darkColorScheme(
    primary = WorshipGold,
    onPrimary = ObsidianCanvas,
    primaryContainer = WorshipGoldSurface,
    onPrimaryContainer = WorshipGold,
    secondary = ChoirCobalt,
    onSecondary = TextPrimary,
    secondaryContainer = ChoirCobaltSurface,
    onSecondaryContainer = Color(0xFF93C5FD),
    tertiary = ChoirCobalt,
    onTertiary = TextPrimary,
    tertiaryContainer = ChoirCobaltSurface,
    onTertiaryContainer = Color(0xFF93C5FD),
    background = ObsidianCanvas,
    onBackground = TextPrimary,
    surface = SlateCard,
    onSurface = TextPrimary,
    surfaceVariant = SlateElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = SlateCard,
    surfaceContainer = SlateCard,
    surfaceContainerHigh = SlateElevated,
    surfaceContainerHighest = SlatePressed,
    outline = SubtleHairline,
    outlineVariant = SubtleHairline,
    error = LiveRed,
    onError = TextPrimary
)

@Composable
fun VesperTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VesperColorScheme,
        typography = VesperTypography,
        content = content
    )
}
