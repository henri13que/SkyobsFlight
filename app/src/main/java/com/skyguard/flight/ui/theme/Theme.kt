package com.skyguard.flight.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import com.skyguard.flight.R

private val SkyGuardColors = lightColorScheme(
    primary = Sky400,
    onPrimary = Color.White,
    primaryContainer = Sky600,
    onPrimaryContainer = Snow,
    secondary = Violet400,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5ECF6),
    onSecondaryContainer = Snow,
    tertiary = Amber400,
    onTertiary = Color.White,
    background = Night950,
    onBackground = Snow,
    surface = Night900,
    onSurface = Snow,
    surfaceVariant = Color(0xFFF6F8FC),
    onSurfaceVariant = Mist400,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE6ECF4),
    outline = Night600,
    outlineVariant = Color(0xFFD8E1EE),
    error = Red400,
    onError = Color.White,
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
