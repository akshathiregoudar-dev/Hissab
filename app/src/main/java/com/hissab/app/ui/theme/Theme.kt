package com.hissab.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class HissabExtraColors(
    val glowCardBg: Color,
    val glowCardBorder: Color,
    val glowCardHalo: Color,
    val glowCardTitle: Color,
    val glowCardSubtitle: Color,
    val glowBadgeBg: Color,
    val glowBadgeText: Color,
    val settledCardBg: Color,
    val settledCardBorder: Color,
    val settledCardTitle: Color,
    val settledCardSubtitle: Color,
    val settledBadgeBg: Color,
    val settledBadgeText: Color,
    val alertBg: Color,
    val alertBorder: Color,
    val alertText: Color,
    val lockChipBg: Color,
    val lockChipText: Color
)

private val DayExtraColors = HissabExtraColors(
    glowCardBg = Color(0xFFFFF3E0),
    glowCardBorder = Color(0xFFFF6B00),
    glowCardHalo = Color(0xFFFF7A1A),
    glowCardTitle = Color(0xFF1F1208),
    glowCardSubtitle = Color(0xFF4D321B),
    glowBadgeBg = Color(0xFFC2410C),
    glowBadgeText = Color(0xFFFFFFFF),
    settledCardBg = Color(0xFFEDF5F0),
    settledCardBorder = Color(0xFF7FA38D),
    settledCardTitle = Color(0xFF18291F),
    settledCardSubtitle = Color(0xFF2F4A3A),
    settledBadgeBg = Color(0xFF2F5D46),
    settledBadgeText = Color(0xFFFFFFFF),
    alertBg = Color(0xFFFFEAD6),
    alertBorder = Color(0xFFD95B00),
    alertText = Color(0xFF3E1900),
    lockChipBg = Color(0xFFEAE0D4),
    lockChipText = Color(0xFF2E2016)
)

private val NightExtraColors = HissabExtraColors(
    glowCardBg = Color(0xFF2D180A),
    glowCardBorder = Color(0xFFFF801A),
    glowCardHalo = Color(0xFFFF6D00),
    glowCardTitle = Color(0xFFFFF7EE),
    glowCardSubtitle = Color(0xFFF6D1B0),
    glowBadgeBg = Color(0xFFFF9133),
    glowBadgeText = Color(0xFF1F0A00),
    settledCardBg = Color(0xFF18241D),
    settledCardBorder = Color(0xFF4C755C),
    settledCardTitle = Color(0xFFF1F8F3),
    settledCardSubtitle = Color(0xFFC1DAC9),
    settledBadgeBg = Color(0xFF84C49F),
    settledBadgeText = Color(0xFF0E291B),
    alertBg = Color(0xFF3B1D0A),
    alertBorder = Color(0xFFFF8A2B),
    alertText = Color(0xFFFFECD9),
    lockChipBg = Color(0xFF382F27),
    lockChipText = Color(0xFFF5ECE2)
)

val LocalHissabExtras = staticCompositionLocalOf { DayExtraColors }

// Every Material 3 slot is explicitly assigned so zero default purple or dim fallback text appears
private val TravelLightColors = lightColorScheme(
    primary = Color(0xFFB8431B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFCE3D6),
    onPrimaryContainer = Color(0xFF4A1806),
    secondary = Color(0xFF2F5D46),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCEEE4),
    onSecondaryContainer = Color(0xFF133323),
    tertiary = Color(0xFFC2410C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE4CF),
    onTertiaryContainer = Color(0xFF4A1A00),
    background = Color(0xFFFBF7F2),
    onBackground = Color(0xFF1F1610),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1F1610),
    surfaceVariant = Color(0xFFEFE6DA),
    onSurfaceVariant = Color(0xFF3E2E22),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAF4EC),
    surfaceContainer = Color(0xFFF5EDE3),
    surfaceContainerHigh = Color(0xFFEFE5D8),
    surfaceContainerHighest = Color(0xFFE8DACB),
    surfaceTint = Color(0xFFB8431B),
    outline = Color(0xFF7D6B5B),
    outlineVariant = Color(0xFFD4C6B6),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDE4E1),
    onErrorContainer = Color(0xFF5F0A06),
    inverseSurface = Color(0xFF2D241E),
    inverseOnSurface = Color(0xFFF7F0E8),
    inversePrimary = Color(0xFFF08253),
    scrim = Color(0xFF000000)
)

private val TravelDarkColors = darkColorScheme(
    primary = Color(0xFFF08253),
    onPrimary = Color(0xFF240B02),
    primaryContainer = Color(0xFF522411),
    onPrimaryContainer = Color(0xFFFFE1D1),
    secondary = Color(0xFF84C49F),
    onSecondary = Color(0xFF0E291B),
    secondaryContainer = Color(0xFF224231),
    onSecondaryContainer = Color(0xFFD2F2DF),
    tertiary = Color(0xFFFF9133),
    onTertiary = Color(0xFF1F0A00),
    tertiaryContainer = Color(0xFF4D2300),
    onTertiaryContainer = Color(0xFFFFDFC2),
    background = Color(0xFF14110E),
    onBackground = Color(0xFFF7F0E8),
    surface = Color(0xFF1E1915),
    onSurface = Color(0xFFF7F0E8),
    surfaceVariant = Color(0xFF2B241E),
    onSurfaceVariant = Color(0xFFE0D3C5),
    surfaceContainerLowest = Color(0xFF0F0C0A),
    surfaceContainerLow = Color(0xFF1A1612),
    surfaceContainer = Color(0xFF221D18),
    surfaceContainerHigh = Color(0xFF2E2721),
    surfaceContainerHighest = Color(0xFF3A3129),
    surfaceTint = Color(0xFFF08253),
    outline = Color(0xFFA09080),
    outlineVariant = Color(0xFF4E4339),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3B0706),
    errorContainer = Color(0xFF5C1B17),
    onErrorContainer = Color(0xFFFFE1DE),
    inverseSurface = Color(0xFFF5EDE3),
    inverseOnSurface = Color(0xFF1F1610),
    inversePrimary = Color(0xFFB8431B),
    scrim = Color(0xFF000000)
)

private val HissabTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
)

object HissabTheme {
    val extras: HissabExtraColors
        @Composable get() = LocalHissabExtras.current
}

@Composable
fun HissabTheme(isDarkTheme: Boolean, content: @Composable () -> Unit) {
    val extras = if (isDarkTheme) NightExtraColors else DayExtraColors
    val colors = if (isDarkTheme) TravelDarkColors else TravelLightColors
    CompositionLocalProvider(LocalHissabExtras provides extras) {
        MaterialTheme(
            colorScheme = colors,
            typography = HissabTypography,
            content = content
        )
    }
}
