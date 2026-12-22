package com.skyguard.flight.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.colorResource
import com.skyguard.flight.R

private val SkyGuardColors = darkColorScheme(
    primary = Sky400,
    onPrimary = Night950,
    primaryContainer = Sky600,
    onPrimaryContainer = Snow,
    secondary = Violet400,
    onSecondary = Night950,
    tertiary = Amber400,
    background = Night950,
    onBackground = Snow,
    surface = Night900,
    onSurface = Snow,
    surfaceVariant = Night700,
    onSurfaceVariant = Mist400,
    surfaceContainerLowest = Night950,
    surfaceContainerLow = Night900,
    surfaceContainer = Night800,
    surfaceContainerHigh = Night700,
    surfaceContainerHighest = Night600,
    outline = Night600,
    outlineVariant = Night700,
    error = Red400,
    onError = Night950,
)

@Composable
fun SkyGuardFlightTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SkyGuardColors.copy(
            primary = colorResource(R.color.skyguard_accent_cyan),
            background = colorResource(R.color.skyguard_bg_primary),
            surface = colorResource(R.color.skyguard_bg_surface),
            onBackground = colorResource(R.color.skyguard_text_primary),
            onSurface = colorResource(R.color.skyguard_text_primary),
            onSurfaceVariant = colorResource(R.color.skyguard_text_secondary),
        ),
        shapes = androidx.compose.material3.Shapes(
            extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(0),
            small = androidx.compose.foundation.shape.RoundedCornerShape(0),
            medium = androidx.compose.foundation.shape.RoundedCornerShape(0),
            large = androidx.compose.foundation.shape.RoundedCornerShape(0),
            extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(0),
        ),
        typography = Typography,
        content = content,
    )
}
