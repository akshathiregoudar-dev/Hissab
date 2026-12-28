package com.hissab.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Light primary darkened to #A5411D for WCAG AA contrast on white (5.9:1),
// background #FAF6F0 (5.4:1), and surfaceVariant #F1E9DD (4.9:1).
private val TravelLightColors = lightColorScheme(
    primary = Color(0xFFA5411D),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF3A5C44),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFFAF6F0),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF1E9DD),
    onBackground = Color(0xFF2B2118),
    onSurface = Color(0xFF2B2118),
    onSurfaceVariant = Color(0xFF524438),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF)
)

private val TravelDarkColors = darkColorScheme(
    primary = Color(0xFFE88A64),
    onPrimary = Color(0xFF2B130A),
    secondary = Color(0xFF8AB094),
    onSecondary = Color(0xFF102418),
    background = Color(0xFF1A1613),
    surface = Color(0xFF241E1A),
    surfaceVariant = Color(0xFF332B25),
    onBackground = Color(0xFFF3ECE4),
    onSurface = Color(0xFFF3ECE4),
    onSurfaceVariant = Color(0xFFD6C7B8),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410)
)

@Composable
fun HissabTheme(isDarkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isDarkTheme) TravelDarkColors else TravelLightColors,
        content = content
    )
}
