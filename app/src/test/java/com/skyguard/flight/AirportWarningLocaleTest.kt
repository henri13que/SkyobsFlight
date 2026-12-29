package com.skyguard.flight

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class AirportWarningLocaleTest {
    @Test fun airportWarningsAcrossLanguages() {
        val before = appLanguageLocale
        val expected = mapOf(
            "ru" to "Погода в норме|Сложные метеоусловия|Опасные явления|ветер|Сильный ветер|Штормовой ветер|порывы до|Порывы ветра до|видимость|Очень низкая видимость|низкая облачность|Низкая облачность|м|м/с",
            "en" to "Normal weather|Difficult weather|Hazardous weather|wind|Strong wind|Storm-force wind|gusts up to|Wind gusts up to|visibility|Very low visibility|low cloud|Low cloud|m|m/s",
            "de" to "Normale Wetterbedingungen|Schwierige Wetterbedingungen|Gefährliche Wetterbedingungen|Wind|Starker Wind|Sturmwind|Böen bis|Windböen bis|Sichtweite|Sehr geringe Sichtweite|tiefe Bewölkung|Tiefe Bewölkung|m|m/s",
            "es" to "Tiempo normal|Condiciones meteorológicas adversas|Fenómenos meteorológicos peligrosos|viento|Viento fuerte|Viento de tormenta|ráfagas de hasta|Ráfagas de viento de hasta|visibilidad|Visibilidad muy reducida|nubes bajas|Nubes bajas|m|m/s",
            "hr" to "Uobičajeni vremenski uvjeti|Otežani vremenski uvjeti|Opasne vremenske pojave|vjetar|Jak vjetar|Olujni vjetar|udari do|Udari vjetra do|vidljivost|Vrlo slaba vidljivost|niska naoblaka|Niska naoblaka|m|m/s",
            "sr-Latn" to "Uobičajeni vremenski uslovi|Otežani vremenski uslovi|Opasne vremenske pojave|vetar|Jak vetar|Olujni vetar|udari do|Udari vetra do|vidljivost|Veoma slaba vidljivost|niska oblačnost|Niska oblačnost|m|m/s",
            "sr" to "Уобичајени временски услови|Отежани временски услови|Опасне временске појаве|ветар|Јак ветар|Олујни ветар|удари до|Удари ветра до|видљивост|Веома слаба видљивост|ниска облачност|Ниска облачност|м|м/с",
            "bs-ME" to "Uobičajeni vremenski uslovi|Otežani vremenski uslovi|Opasne vremenske pojave|vjetar|Jak vjetar|Olujni vjetar|udari do|Udari vjetra do|vidljivost|Veoma slaba vidljivost|niska oblačnost|Niska oblačnost|m|m/s",
            "bs" to "Uobičajeni vremenski uslovi|Otežani vremenski uslovi|Opasne vremenske pojave|vjetar|Jak vjetar|Olujni vjetar|udari do|Udari vjetra do|vidljivost|Veoma slaba vidljivost|niska oblačnost|Niska oblačnost|m|m/s",
            "sr-ME" to "Уобичајени временски услови|Отежани временски услови|Опасне временске појаве|вјетар|Јак вјетар|Олујни вјетар|удари до|Удари вјетра до|видљивост|Веома слаба видљивост|ниска облачност|Ниска облачност|м|м/с",
        )
        val airport = AirportMonitorState("VKO", "UUWW", "Test", weatherSeverity = WeatherSeverity.MODERATE,
            windMs = 4, cloudCeilingMeters = 183, phenomena = "-SN BR", temperatureC = -2, visibilityMeters = 3800)
        try {
            for ((tag, labels) in expected) {
                appLanguageLocale = Locale.forLanguageTag(tag)
                val t = labels.split('|')
                assertEquals(tag, t.take(3), WeatherSeverity.entries.map { it.title })
                val notice = formatSevereWeatherNoticeRu(airport).lines()
                assertEquals(tag, "${t[3]} 4 ${t[13]} · ${t[10]} (~183 ${t[12]}) · -2 °C", notice[1])
                val severe = formatSevereWeatherNoticeRu(airport.copy(gustMs = 22, visibilityMeters = 800, cloudCeilingMeters = 91))
                assertTrue(tag, severe.contains("${t[4]} 4 ${t[13]}, ${t[6]} 22 ${t[13]}"))
                assertTrue(tag, severe.contains("${t[9]} (800 ${t[12]}) · ${t[11]} (~91 ${t[12]})"))
                assertTrue(tag, formatSevereWeatherNoticeRu(airport.copy(windMs = 20)).contains("${t[5]} 20 ${t[13]}"))
                assertTrue(tag, formatSevereWeatherNoticeRu(airport.copy(windMs = null, gustMs = 19)).contains("${t[7]} 19 ${t[13]}"))
                assertTrue(tag, formatSevereWeatherNoticeRu(airport.copy(visibilityMeters = 2000)).contains("${t[8]} 2 "))
                val cached = airport.copy(phenomena = null, phenomenaRu = "Небольшой снег")
                assertEquals(tag, WuWeatherUtils.weatherCodeLabel(71), formatSevereWeatherNoticeRu(cached).lines().first())
                if (tag != "en") assertFalse(tag, notice.last().contains("Delays"))
            }
        } finally { appLanguageLocale = before }
    }
}
