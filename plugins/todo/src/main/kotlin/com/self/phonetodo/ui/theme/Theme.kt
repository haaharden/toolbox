package com.self.phonetodo.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.self.phonetodo.model.ThemeMode

@Immutable
data class StudioSemanticColors(
    val isDark: Boolean,
    val surfaceSubtle: Color,
    val segmentTrack: Color,
    val segmentActive: Color,
    val hairlineStrong: Color,
    val terracotta: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val scrimBase: Color,
)

private val LightStudioColors = StudioSemanticColors(
    isDark = false,
    surfaceSubtle = WarmSurfaceSubtleLight,
    segmentTrack = SegmentTrackLight,
    segmentActive = SegmentActiveLight,
    hairlineStrong = HairlineStrongLight,
    terracotta = TerracottaLight,
    success = StudioSuccessLight,
    warning = StudioWarningLight,
    danger = StudioDangerLight,
    scrimBase = WarmScrimLight,
)

private val DarkStudioColors = StudioSemanticColors(
    isDark = true,
    surfaceSubtle = WarmSurfaceSubtleDark,
    segmentTrack = SegmentTrackDark,
    segmentActive = SegmentActiveDark,
    hairlineStrong = HairlineStrongDark,
    terracotta = TerracottaDark,
    success = StudioSuccessDark,
    warning = StudioWarningDark,
    danger = StudioDangerDark,
    scrimBase = WarmScrimDark,
)

private val AmoledStudioColors = DarkStudioColors.copy(
    surfaceSubtle = OledSubtle,
    segmentTrack = SegmentTrackDark,
    segmentActive = SegmentActiveAmoled,
)

val LocalStudioColors = staticCompositionLocalOf { LightStudioColors }

val MaterialTheme.studioColors: StudioSemanticColors
    @Composable
    @ReadOnlyComposable
    get() = LocalStudioColors.current

private val LightColors = lightColorScheme(
    primary = PrimaryInkLight,
    onPrimary = WarmGroundLight,
    primaryContainer = PrimaryContainerLight,
    onPrimaryContainer = WarmInkLight,
    secondary = StudioWarningLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF6E9D8),
    onSecondaryContainer = Color(0xFF4B2804),
    tertiary = TerracottaLight,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF7E5DD),
    onTertiaryContainer = Color(0xFF5A2410),
    background = WarmGroundLight,
    onBackground = WarmInkLight,
    surface = WarmSurfaceLight,
    onSurface = WarmInkLight,
    surfaceVariant = WarmSurfaceVariantLight,
    onSurfaceVariant = WarmMutedLight,
    surfaceContainerLowest = WarmSurfaceLight,
    surfaceContainerLow = WarmSurfaceSubtleLight,
    surfaceContainer = Color(0xFFF0EEE8),
    surfaceContainerHigh = WarmSurfaceVariantLight,
    surfaceContainerHighest = Color(0xFFE4E1D9),
    outline = Color(0xFFC5C1B8),
    outlineVariant = HairlineLight,
    inverseSurface = PrimaryInkLight,
    inverseOnSurface = WarmGroundLight,
    inversePrimary = TerracottaDark,
    error = StudioDangerLight,
    onError = Color.White,
    errorContainer = Color(0xFFFBE5E5),
    onErrorContainer = Color(0xFF6B1A1A),
)

private val DarkColors = darkColorScheme(
    primary = PrimaryIvoryDark,
    onPrimary = OnPrimaryDark,
    primaryContainer = PrimaryContainerDark,
    onPrimaryContainer = WarmInkDark,
    secondary = StudioWarningDark,
    onSecondary = Color(0xFF281900),
    secondaryContainer = Color(0xFF3A2A15),
    onSecondaryContainer = Color(0xFFF5D8B1),
    tertiary = TerracottaDark,
    onTertiary = Color(0xFF2B1208),
    tertiaryContainer = Color(0xFF3E241A),
    onTertiaryContainer = Color(0xFFF5C8B5),
    background = WarmGroundDark,
    onBackground = WarmInkDark,
    surface = WarmSurfaceDark,
    onSurface = WarmInkDark,
    surfaceVariant = WarmSurfaceVariantDark,
    onSurfaceVariant = WarmMutedDark,
    surfaceContainerLowest = Color(0xFF161614),
    surfaceContainerLow = WarmSurfaceSubtleDark,
    surfaceContainer = WarmSurfaceDark,
    surfaceContainerHigh = Color(0xFF2A2925),
    surfaceContainerHighest = Color(0xFF32312C),
    outline = Color(0xFF5A5750),
    outlineVariant = HairlineDark,
    inverseSurface = WarmInkDark,
    inverseOnSurface = WarmGroundDark,
    inversePrimary = TerracottaLight,
    error = StudioDangerDark,
    onError = Color(0xFF2E0B0B),
    errorContainer = Color(0xFF421E1E),
    onErrorContainer = Color(0xFFFAD1D1),
)

private val AmoledColors = DarkColors.copy(
    background = OledGround,
    surface = OledSurface,
    surfaceVariant = OledSurfaceVariant,
    surfaceContainerLowest = OledGround,
    surfaceContainerLow = OledSubtle,
    surfaceContainer = OledSurface,
    surfaceContainerHigh = OledSurfaceVariant,
    surfaceContainerHighest = SegmentActiveAmoled,
)

@Composable
fun warmStudioFilterChipColors(): SelectableChipColors = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.studioColors.surfaceSubtle,
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
    selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
)

@Composable
fun warmStudioFilterChipBorder(selected: Boolean): BorderStroke = BorderStroke(
    width = if (selected) 0.75.dp else 0.5.dp,
    color = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    },
)

@Composable
fun PhoneToDoTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
        ThemeMode.SYSTEM -> systemDark
    }
    val colorScheme = when (themeMode) {
        ThemeMode.LIGHT -> LightColors
        ThemeMode.DARK -> DarkColors
        ThemeMode.AMOLED -> AmoledColors
        ThemeMode.SYSTEM -> if (useDark) DarkColors else LightColors
    }
    val studioColors = when (themeMode) {
        ThemeMode.LIGHT -> LightStudioColors
        ThemeMode.DARK -> DarkStudioColors
        ThemeMode.AMOLED -> AmoledStudioColors
        ThemeMode.SYSTEM -> if (useDark) DarkStudioColors else LightStudioColors
    }

    CompositionLocalProvider(LocalStudioColors provides studioColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content,
        )
    }
}
