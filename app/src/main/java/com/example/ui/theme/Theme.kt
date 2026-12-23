package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = PulseGreen,
    onPrimary = PureWhite,
    primaryContainer = PulseGreenSoft,
    onPrimaryContainer = PulseGreenDark,
    secondary = VerifiedBlue,
    onSecondary = PureWhite,
    secondaryContainer = PillSurfaceLight,
    onSecondaryContainer = TextPrimaryLight,
    tertiary = PremiumGold,
    onTertiary = TextPrimaryLight,
    background = PureWhite,
    onBackground = TextPrimaryLight,
    surface = PureWhite,
    onSurface = TextPrimaryLight,
    surfaceVariant = GroupedBgLight,
    onSurfaceVariant = TextSecondaryLight,
    outline = SubtleBorder,
    outlineVariant = DividerLight,
    error = DangerRed,
    onError = PureWhite,
)

private val DarkColorScheme = darkColorScheme(
    primary = PulseGreenBright,
    onPrimary = PureWhite,
    primaryContainer = FrostedNavHighlightDark,
    onPrimaryContainer = PulseGreenTint,
    secondary = VerifiedBlue,
    onSecondary = PureWhite,
    secondaryContainer = DarkPillSurface,
    onSecondaryContainer = TextPrimaryDark,
    tertiary = PremiumGold,
    onTertiary = TextPrimaryLight,
    background = DarkBg,
    onBackground = TextPrimaryDark,
    surface = DarkSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = DarkPillSurface,
    onSurfaceVariant = TextSecondaryDark,
    outline = DividerDark,
    outlineVariant = DividerDark,
    error = DangerRed,
    onError = PureWhite,
)

private val PulseShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = PulseShapes,
        content = content
    )
}
