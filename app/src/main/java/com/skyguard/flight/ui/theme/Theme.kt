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
internal val LocalSoftForms = androidx.compose.runtime.compositionLocalOf { true }
internal val LocalSetSoftForms = androidx.compose.runtime.staticCompositionLocalOf<(Boolean) -> Unit> { {} }
internal val LocalAppIconStyle = androidx.compose.runtime.compositionLocalOf { com.skyguard.flight.AppIconStyle.CLASSIC }
internal val LocalSetAppIconStyle = androidx.compose.runtime.staticCompositionLocalOf<(com.skyguard.flight.AppIconStyle) -> Unit> { {} }

private val CrispShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(3.dp),
    medium = RoundedCornerShape(4.dp),
    large = RoundedCornerShape(5.dp),
    extraLarge = RoundedCornerShape(6.dp),
)
private val SkyShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(22.dp),
)

/** Выбор темы из настроек приходит сюда через конфигурацию приложения, см. AppTheme. */
@Composable
fun SkyGuardFlightTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = androidx.compose.runtime.remember(context) {
        context.getSharedPreferences("skyobs_appearance", android.content.Context.MODE_PRIVATE)
    }
    val soft = androidx.compose.runtime.remember(prefs) {
        androidx.compose.runtime.mutableStateOf(prefs.getBoolean("soft_forms", true))
    }
    val update = androidx.compose.runtime.remember(prefs) {
        { value: Boolean ->
            soft.value = value
            prefs.edit().putBoolean("soft_forms", value).apply()
        }
    }
    val iconStyle = androidx.compose.runtime.remember(context) {
        androidx.compose.runtime.mutableStateOf(com.skyguard.flight.AppIconStyle.load(context))
    }
    val updateIcon = androidx.compose.runtime.remember(context) {
        { value: com.skyguard.flight.AppIconStyle ->
            iconStyle.value = value
            com.skyguard.flight.AppIconStyle.apply(context, value)
        }
    }
    CompositionLocalProvider(
        LocalSkyColors provides if (dark) DarkSky else LightSky,
        LocalSoftForms provides soft.value,
        LocalSetSoftForms provides update,
        LocalAppIconStyle provides iconStyle.value,
        LocalSetAppIconStyle provides updateIcon,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            shapes = if (soft.value) SkyShapes else CrispShapes,
            typography = SkyTypography,
            content = content,
        )
    }
}
