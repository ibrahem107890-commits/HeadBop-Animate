package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ObsidianDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = ObsidianSurfaceSolid,
    primaryContainer = ElectricCyanContainer,
    onPrimaryContainer = TextPrimary,
    secondary = NeonViolet,
    onSecondary = TextPrimary,
    secondaryContainer = NeonVioletContainer,
    onSecondaryContainer = TextPrimary,
    tertiary = CrimsonEnergy,
    onTertiary = TextPrimary,
    tertiaryContainer = CrimsonContainer,
    onTertiaryContainer = TextPrimary,
    background = ObsidianSurfaceSolid,
    onBackground = TextPrimary,
    surface = ObsidianSurfaceSolid,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = TextSecondary,
    outline = ObsidianBorder,
    outlineVariant = ObsidianBorderSubtle,
)

@Composable
fun HeadbopStudioTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ObsidianDarkColorScheme,
        typography = StudioTypography,
        content = content
    )
}
