package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Semantic automotive status palette exposed via [BussidThemeTokens.status] so
 * Composables never hardcode hex values for Emerald (verified), Amber (unverified),
 * Coral (skipped/failed/rollback), or Cyan (converted).
 */
@Immutable
data class CockpitStatusColors(
    val verified: Color,
    val verifiedContainer: Color,
    val onVerifiedContainer: Color,
    val unverified: Color,
    val unverifiedContainer: Color,
    val onUnverifiedContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val onDangerContainer: Color,
    val converted: Color,
    val convertedContainer: Color,
    val onConvertedContainer: Color,
    val border: Color,
    val borderSubtle: Color
)

private val DarkStatusColors = CockpitStatusColors(
    verified = StatusEmerald,
    verifiedContainer = StatusEmeraldContainer,
    onVerifiedContainer = OnStatusEmeraldContainer,
    unverified = StatusAmber,
    unverifiedContainer = StatusAmberContainer,
    onUnverifiedContainer = OnStatusAmberContainer,
    danger = StatusCoral,
    dangerContainer = StatusCoralContainer,
    onDangerContainer = OnStatusCoralContainer,
    converted = StatusCyan,
    convertedContainer = StatusCyanContainer,
    onConvertedContainer = OnStatusCyanContainer,
    border = CockpitBorder,
    borderSubtle = CockpitBorderSubtle
)

private val LightStatusColors = CockpitStatusColors(
    verified = DayEmerald,
    verifiedContainer = DayEmeraldContainer,
    onVerifiedContainer = DayOnEmeraldContainer,
    unverified = DayAmber,
    unverifiedContainer = DayAmberContainer,
    onUnverifiedContainer = DayOnAmberContainer,
    danger = DayCoral,
    dangerContainer = DayCoralContainer,
    onDangerContainer = DayOnCoralContainer,
    converted = DayCyan,
    convertedContainer = DayCyanContainer,
    onConvertedContainer = DayOnCyanContainer,
    border = DayBorder,
    borderSubtle = DayBorderSubtle
)

private val LocalCockpitStatusColors = staticCompositionLocalOf { DarkStatusColors }

object BussidThemeTokens {
    val status: CockpitStatusColors
        @Composable
        @ReadOnlyComposable
        get() = LocalCockpitStatusColors.current
}

private val BussidDarkColorScheme = darkColorScheme(
    primary = ElectricAmber,
    onPrimary = OnElectricAmber,
    primaryContainer = ElectricAmberContainer,
    onPrimaryContainer = OnElectricAmberContainer,
    secondary = StatusEmerald,
    onSecondary = OnStatusEmerald,
    secondaryContainer = StatusEmeraldContainer,
    onSecondaryContainer = OnStatusEmeraldContainer,
    tertiary = StatusCyan,
    onTertiary = OnStatusCyan,
    tertiaryContainer = StatusCyanContainer,
    onTertiaryContainer = OnStatusCyanContainer,
    error = StatusCoral,
    onError = OnStatusCoral,
    errorContainer = StatusCoralContainer,
    onErrorContainer = OnStatusCoralContainer,
    background = CockpitObsidian,
    onBackground = CockpitTextPrimary,
    surface = CockpitObsidian,
    onSurface = CockpitTextPrimary,
    surfaceVariant = CockpitSlate,
    onSurfaceVariant = CockpitTextSecondary,
    surfaceContainerLowest = CockpitObsidian,
    surfaceContainerLow = CockpitCharcoal,
    surfaceContainer = CockpitCharcoal,
    surfaceContainerHigh = CockpitSlate,
    surfaceContainerHighest = CockpitSlateElevated,
    outline = CockpitBorder,
    outlineVariant = CockpitBorder
)

private val BussidLightColorScheme = lightColorScheme(
    primary = DayAmber,
    onPrimary = Color.White,
    primaryContainer = DayAmberContainer,
    onPrimaryContainer = DayOnAmberContainer,
    secondary = DayEmerald,
    onSecondary = Color.White,
    secondaryContainer = DayEmeraldContainer,
    onSecondaryContainer = DayOnEmeraldContainer,
    tertiary = DayCyan,
    onTertiary = Color.White,
    tertiaryContainer = DayCyanContainer,
    onTertiaryContainer = DayOnCyanContainer,
    error = DayCoral,
    onError = Color.White,
    errorContainer = DayCoralContainer,
    onErrorContainer = DayOnCoralContainer,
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
    outline = DayBorder,
    outlineVariant = DayBorderSubtle
)

@Composable
fun BussidImporterTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) BussidDarkColorScheme else BussidLightColorScheme
    val statusColors = if (darkTheme) DarkStatusColors else LightStatusColors
    CompositionLocalProvider(LocalCockpitStatusColors provides statusColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = BussidTypography,
            shapes = BussidShapes,
            content = content
        )
    }
}
