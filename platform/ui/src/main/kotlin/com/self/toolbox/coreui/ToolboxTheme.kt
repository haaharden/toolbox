package com.self.toolbox.coreui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.self.toolbox.pluginapi.ToolboxThemeMode

private val ToolboxLightColors = lightColorScheme(
    primary = Color(0xFF1B8E76),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE3F4EF),
    onPrimaryContainer = Color(0xFF0E4A3E),
    secondary = Color(0xFFD97A2B),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F7F8),
    onBackground = Color(0xFF14181F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14181F),
    surfaceVariant = Color(0xFFEDF0F2),
    onSurfaceVariant = Color(0xFF5D6673),
    outline = Color(0xFFD2D8DF),
    outlineVariant = Color(0xFFE5E9EE),
    error = Color(0xFFD64545),
)

private val ToolboxDarkColors = darkColorScheme(
    primary = Color(0xFF34C7A8),
    onPrimary = Color(0xFF06211B),
    primaryContainer = Color(0xFF13332C),
    onPrimaryContainer = Color(0xFF9CEAD8),
    secondary = Color(0xFFED9B4A),
    onSecondary = Color(0xFF281604),
    background = Color(0xFF0F1114),
    onBackground = Color(0xFFECEFF4),
    surface = Color(0xFF171A1F),
    onSurface = Color(0xFFECEFF4),
    surfaceVariant = Color(0xFF21262D),
    onSurfaceVariant = Color(0xFF939DA9),
    outline = Color(0xFF343B46),
    outlineVariant = Color(0xFF262B33),
    error = Color(0xFFF06A6A),
)

private val ToolboxAmoledColors = ToolboxDarkColors.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF101216),
    surfaceVariant = Color(0xFF1A1E24),
    outlineVariant = Color(0xFF22272F),
)

private val ToolboxTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelMedium = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
    ),
)

@Composable
fun isToolboxDarkTheme(mode: ToolboxThemeMode): Boolean {
    val systemDark = isSystemInDarkTheme()
    return when (mode) {
        ToolboxThemeMode.SYSTEM -> systemDark
        ToolboxThemeMode.LIGHT -> false
        ToolboxThemeMode.DARK, ToolboxThemeMode.AMOLED -> true
    }
}

@Composable
fun ToolboxTheme(
    themeMode: ToolboxThemeMode,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val scheme = when (themeMode) {
        ToolboxThemeMode.SYSTEM -> if (systemDark) ToolboxDarkColors else ToolboxLightColors
        ToolboxThemeMode.LIGHT -> ToolboxLightColors
        ToolboxThemeMode.DARK -> ToolboxDarkColors
        ToolboxThemeMode.AMOLED -> ToolboxAmoledColors
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = ToolboxTypography,
        content = content,
    )
}
