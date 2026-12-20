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

private val LightColorScheme = lightColorScheme(
    primary = Terracotta,
    onPrimary = Color.White,
    primaryContainer = TerracottaSoft,
    onPrimaryContainer = TerracottaInk,
    secondary = SageBasil,
    onSecondary = Color.White,
    secondaryContainer = SageContainer,
    onSecondaryContainer = SageInk,
    tertiary = SaffronGold,
    onTertiary = Color.White,
    tertiaryContainer = SaffronContainer,
    onTertiaryContainer = SaffronInk,
    background = ParchmentBg,
    onBackground = EspressoText,
    surface = LinenSurface,
    onSurface = EspressoText,
    surfaceVariant = OatSurfaceVariant,
    onSurfaceVariant = MochaMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAF6F1),
    surfaceContainer = Color(0xFFF3ECE3),
    surfaceContainerHigh = Color(0xFFEDE4D9),
    surfaceContainerHighest = Color(0xFFE6DBD0),
    outline = WarmClayOutline,
    outlineVariant = WarmClaySubtle,
    error = ErrorCrimson,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = Color(0xFF410E0B)
)

private val DarkColorScheme = darkColorScheme(
    primary = TerracottaLight,
    onPrimary = Color(0xFF4A1808),
    primaryContainer = TerracottaContainerDark,
    onPrimaryContainer = TerracottaSoft,
    secondary = SageLight,
    onSecondary = Color(0xFF0E2C1A),
    secondaryContainer = SageContainerDark,
    onSecondaryContainer = SageContainer,
    tertiary = SaffronLight,
    onTertiary = Color(0xFF3A2500),
    tertiaryContainer = SaffronContainerDark,
    onTertiaryContainer = SaffronContainer,
    background = DarkEspressoBg,
    onBackground = CreamOnDark,
    surface = DarkUmberSurface,
    onSurface = CreamOnDark,
    surfaceVariant = DarkRoastVariant,
    onSurfaceVariant = OatMutedOnDark,
    surfaceContainerLowest = Color(0xFF120E0C),
    surfaceContainerLow = Color(0xFF1D1714),
    surfaceContainer = Color(0xFF231C18),
    surfaceContainerHigh = Color(0xFF2D241F),
    surfaceContainerHighest = Color(0xFF382E28),
    outline = DarkClayOutline,
    outlineVariant = Color(0xFF362C26),
    error = ErrorLight,
    onError = Color(0xFF601410),
    errorContainer = ErrorContainerDark,
    onErrorContainer = ErrorContainerLight
)

val SazonShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun SazonTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = SazonShapes,
        content = content
    )
}
