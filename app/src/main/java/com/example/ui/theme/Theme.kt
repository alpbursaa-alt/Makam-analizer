package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorShiftHighest = androidx.compose.ui.graphics.Color(0xFF2D3242)

private val MakamDarkColorScheme = darkColorScheme(
    primary = BrassGold,
    onPrimary = OnBrassGold,
    primaryContainer = BrassGoldContainer,
    onPrimaryContainer = BrassGoldBright,
    secondary = IznikTurquoise,
    onSecondary = ObsidianBg,
    secondaryContainer = IznikContainer,
    onSecondaryContainer = IznikTurquoise,
    tertiary = AnatolianRose,
    onTertiary = ObsidianBg,
    tertiaryContainer = AnatolianRoseContainer,
    onTertiaryContainer = AnatolianRose,
    background = ObsidianBg,
    onBackground = ParchmentText,
    surface = ObsidianSurface,
    onSurface = ParchmentText,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = MutedStoneText,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = ColorShiftHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
    error = AnatolianRose,
    onError = ObsidianBg,
    errorContainer = AnatolianRoseContainer,
    onErrorContainer = AnatolianRose
)

private val MakamShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MakamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MakamDarkColorScheme,
        typography = MakamTypography,
        shapes = MakamShapes,
        content = content
    )
}
