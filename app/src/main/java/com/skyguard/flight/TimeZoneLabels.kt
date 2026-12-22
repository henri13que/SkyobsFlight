package com.skyguard.flight

import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

private val humanTimeZonesRu = mapOf(
    "Europe/London" to "Гринвич",
    "Europe/Dublin" to "Гринвич",
    "Europe/Lisbon" to "Западноевропейское",
    "Atlantic/Reykjavik" to "Гринвич",
    "UTC" to "Всемирное (UTC)",
    "Etc/UTC" to "Всемирное (UTC)",
    "GMT" to "Гринвич",
    "Europe/Moscow" to "Московское время",
    "Europe/Istanbul" to "Турецкое время",
    "Europe/Minsk" to "Минское время",
    "Europe/Kyiv" to "Восточноевропейское",
    "Europe/Kiev" to "Восточноевропейское",
    "Europe/Athens" to "Восточноевропейское",
    "Europe/Helsinki" to "Восточноевропейское",
    "Europe/Bucharest" to "Восточноевропейское",
    "Europe/Sofia" to "Восточноевропейское",
    "Europe/Riga" to "Восточноевропейское",
    "Europe/Tallinn" to "Восточноевропейское",
    "Europe/Vilnius" to "Восточноевропейское",
    "Asia/Nicosia" to "Восточноевропейское",
    "Asia/Dubai" to "Персидский залив",
    "Asia/Muscat" to "Персидский залив",
    "Asia/Doha" to "Аравийское время",
    "Asia/Riyadh" to "Аравийское время",
    "Asia/Bahrain" to "Аравийское время",
    "Asia/Kuwait" to "Аравийское время",
    "Asia/Jerusalem" to "Израильское время",
    "Asia/Tokyo" to "Японское время",
    "Asia/Seoul" to "Корейское время",
    "Asia/Singapore" to "Сингапурское время",
    "Asia/Hong_Kong" to "Гонконгское время",
    "Asia/Shanghai" to "Китайское время",
    "Asia/Taipei" to "Тайбэйское время",
    "Asia/Bangkok" to "Индокитайское время",
    "Asia/Ho_Chi_Minh" to "Индокитайское время",
    "Asia/Kolkata" to "Индийское время",
    "Asia/Calcutta" to "Индийское время",
    "Asia/Tashkent" to "Узбекистанское время",
    "Asia/Almaty" to "Казахстанское время",
    "Asia/Baku" to "Азербайджанское время",
    "Asia/Yerevan" to "Армянское время",
    "Asia/Tbilisi" to "Грузинское время",
    "America/New_York" to "Восточное время США",
    "America/Toronto" to "Восточное время",
    "America/Montreal" to "Восточное время",
    "America/Detroit" to "Восточное время США",
    "America/Chicago" to "Центральное время США",
    "America/Dallas" to "Центральное время США",
    "America/Denver" to "Горное время США",
    "America/Phoenix" to "Аризонское время",
    "America/Los_Angeles" to "Тихоокеанское время",
    "America/Vancouver" to "Тихоокеанское время",
    "America/Anchorage" to "Аляскинское время",
    "Pacific/Honolulu" to "Гавайское время",
    "Pacific/Fiji" to "Время Фиджи",
    "Pacific/Kiritimati" to "Острова Лайн",
    "Pacific/Auckland" to "Новозеландское время",
    "Pacific/Tahiti" to "Время Таити",
    "Pacific/Guam" to "Чаморро (Гуам)",
    "Australia/Sydney" to "Восточная Австралия",
    "Australia/Melbourne" to "Восточная Австралия",
    "Australia/Brisbane" to "Восточная Австралия",
    "Australia/Perth" to "Западная Австралия",
    "America/Sao_Paulo" to "Бразильское время",
    "America/Argentina/Buenos_Aires" to "Аргентинское время",
    "America/Mexico_City" to "Центральное Мексики",
)

private val centralEuropeanPrefixes = setOf(
    "Europe/Paris", "Europe/Berlin", "Europe/Madrid", "Europe/Rome", "Europe/Amsterdam",
    "Europe/Brussels", "Europe/Vienna", "Europe/Zurich", "Europe/Prague", "Europe/Warsaw",
    "Europe/Budapest", "Europe/Belgrade", "Europe/Zagreb", "Europe/Ljubljana", "Europe/Podgorica",
    "Europe/Sarajevo", "Europe/Skopje", "Europe/Tirane", "Europe/Stockholm", "Europe/Oslo",
    "Europe/Copenhagen", "Europe/Malta", "Europe/Luxembourg", "Europe/Monaco",
)

internal fun friendlyTimeZoneLabel(
    zoneId: String?,
    at: Instant = Instant.now(),
    locale: Locale = Locale.forLanguageTag("ru"),
    includeOffset: Boolean = true,
): String? {
    val clean = zoneId?.trim()?.takeIf(String::isNotBlank) ?: return null
    val zone = runCatching { ZoneId.of(clean) }.getOrNull() ?: return clean.replace('_', ' ')
    val base = if (locale.language == "en") {
        zone.getDisplayName(TextStyle.FULL_STANDALONE, locale)
    } else {
        humanTimeZonesRu[clean]
            ?: (if (clean in centralEuropeanPrefixes) "Центральноевропейское" else null)
            ?: zone.getDisplayName(TextStyle.FULL_STANDALONE, locale).takeIf { !it.contains('/') }
            ?: clean.substringAfterLast('/').replace('_', ' ')
    }
    if (!includeOffset) return base
    val offset = zone.rules.getOffset(at).id.let {
        if (it == "Z") "GMT+0" else "GMT" + it.removeSuffix(":00")
    }
    return "$base · $offset"
}

internal fun friendlyTimeZoneShort(
    zoneId: String?,
    at: Instant = Instant.now(),
    locale: Locale = Locale.forLanguageTag("ru"),
): String? = friendlyTimeZoneLabel(zoneId, at, locale, includeOffset = false)
