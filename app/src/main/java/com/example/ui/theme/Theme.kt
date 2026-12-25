package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val BussidDarkColorScheme = darkColorScheme(
    primary = HighwayAmber,
    onPrimary = OnHighwayAmber,
    primaryContainer = HighwayAmberContainer,
    onPrimaryContainer = OnHighwayAmberContainer,
    secondary = SignalTeal,
    onSecondary = OnSignalTeal,
    secondaryContainer = SignalTealContainer,
    onSecondaryContainer = OnSignalTealContainer,
    tertiary = Color(0xFF60A5FA),
    onTertiary = Color(0xFF001F3D),
    error = BrakeCrimson,
    onError = OnBrakeCrimson,
    errorContainer = BrakeCrimsonContainer,
    onErrorContainer = OnBrakeCrimsonContainer,
    background = ObsidianCanvas,
    onBackground = CockpitTextPrimary,
    surface = ObsidianSurface,
    onSurface = CockpitTextPrimary,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = CockpitTextSecondary,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = ObsidianSurfaceLow,
    surfaceContainer = ObsidianSurfaceDefault,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant
)

private val BussidLightColorScheme = lightColorScheme(
    primary = DayAmber,
    onPrimary = Color.White,
    primaryContainer = DayAmberContainer,
    onPrimaryContainer = DayOnAmberContainer,
    secondary = DayTeal,
    onSecondary = Color.White,
    secondaryContainer = DayTealContainer,
    onSecondaryContainer = DayOnTealContainer,
    tertiary = Color(0xFF2563EB),
    onTertiary = Color.White,
    error = DayCrimson,
    onError = Color.White,
    errorContainer = DayCrimsonContainer,
    onErrorContainer = DayOnCrimsonContainer,
    background = DayCanvas,
    onBackground = DayTextPrimary,
    surface = DaySurface,
    onSurface = DayTextPrimary,
    surfaceVariant = DaySurfaceHigh,
    onSurfaceVariant = DayTextSecondary,
    surfaceContainerLowest = DaySurface,
    surfaceContainerLow = DaySurfaceLow,
    surfaceContainer = DaySurfaceDefault,
    surfaceContainerHigh = DaySurfaceHigh,
    surfaceContainerHighest = DaySurfaceHighest,
    outline = DayOutline,
    outlineVariant = DayOutlineVariant
)

@Composable
fun BussidImporterTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) BussidDarkColorScheme else BussidLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = BussidTypography,
        shapes = BussidShapes,
        content = content
    )
}
