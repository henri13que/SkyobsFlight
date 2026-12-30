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
    line = Color(0xFFDDE3EE),
    outline = Color(0xFFC7D0DF),
    heading = Color(0xFF16325C),
    body = Color(0xFF2B456E),
    muted = Color(0xFF4E6482),
    accent = Color(0xFF0E4DA4),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFE6EEF8),
    violet = Color(0xFF4F46E5),
    good = Color(0xFF23664C),
    goodBg = Color(0xFFEAF3EF),
    onGoodBg = Color(0xFF174533),
    warn = Color(0xFFA64B00),
    warnBg = Color(0xFFFEF3DC),
    onWarnBg = Color(0xFF7A3500),
    bad = Color(0xFFC8102E),
    badBg = Color(0xFFFCECEF),
    onBadBg = Color(0xFF8C0D21),
    infoBg = Color(0xFFEBF2FB),
    infoLine = Color(0xFFBDD2EE),
    onInfoBg = Color(0xFF124285),
    header = listOf(Color(0xFFE6ECF5), Color(0xFFF1F5FA), Color(0xFFE9EFF7)),
    onHeader = Color(0xFF16325C),
    map = Color(0xFFDCE8F4),
    mapLand = Color(0xFFEEF2F6),
    mapCoast = Color(0xFF6B849E),
    mapBorder = Color(0xFFB5C4D4),
    mapRoute = Color(0xAA0E4DA4),
    mapPoint = Color(0xFF9B1B30),
    routeFrom = Color(0xFF1E3A5F),
    routeTo = Color(0xFF9B1B30),
)

internal val DarkSky = SkyColors(
    dark = true,
    screen = Color(0xFF0E1014),
    card = Color(0xFF171A20),
    raised = Color(0xFF20242C),
    track = Color(0xFF2A2F3A),
    line = Color(0xFF303642),
    outline = Color(0xFF444C5C),
    heading = Color(0xFFF6F7F9),
    body = Color(0xFFDCE1EA),
    muted = Color(0xFFB0B8C5),
    accent = Color(0xFFE2E6EE),
    onAccent = Color(0xFF0E1014),
    accentSoft = Color(0xFF262B35),
    violet = Color(0xFFB8A6FA),
    good = Color(0xFF82C4A5),
    goodBg = Color(0xFF17241F),
    onGoodBg = Color(0xFFB2DFC9),
    warn = Color(0xFFF6CE7A),
    warnBg = Color(0xFF2E2416),
    onWarnBg = Color(0xFFFDE3A8),
    bad = Color(0xFFF89CA3),
    badBg = Color(0xFF321A1F),
    onBadBg = Color(0xFFFFC0C6),
    infoBg = Color(0xFF1C2027),
    infoLine = Color(0xFF383E4A),
    onInfoBg = Color(0xFFE8ECF2),
    header = listOf(Color(0xFF191C23), Color(0xFF212630), Color(0xFF1B1F27)),
    onHeader = Color(0xFFF6F7F9),
    map = Color(0xFF0E1B2E),
    mapLand = Color(0xFF1F252F),
    mapCoast = Color(0xFF536074),
    mapBorder = Color(0xFF333D4C),
    mapRoute = Color(0xAAE2E6EE),
    mapPoint = Color(0xFFE5C073),
    routeFrom = Color(0xFFB4C0D1),
    routeTo = Color(0xFFEAC98A),
)

/** Срочная платная кнопка обновления данных: белый текст читается на ней в обеих темах. */
internal val UrgentAction = Color(0xFFD32F2F)
internal val OnUrgentAction = Color.White

internal val LocalSkyColors = staticCompositionLocalOf { LightSky }

object SkyTheme {
    val colors: SkyColors
        @Composable @ReadOnlyComposable get() = LocalSkyColors.current
}
