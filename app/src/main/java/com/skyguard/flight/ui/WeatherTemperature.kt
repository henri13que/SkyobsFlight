package com.skyguard.flight.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

// WuDailyForecast ForecastChartRenderer, in Celsius. Clamp extreme heat to the last band.
@Composable
internal fun temperatureInk(c: Int?): Color {
    val theme = MaterialTheme.colorScheme
    if (c == null || c == 0) return theme.onSurface
    val dark = theme.surface.luminance() < 0.4f
    return when {
        c <= -31 -> if (dark) Color(0xffce93d8) else Color(0xff7b1fa2)
        c <= -21 -> if (dark) Color(0xffba68c8) else Color(0xff6a1b9a)
        c <= -11 -> if (dark) Color(0xff4fc3f7) else Color(0xff01579b)
        c <= -6 -> if (dark) Color(0xff64b5f6) else Color(0xff026da3)
        c < 0 -> if (dark) Color(0xff80deea) else Color(0xff00636d)
        c <= 10 -> if (dark) Color(0xffa5d6a7) else Color(0xff2e7032)
        c <= 19 -> if (dark) Color(0xff81c784) else Color(0xff1b5e20)
        c <= 30 -> if (dark) Color(0xffffb74d) else Color(0xffaa4000)
        c <= 35 -> if (dark) Color(0xffe57373) else Color(0xffb32323)
        else -> if (dark) Color(0xffbcaaa4) else Color(0xff6d4c41)
    }
}
