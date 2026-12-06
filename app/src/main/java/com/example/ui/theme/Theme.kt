package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val CyberDarkColorScheme = darkColorScheme(
    primary = CyberPrimaryDark,
    onPrimary = CyberOnPrimaryDark,
    primaryContainer = CyberPrimaryContainerDark,
    onPrimaryContainer = CyberOnPrimaryContainerDark,
    secondary = CyberSecondaryDark,
    onSecondary = CyberOnSecondaryDark,
    secondaryContainer = CyberSecondaryContainerDark,
    onSecondaryContainer = CyberOnSecondaryContainerDark,
    tertiary = CyberTertiaryDark,
    onTertiary = CyberOnTertiaryDark,
    background = CyberBgDark,
    onBackground = CyberOnBackgroundDark,
    surface = CyberSurfaceDark,
    onSurface = CyberOnBackgroundDark,
    surfaceVariant = CyberSurfaceVariantDark,
    onSurfaceVariant = CyberOnSurfaceVariantDark,
    outline = CyberOutlineDark,
    error = CyberErrorDark
)

private val CyberLightColorScheme = lightColorScheme(
    primary = CyberPrimaryLight,
    onPrimary = CyberOnPrimaryLight,
    primaryContainer = CyberPrimaryContainerLight,
    onPrimaryContainer = CyberOnPrimaryContainerLight,
    secondary = CyberSecondaryLight,
    onSecondary = CyberOnSecondaryLight,
    secondaryContainer = CyberSecondaryContainerLight,
    onSecondaryContainer = CyberOnSecondaryContainerLight,
    tertiary = CyberTertiaryLight,
    onTertiary = CyberOnTertiaryLight,
    background = CyberBgLight,
    onBackground = CyberOnBackgroundLight,
    surface = CyberSurfaceLight,
    onSurface = CyberOnBackgroundLight,
    surfaceVariant = CyberSurfaceVariantLight,
    onSurfaceVariant = CyberOnSurfaceVariantLight,
    outline = CyberOutlineLight,
    error = CyberErrorLight
)

val CyberShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun CyberLabTheme(
    themePreference: String = "CYBER_DARK",
    content: @Composable () -> Unit
) {
    val useDark = when (themePreference) {
        "CYBER_DARK" -> true
        "CYBER_LIGHT" -> false
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (useDark) CyberDarkColorScheme else CyberLightColorScheme,
        typography = Typography,
        shapes = CyberShapes,
        content = content
    )
}
