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
    screen = Color(0xFFF2F5FA),
    card = Color(0xFFFFFFFF),
    raised = Color(0xFFF6F8FC),
    track = Color(0xFFE6ECF4),
    line = Color(0xFFD8E1EE),
    outline = Color(0xFFC8D4E4),
    heading = Color(0xFF0C1829),
    body = Color(0xFF334763),
    muted = Color(0xFF52657F),
    accent = Color(0xFF0062CC),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFDCEBFA),
    violet = Color(0xFF4F46E5),
    good = Color(0xFF15803D),
    goodBg = Color(0xFFE8F7EE),
    onGoodBg = Color(0xFF14532D),
    warn = Color(0xFFB45309),
    warnBg = Color(0xFFFEF3C7),
    onWarnBg = Color(0xFF92400E),
    bad = Color(0xFFC8102E),
    badBg = Color(0xFFFDECEC),
    onBadBg = Color(0xFF991B1B),
    infoBg = Color(0xFFE8F1FC),
    infoLine = Color(0xFFB6D2F2),
    onInfoBg = Color(0xFF0A4A94),
    header = listOf(Color(0xFFCDDBEB), Color(0xFFE7EFF7), Color(0xFFD5E2F0)),
    onHeader = Color(0xFF0C2138),
    map = Color(0xFFDCE8F5),
    mapCoast = Color(0xFF6E8CAE),
    mapBorder = Color(0xFFA9BDD4),
    mapRoute = Color(0x990062CC),
    mapPoint = Color(0xFFB45309),
    routeFrom = Color(0xFF0B6B63),
    routeTo = Color(0xFF6B2FB3),
)

internal val DarkSky = SkyColors(
    dark = true,
    screen = Color(0xFF0B101C),
    card = Color(0xFF121A2A),
    raised = Color(0xFF182338),
    track = Color(0xFF26324F),
    line = Color(0xFF26324F),
    outline = Color(0xFF3A4A6B),
    heading = Color(0xFFEAF4FF),
    body = Color(0xFFC9D3E6),
    muted = Color(0xFF8FA3BF),
    accent = Color(0xFF4CC3FF),
    onAccent = Color(0xFF070B14),
    accentSoft = Color(0xFF17344F),
    violet = Color(0xFFA78BFA),
    good = Color(0xFF4ADE80),
    goodBg = Color(0xFF143025),
    onGoodBg = Color(0xFF8EE5BE),
    warn = Color(0xFFFFB547),
    warnBg = Color(0xFF302612),
    onWarnBg = Color(0xFFFFD580),
    bad = Color(0xFFFF6B6B),
    badBg = Color(0xFF38191E),
    onBadBg = Color(0xFFFFB4AA),
    infoBg = Color(0xFF142938),
    infoLine = Color(0xFF28506D),
    onInfoBg = Color(0xFF9CDDF7),
    header = listOf(Color(0xFF1B2B45), Color(0xFF22365A), Color(0xFF1D2F4C)),
    onHeader = Color(0xFFEAF4FF),
    map = Color(0xFF0B2239),
    mapCoast = Color(0xFF568CA5),
    mapBorder = Color(0xFF2D506A),
    mapRoute = Color(0x9955C7FF),
    mapPoint = Color(0xFFFFBC56),
    routeFrom = Color(0xFF5FDCC4),
    routeTo = Color(0xFFC3A6FF),
)

/** Срочная платная кнопка обновления данных: белый текст читается на ней в обеих темах. */
internal val UrgentAction = Color(0xFFD32F2F)
internal val OnUrgentAction = Color.White

internal val LocalSkyColors = staticCompositionLocalOf { LightSky }

object SkyTheme {
    val colors: SkyColors
        @Composable @ReadOnlyComposable get() = LocalSkyColors.current
}
