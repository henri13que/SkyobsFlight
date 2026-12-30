package com.skyguard.flight.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Цвета по ролям. У светлой и тёмной темы свои полные наборы: экран берёт роль
 * через [SkyTheme.colors] и никогда не пишет цвет числом.
 */
@Immutable
data class SkyColors(
    val dark: Boolean,
    // Фоны
    val screen: Color,
    val card: Color,
    val raised: Color,
    val track: Color,
    val line: Color,
    val outline: Color,
    // Текст: заголовок, основной, подпись
    val heading: Color,
    val body: Color,
    val muted: Color,
    // Время, ссылки, кнопки
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val violet: Color,
    // Состояния: сам цвет, фон плашки и текст на ней
    val good: Color,
    val goodBg: Color,
    val onGoodBg: Color,
    val warn: Color,
    val warnBg: Color,
    val onWarnBg: Color,
    val bad: Color,
    val badBg: Color,
    val onBadBg: Color,
    val infoBg: Color,
    val infoLine: Color,
    val onInfoBg: Color,
    // Шапка рейса без фирменных цветов авиакомпании
    val header: List<Color>,
    val onHeader: Color,
    // Карта маршрута
    val map: Color,
    val mapLand: Color,
    val mapCoast: Color,
    val mapBorder: Color,
    val mapRoute: Color,
    val mapPoint: Color,
    // Концы маршрута: откуда и куда. Тем же цветом подписаны города
    val routeFrom: Color,
    val routeTo: Color,
)

internal val LightSky = SkyColors(
    dark = false,
    screen = Color(0xFFF7F8FA),
    card = Color(0xFFFFFFFF),
    raised = Color(0xFFF1F4F8),
    track = Color(0xFFE5E9F0),
    line = Color(0xFFE0E5EE),
    outline = Color(0xFFCBD3E0),
    heading = Color(0xFF0B1F3B),
    body = Color(0xFF2B3A52),
    muted = Color(0xFF536073),
    accent = Color(0xFF0B4EA2),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFE6EEF8),
    violet = Color(0xFF4F46E5),
    good = Color(0xFF157347),
    goodBg = Color(0xFFE8F5EE),
    onGoodBg = Color(0xFF104B2F),
    warn = Color(0xFFA64B00),
    warnBg = Color(0xFFFEF3DC),
    onWarnBg = Color(0xFF7A3500),
    bad = Color(0xFFC8102E),
    badBg = Color(0xFFFCECEF),
    onBadBg = Color(0xFF8C0D21),
    infoBg = Color(0xFFEBF2FB),
    infoLine = Color(0xFFBDD2EE),
    onInfoBg = Color(0xFF0B3D80),
    header = listOf(Color(0xFFE6ECF5), Color(0xFFF1F5FA), Color(0xFFE9EFF7)),
    onHeader = Color(0xFF0B1F3B),
    map = Color(0xFFDCE8F4),
    mapLand = Color(0xFFEEF2F6),
    mapCoast = Color(0xFF6B849E),
    mapBorder = Color(0xFFB5C4D4),
    mapRoute = Color(0xAA0B3D91),
    mapPoint = Color(0xFF9B1B30),
    routeFrom = Color(0xFF1E3A5F),
    routeTo = Color(0xFF9B1B30),
)

internal val DarkSky = SkyColors(
    dark = true,
    screen = Color(0xFF0B0C0E),
    card = Color(0xFF15171B),
    raised = Color(0xFF1C2026),
    track = Color(0xFF262A32),
    line = Color(0xFF272B33),
    outline = Color(0xFF3A404C),
    heading = Color(0xFFF2F4F7),
    body = Color(0xFFC8CDD6),
    muted = Color(0xFF969EA9),
    accent = Color(0xFFD6DBE3),
    onAccent = Color(0xFF0B0C0E),
    accentSoft = Color(0xFF22262E),
    violet = Color(0xFFB4A0FA),
    good = Color(0xFF74D6A8),
    goodBg = Color(0xFF152922),
    onGoodBg = Color(0xFF9CE6C2),
    warn = Color(0xFFF5C86E),
    warnBg = Color(0xFF2B2214),
    onWarnBg = Color(0xFFFCE09E),
    bad = Color(0xFFF7949B),
    badBg = Color(0xFF2E181C),
    onBadBg = Color(0xFFFFB8BE),
    infoBg = Color(0xFF1A1D23),
    infoLine = Color(0xFF323741),
    onInfoBg = Color(0xFFE2E6EC),
    header = listOf(Color(0xFF171A20), Color(0xFF1E222A), Color(0xFF191C22)),
    onHeader = Color(0xFFF2F4F7),
    map = Color(0xFF0E1B2E),
    mapLand = Color(0xFF1D222A),
    mapCoast = Color(0xFF4B5668),
    mapBorder = Color(0xFF2D3542),
    mapRoute = Color(0xAAD6DBE3),
    mapPoint = Color(0xFFE2B866),
    routeFrom = Color(0xFFA6B4C6),
    routeTo = Color(0xFFE5C484),
)

/** Срочная платная кнопка обновления данных: белый текст читается на ней в обеих темах. */
internal val UrgentAction = Color(0xFFD32F2F)
internal val OnUrgentAction = Color.White

internal val LocalSkyColors = staticCompositionLocalOf { LightSky }

object SkyTheme {
    val colors: SkyColors
        @Composable @ReadOnlyComposable get() = LocalSkyColors.current
}
