package com.hissab.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val TravelLightColors = lightColorScheme(
    primary = Color(0xFFC85A32),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF4A6B53),
    background = Color(0xFFFAF6F0),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF1E9DD),
    onBackground = Color(0xFF2B2118),
    onSurface = Color(0xFF2B2118)
)

private val TravelDarkColors = darkColorScheme(
    primary = Color(0xFFE88A64),
    onPrimary = Color(0xFF2B130A),
    secondary = Color(0xFF8AB094),
    background = Color(0xFF1A1613),
    surface = Color(0xFF241E1A),
    surfaceVariant = Color(0xFF332B25),
    onBackground = Color(0xFFF3ECE4),
    onSurface = Color(0xFFF3ECE4)
)

@Composable
fun HissabTheme(isDarkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isDarkTheme) TravelDarkColors else TravelLightColors,
        content = content
    )
}
