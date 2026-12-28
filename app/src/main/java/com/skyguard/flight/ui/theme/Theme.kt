package com.skyguard.flight.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

private fun SkyColors.scheme(): ColorScheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = accentSoft,
    onPrimaryContainer = heading,
    inversePrimary = if (dark) LightSky.accent else DarkSky.accent,
    secondary = violet,
    onSecondary = onAccent,
    secondaryContainer = accentSoft,
    onSecondaryContainer = heading,
    tertiary = warn,
    onTertiary = onAccent,
    tertiaryContainer = warnBg,
    onTertiaryContainer = onWarnBg,
    background = screen,
    onBackground = heading,
    surface = card,
    onSurface = heading,
    surfaceVariant = raised,
    onSurfaceVariant = muted,
    surfaceTint = accent,
    inverseSurface = heading,
    inverseOnSurface = card,
    surfaceBright = card,
    surfaceDim = screen,
    surfaceContainerLowest = card,
    surfaceContainerLow = card,
    surfaceContainer = card,
    surfaceContainerHigh = if (dark) raised else card,
    surfaceContainerHighest = track,
    outline = outline,
    outlineVariant = line,
    error = bad,
    onError = onAccent,
    errorContainer = badBg,
    onErrorContainer = onBadBg,
)

private val LightScheme = LightSky.scheme()
private val DarkScheme = DarkSky.scheme()
private val SkyShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(22.dp),
)

/** Выбор темы из настроек приходит сюда через конфигурацию приложения, см. AppTheme. */
@Composable
fun SkyGuardFlightTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSkyColors provides if (dark) DarkSky else LightSky) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            shapes = SkyShapes,
            typography = SkyTypography,
            content = content,
        )
    }
}
