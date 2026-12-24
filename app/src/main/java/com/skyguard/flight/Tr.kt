package com.skyguard.flight

import java.util.Locale

/**
 * Язык приложения для кода без Context. Android ставит выбранный язык процессу целиком,
 * поэтому Locale.getDefault() совпадает с ресурсами: английский или, во всех других случаях, русский.
 */
internal fun englishUi(): Boolean = Locale.getDefault().language == "en"

internal fun uiTextLocale(): Locale = if (englishUi()) Locale.getDefault() else Locale.forLanguageTag("ru")

/**
 * Пара «русский, английский» для текста, который собирается в коде.
 * Обычные подписи экранов живут в strings.xml. Кириллица в коде без tr() ловится тестом UiTextTest.
 */
internal fun tr(ru: String, en: String): String = if (englishUi()) en else ru

/** Источники хранятся в базе под русскими именами, на английский экран идёт перевод. */
internal fun sourceName(stored: String): String = if (!englishUi()) stored else stored
    .replace("Яндекс.Расписания", "Yandex Schedules")
    .replace("Яндекс Расписания", "Yandex Schedules")
    .replace("Яндекс", "Yandex")
    .replace("(табло)", "(boards)")
    .replace("(маршрут рейса)", "(flight route)")
    .replace("Посадочный талон", "Boarding pass")
    .replace("район приёмника (без GPS)", "receiver area (no GPS)")
