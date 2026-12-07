package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

data class GlassTokens(
    val isDark: Boolean,
    val glassFillStart: Color,
    val glassFillEnd: Color,
    val glassBorderStart: Color,
    val glassBorderEnd: Color,
    val navBarBackground: Color,
    val success: Color,
    val warning: Color
)

val LocalGlassTokens = staticCompositionLocalOf {
    GlassTokens(
        isDark = true,
        glassFillStart = Color(0xCC131E35),
        glassFillEnd = Color(0x990D1526),
        glassBorderStart = Color(0x40FFFFFF),
        glassBorderEnd = Color(0x2200D2FF),
        navBarBackground = Color(0xE60B1221),
        success = EmeraldPulse,
        warning = AmberWarning
    )
}

private val OsamaDarkColorScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = CyanOnPrimary,
    primaryContainer = Color(0xFF0A324A),
    onPrimaryContainer = Color(0xFFB3F0FF),
    secondary = AuroraIndigo,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1F2A56),
    onSecondaryContainer = Color(0xFFD8E0FF),
    tertiary = EmeraldPulse,
    onTertiary = Color(0xFF00291A),
    background = MidnightBg,
    onBackground = Color(0xFFF0F6FF),
    surface = MidnightSurface,
    onSurface = Color(0xFFF0F6FF),
    surfaceVariant = MidnightSurfaceVariant,
    onSurfaceVariant = Color(0xFFA6B8D6),
    outline = Color(0xFF2B3D5E),
    error = RoseAlert,
    onError = Color.White
)

private val OsamaLightColorScheme = lightColorScheme(
    primary = OceanBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8ECFF),
    onPrimaryContainer = Color(0xFF002752),
    secondary = SapphireDeep,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4E6FF),
    onSecondaryContainer = Color(0xFF1B1663),
    tertiary = EmeraldLight,
    onTertiary = Color.White,
    background = IcePearlBg,
    onBackground = Color(0xFF0D1729),
    surface = IceSurface,
    onSurface = Color(0xFF0D1729),
    surfaceVariant = IceSurfaceVariant,
    onSurfaceVariant = Color(0xFF4A5B78),
    outline = Color(0xFFC8D7EE),
    error = RoseLight,
    onError = Color.White
)

private val OsamaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp)
)

@Composable
fun OsamaDownloaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    isArabic: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) OsamaDarkColorScheme else OsamaLightColorScheme
    val glassTokens = if (darkTheme) {
        GlassTokens(
            isDark = true,
            glassFillStart = Color(0xBF15223C),
            glassFillEnd = Color(0x990D1628),
            glassBorderStart = Color(0x3DFFFFFF),
            glassBorderEnd = Color(0x2800D2FF),
            navBarBackground = Color(0xEB0A101E),
            success = EmeraldPulse,
            warning = AmberWarning
        )
    } else {
        GlassTokens(
            isDark = false,
            glassFillStart = Color(0xDBFFFFFF),
            glassFillEnd = Color(0xB8F0F6FF),
            glassBorderStart = Color(0xF5FFFFFF),
            glassBorderEnd = Color(0x38007AFF),
            navBarBackground = Color(0xEBFFFFFF),
            success = EmeraldLight,
            warning = Color(0xFFD97706)
        )
    }

    CompositionLocalProvider(LocalGlassTokens provides glassTokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = buildAppTypography(isArabic),
            shapes = OsamaShapes,
            content = content
        )
    }
}
