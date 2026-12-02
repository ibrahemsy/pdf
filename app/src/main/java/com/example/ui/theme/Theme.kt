package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = SapphireLight,
    onPrimary = MidnightSlate,
    primaryContainer = SapphireContainerDark,
    onPrimaryContainer = SapphireContainerLight,
    secondary = CyanSoft,
    onSecondary = MidnightSlate,
    secondaryContainer = SlateSurfaceHigh,
    onSecondaryContainer = CyanSoft,
    tertiary = AmberLight,
    onTertiary = MidnightSlate,
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = AmberContainerLight,
    background = MidnightSlate,
    onBackground = LightInkPrimary,
    surface = DeepNavy,
    onSurface = LightInkPrimary,
    surfaceVariant = SlateSurface,
    onSurfaceVariant = LightInkSecondary,
    surfaceContainerLow = DeepNavy,
    surfaceContainer = SlateSurface,
    surfaceContainerHigh = SlateSurfaceHigh,
    outline = SlateBorder,
    outlineVariant = SlateBorder,
    error = CoralLight,
    onError = MidnightSlate,
    errorContainer = CoralContainerDark,
    onErrorContainer = CoralContainerLight
)

private val LightColorScheme = lightColorScheme(
    primary = SapphirePrimary,
    onPrimary = Color.White,
    primaryContainer = SapphireContainerLight,
    onPrimaryContainer = SapphireContainerDark,
    secondary = CyanAccent,
    onSecondary = Color.White,
    secondaryContainer = PaperMuted,
    onSecondaryContainer = InkPrimary,
    tertiary = AmberConfidence,
    onTertiary = Color.White,
    tertiaryContainer = AmberContainerLight,
    onTertiaryContainer = AmberContainerDark,
    background = PaperCanvas,
    onBackground = InkPrimary,
    surface = PaperElevated,
    onSurface = InkPrimary,
    surfaceVariant = PaperMuted,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLow = PaperCanvas,
    surfaceContainer = PaperElevated,
    surfaceContainerHigh = PaperMuted,
    outline = PaperBorder,
    outlineVariant = PaperBorder,
    error = CoralError,
    onError = Color.White,
    errorContainer = CoralContainerLight,
    onErrorContainer = CoralContainerDark
)

val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun SmartPdfVisionTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = StudioShapes,
        content = content
    )
}
