package com.telesync.wifi.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.telesync.wifi.R

val PlusJakartaSans = FontFamily(
    Font(R.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans_medium, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold)
)

val JetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold)
)

@Immutable
data class TeleSyncColorTokens(
    val isDark: Boolean,
    val bgCanvas: Color,
    val bgSurface: Color,
    val bgSubtle: Color,
    val borderHairline: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val textInverse: Color,
    val brandPrimary: Color,
    val brandTint: Color,
    val brandBorder: Color,
    val brandDeep: Color,
    val statusSuccess: Color,
    val statusSuccessTint: Color,
    val statusSuccessBorder: Color,
    val statusPaused: Color,
    val statusPausedTint: Color,
    val statusPausedBorder: Color,
    val statusError: Color,
    val statusErrorTint: Color,
    val statusErrorBorder: Color,
    val bulkBarBg: Color,
    val bulkBarText: Color,
    val ringTrack: Color,
    val navActiveIcon: Color,
    val navInactiveIcon: Color
)

/** Page 1 — "Editorial Daylight Vault" (Vault Light) */
val VaultLightColors = TeleSyncColorTokens(
    isDark = false,
    bgCanvas = Color(0xFFF6F8FA),
    bgSurface = Color(0xFFFFFFFF),
    bgSubtle = Color(0xFFEEF2F6),
    borderHairline = Color(0xFFE2E8F0),
    borderStrong = Color(0xFFCBD5E1),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF475569),
    textTertiary = Color(0xFF7B8798),
    textInverse = Color(0xFFFFFFFF),
    brandPrimary = Color(0xFF0F6CBD),
    brandTint = Color(0xFFEBF4FF),
    brandBorder = Color(0xFFBFDDFB),
    brandDeep = Color(0xFF0B4F8A),
    statusSuccess = Color(0xFF0E8A5F),
    statusSuccessTint = Color(0xFFEAF8F2),
    statusSuccessBorder = Color(0xFFB8E6D2),
    statusPaused = Color(0xFFB4690E),
    statusPausedTint = Color(0xFFFFF7E6),
    statusPausedBorder = Color(0xFFF3D59B),
    statusError = Color(0xFFC92A2A),
    statusErrorTint = Color(0xFFFEF1F1),
    statusErrorBorder = Color(0xFFF6C3C3),
    bulkBarBg = Color(0xFF0F172A),
    bulkBarText = Color(0xFFF8FAFC),
    ringTrack = Color(0xFFE2E8F0),
    navActiveIcon = Color(0xFF0F6CBD),
    navInactiveIcon = Color(0xFF64748B)
)

/** Page 2 Screen 06 — "Obsidian Vault" (OLED Dark Mode) */
val ObsidianDarkColors = TeleSyncColorTokens(
    isDark = true,
    bgCanvas = Color(0xFF0B0F14),
    bgSurface = Color(0xFF121821),
    bgSubtle = Color(0xFF18212E),
    borderHairline = Color(0xFF1F2A38),
    borderStrong = Color(0xFF2C3B4F),
    textPrimary = Color(0xFFF8FAFC),
    textSecondary = Color(0xFF94A3B8),
    textTertiary = Color(0xFF64748B),
    textInverse = Color(0xFF0B0F14),
    brandPrimary = Color(0xFF3B9EFF),
    brandTint = Color(0xFF10263F),
    brandBorder = Color(0xFF1D446E),
    brandDeep = Color(0xFF60A5FA),
    statusSuccess = Color(0xFF34D399),
    statusSuccessTint = Color(0xFF0B2921),
    statusSuccessBorder = Color(0xFF14533F),
    statusPaused = Color(0xFFFBBF24),
    statusPausedTint = Color(0xFF2B200B),
    statusPausedBorder = Color(0xFF5C4212),
    statusError = Color(0xFFF87171),
    statusErrorTint = Color(0xFF2A1519),
    statusErrorBorder = Color(0xFF5E262B),
    bulkBarBg = Color(0xFF1E293B),
    bulkBarText = Color(0xFFF8FAFC),
    ringTrack = Color(0xFF1E293B),
    navActiveIcon = Color(0xFF3B9EFF),
    navInactiveIcon = Color(0xFF64748B)
)

object TeleSyncSpacing {
    val XXS = 4.dp
    val XS = 8.dp
    val SM = 12.dp
    val MD = 16.dp
    val Gutter = 18.dp
    val LG = 20.dp
    val XL = 24.dp
}

object TeleSyncRadius {
    val SM = 8.dp
    val Thumb = 10.dp
    val MD = 12.dp
    val CTA = 14.dp
    val LG = 16.dp
    val Hero = 20.dp
    val XL = 24.dp
    val Sheet = 28.dp
    val Pill = 999.dp
}

@Immutable
data class TeleSyncTypeScale(
    val displayHero: TextStyle = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp,
        fontFeatureSettings = "tnum"
    ),
    val headingScreen: TextStyle = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.3).sp
    ),
    val headingSection: TextStyle = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.1).sp
    ),
    val titleRow: TextStyle = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.sp
    ),
    val bodyDefault: TextStyle = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.sp
    ),
    val bodyCompact: TextStyle = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp
    ),
    val labelPill: TextStyle = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.1.sp
    ),
    val labelCaption: TextStyle = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.1.sp
    ),
    val monoMetric: TextStyle = TextStyle(
        fontFamily = JetBrainsMono,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum"
    ),
    val monoCompact: TextStyle = TextStyle(
        fontFamily = JetBrainsMono,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum"
    )
)

val LocalTeleSyncColors = staticCompositionLocalOf { VaultLightColors }
val LocalTeleSyncTypography = staticCompositionLocalOf { TeleSyncTypeScale() }

object TeleSyncThemeTokens {
    val colors: TeleSyncColorTokens
        @Composable get() = LocalTeleSyncColors.current
    val typography: TeleSyncTypeScale
        @Composable get() = LocalTeleSyncTypography.current
}

private fun toMaterialColorScheme(t: TeleSyncColorTokens) = if (t.isDark) {
    darkColorScheme(
        primary = t.brandPrimary,
        onPrimary = t.textInverse,
        primaryContainer = t.brandTint,
        onPrimaryContainer = t.brandDeep,
        secondary = t.textSecondary,
        onSecondary = t.textInverse,
        secondaryContainer = t.bgSubtle,
        onSecondaryContainer = t.textPrimary,
        tertiary = t.statusSuccess,
        onTertiary = t.textInverse,
        tertiaryContainer = t.statusSuccessTint,
        onTertiaryContainer = t.statusSuccess,
        background = t.bgCanvas,
        onBackground = t.textPrimary,
        surface = t.bgSurface,
        onSurface = t.textPrimary,
        surfaceVariant = t.bgSubtle,
        onSurfaceVariant = t.textSecondary,
        surfaceContainerLowest = t.bgCanvas,
        surfaceContainerLow = t.bgSurface,
        surfaceContainer = t.bgSurface,
        surfaceContainerHigh = t.bgSubtle,
        surfaceContainerHighest = t.borderHairline,
        outline = t.borderStrong,
        outlineVariant = t.borderHairline,
        error = t.statusError,
        onError = t.textInverse,
        errorContainer = t.statusErrorTint,
        onErrorContainer = t.statusError
    )
} else {
    lightColorScheme(
        primary = t.brandPrimary,
        onPrimary = t.textInverse,
        primaryContainer = t.brandTint,
        onPrimaryContainer = t.brandDeep,
        secondary = t.textSecondary,
        onSecondary = t.textInverse,
        secondaryContainer = t.bgSubtle,
        onSecondaryContainer = t.textPrimary,
        tertiary = t.statusSuccess,
        onTertiary = t.textInverse,
        tertiaryContainer = t.statusSuccessTint,
        onTertiaryContainer = t.statusSuccess,
        background = t.bgCanvas,
        onBackground = t.textPrimary,
        surface = t.bgSurface,
        onSurface = t.textPrimary,
        surfaceVariant = t.bgSubtle,
        onSurfaceVariant = t.textSecondary,
        surfaceContainerLowest = t.bgSurface,
        surfaceContainerLow = t.bgCanvas,
        surfaceContainer = t.bgSurface,
        surfaceContainerHigh = t.bgSubtle,
        surfaceContainerHighest = t.borderHairline,
        outline = t.borderStrong,
        outlineVariant = t.borderHairline,
        error = t.statusError,
        onError = t.textInverse,
        errorContainer = t.statusErrorTint,
        onErrorContainer = t.statusError
    )
}

private val MaterialAppShapes = Shapes(
    extraSmall = RoundedCornerShape(TeleSyncRadius.SM),
    small = RoundedCornerShape(TeleSyncRadius.MD),
    medium = RoundedCornerShape(TeleSyncRadius.LG),
    large = RoundedCornerShape(TeleSyncRadius.Hero),
    extraLarge = RoundedCornerShape(TeleSyncRadius.Sheet)
)

private val typeScale = TeleSyncTypeScale()

private val MaterialAppTypography = Typography(
    displaySmall = typeScale.displayHero,
    headlineMedium = typeScale.displayHero,
    headlineSmall = typeScale.headingScreen,
    titleLarge = typeScale.headingScreen,
    titleMedium = typeScale.headingSection,
    titleSmall = typeScale.titleRow,
    bodyLarge = typeScale.titleRow.copy(fontWeight = FontWeight.Normal),
    bodyMedium = typeScale.bodyDefault,
    bodySmall = typeScale.bodyCompact,
    labelLarge = typeScale.titleRow,
    labelMedium = typeScale.labelPill,
    labelSmall = typeScale.labelCaption
)

@Composable
fun TeleSyncTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val tokens = if (darkTheme) ObsidianDarkColors else VaultLightColors
    CompositionLocalProvider(
        LocalTeleSyncColors provides tokens,
        LocalTeleSyncTypography provides typeScale
    ) {
        MaterialTheme(
            colorScheme = toMaterialColorScheme(tokens),
            typography = MaterialAppTypography,
            shapes = MaterialAppShapes,
            content = content
        )
    }
}
