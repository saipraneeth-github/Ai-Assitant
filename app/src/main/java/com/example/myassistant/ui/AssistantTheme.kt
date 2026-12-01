package com.example.myassistant.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.example.myassistant.R

internal val PrototypeBlue = Color(0xFF2563EB)
internal val PrototypeAmber = Color(0xFFF59E0B)

@OptIn(ExperimentalTextApi::class)
private val Inter = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(R.font.inter, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    },
)
internal val PrototypeMono = FontFamily(Font(R.font.jetbrains_mono))

private val PrototypeTypography = Typography().let { defaults ->
    defaults.copy(
        headlineSmall = defaults.headlineSmall.copy(fontFamily = Inter),
        titleLarge = defaults.titleLarge.copy(fontFamily = Inter),
        titleMedium = defaults.titleMedium.copy(fontFamily = Inter),
        bodyLarge = defaults.bodyLarge.copy(fontFamily = Inter),
        bodyMedium = defaults.bodyMedium.copy(fontFamily = Inter),
        bodySmall = defaults.bodySmall.copy(fontFamily = Inter),
        labelLarge = defaults.labelLarge.copy(fontFamily = Inter),
        labelMedium = defaults.labelMedium.copy(fontFamily = Inter),
        labelSmall = defaults.labelSmall.copy(fontFamily = Inter),
    )
}

private val DarkPalette = darkColorScheme(
    primary = PrototypeBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF182B51),
    onPrimaryContainer = Color(0xFF93C5FD),
    secondary = Color(0xFF34D399),
    background = Color(0xFF0F131A),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF0F172A),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF1E293B),
    surfaceContainer = Color(0xFF0B0E14),
)

private val LightPalette = lightColorScheme(
    primary = PrototypeBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E40AF),
    secondary = Color(0xFF047857),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    surfaceContainer = Color.White,
)

@Composable
fun MyAssistantTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkPalette else LightPalette, typography = PrototypeTypography, content = content)
}
