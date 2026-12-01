package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ApexColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = ObsidianAsphalt,
    primaryContainer = CyanMuted,
    onPrimaryContainer = TextPrimary,
    secondary = AmberNitro,
    onSecondary = ObsidianAsphalt,
    tertiary = TelemetryEmerald,
    onTertiary = ObsidianAsphalt,
    error = BrakeCrimson,
    onError = TextPrimary,
    background = ObsidianAsphalt,
    onBackground = TextPrimary,
    surface = CarbonSurface,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedHudSurface,
    onSurfaceVariant = TextSecondary,
    outline = GlassBorder
)

@Composable
fun ApexMetroTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ApexColorScheme,
        typography = Typography,
        content = content
    )
}
