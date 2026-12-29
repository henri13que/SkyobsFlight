package com.skyguard.flight

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private object TrCatalog {
    private val cache = ConcurrentHashMap<String, Map<String, String>>()
    private val mapType = object : TypeToken<Map<String, String>>() {}.type

    fun lookup(lang: String, en: String): String {
        val table = cache.computeIfAbsent(lang) { code ->
            val stream = TrCatalog::class.java.getResourceAsStream("/i18n/tr-$code.json")
            if (stream == null) emptyMap()
            else runCatching {
                stream.bufferedReader(Charsets.UTF_8).use { reader ->
                    Gson().fromJson<Map<String, String>>(reader, mapType) ?: emptyMap()
                }
            }.getOrDefault(emptyMap())
        }
        return table[en] ?: en
    }
}

/**
 * Активный язык приложения. Android хранит cnr-Latn как bs-ME, а cnr-Cyrl как sr-ME.
 */
@Volatile internal var appLanguageLocale: Locale? = null

internal fun activeUiLang(locale: Locale = appLanguageLocale ?: Locale.getDefault()): String {
    val lang = locale.language.lowercase(Locale.ROOT)
    val country = locale.country.uppercase(Locale.ROOT)
    return when (lang) {
        "en" -> "en"
        "hr" -> "hr"
        "bs" -> if (country == "ME") "cnr-Latn" else "bs"
        "cnr" -> if (locale.script.equals("Cyrl", ignoreCase = true) ||
            locale.toLanguageTag().contains("-Cyrl", ignoreCase = true)) "cnr-Cyrl" else "cnr-Latn"
        "sr" -> when {
            locale.script.equals("Latn", ignoreCase = true) ||
                locale.toLanguageTag().contains("-Latn", ignoreCase = true) -> "sr-Latn"
            country == "ME" -> "cnr-Cyrl"
            else -> "sr"
        }
        "de" -> "de"
        "es" -> "es"
        "ru" -> "ru"
        else -> "ru"
    }
}

/**
 * Язык приложения для кода без Context. Возвращает true для любого нерусского поддерживаемого языка.
 */
internal fun englishUi(): Boolean = activeUiLang() != "ru"

internal fun uiTextLocale(lang: String = activeUiLang()): Locale = when (lang) {
    "ru" -> Locale.forLanguageTag("ru")
    "sr-Latn" -> Locale.forLanguageTag("sr-Latn")
    "cnr-Latn" -> Locale.forLanguageTag("bs")
    "cnr-Cyrl" -> Locale.forLanguageTag("sr-Cyrl")
    else -> Locale.forLanguageTag(lang)
}

/**
 * Пара «русский, английский» для текста, который собирается в коде.
 * Для восьми дополнительных языков ищет перевод по английскому ключу в /i18n/tr-<lang>.json.
 */
internal fun tr(ru: String, en: String): String = tr(ru, en, activeUiLang())

internal fun tr(ru: String, en: String, lang: String): String = when (lang) {
    "ru" -> ru
    "en" -> en
    else -> TrCatalog.lookup(lang, en)
}

/** Источники хранятся в базе под русскими именами, на нерусский экран идёт перевод. */
internal fun sourceName(stored: String): String = if (!englishUi()) stored else stored
    .replace("Яндекс.Расписания", "Yandex Schedules")
    .replace("Яндекс Расписания", "Yandex Schedules")
    .replace("Яндекс", "Yandex")
    .replace("(табло)", "(" + tr("Табло", "Boards") + ")")
    .replace("(маршрут рейса)", "(" + tr("Маршрут", "Route") + ")")
    .replace("Посадочный талон", tr("Посадочный талон", "Boarding pass"))
    .replace("район приёмника (без GPS)", tr("район приёмника (без GPS)", "receiver area (no GPS)"))
