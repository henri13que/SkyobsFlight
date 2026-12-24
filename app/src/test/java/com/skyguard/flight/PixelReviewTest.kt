package com.skyguard.flight

import com.skyguard.flight.ui.mainPhenomenon
import com.skyguard.flight.ui.yandexSentText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/** Ошибки, найденные при обходе версии 4.0.18 на Pixel. */
class PixelReviewTest {
    private fun <T> english(block: () -> T): T {
        val saved = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        return try { block() } finally { Locale.setDefault(saved) }
    }

    @Test fun `forecast words follow the current language`() {
        val airport = AirportMonitorState(iata = "SVO", icao = "UUEE", cityName = "Москва", airportName = "Шереметьево",
            forecastSummary = "Пасмурно", weatherCode = 3)
        assertEquals("Пасмурно", airport.forecastLabel())
        assertEquals("Overcast", english { airport.forecastLabel() })
        val daily = OpenMeteoDaily(time = listOf("2026-12-24"), weatherCode = listOf(61))
        assertEquals("Light rain", english { daily.toForecastItems().single().description })
        assertEquals("Небольшой дождь", daily.toForecastItems().single().description)
    }

    @Test fun `repository does not take Russian weather words directly`() {
        val main = File("src/main/java/com/skyguard/flight")
        val users = main.walk().filter { it.extension == "kt" && it.name != "OpenMeteoWeather.kt" && "weatherCodeToRu" in it.readText() }
        assertEquals(emptyList<String>(), users.map { it.name }.toList())
    }

    @Test fun `Yandex credit is translated`() {
        val sent = YandexCopyright(text = "Данные предоставлены сервисом Яндекс.Расписания")
        assertEquals(sent.text, yandexSentText(sent))
        assertNull(english { yandexSentText(sent) })
    }

    @Test fun `weather on the flight card is not cut`() {
        assertEquals("Замерзающая морось / гололёд", mainPhenomenon("Замерзающая морось / гололёд, дымка"))
    }

    @Test fun `full screen windows set the colour of the status bar icons`() {
        File("src/main/java/com/skyguard/flight").walk().filter { it.extension == "kt" }.forEach { file ->
            val lines = file.readLines()
            lines.forEachIndexed { i, line ->
                if ("decorFitsSystemWindows = false" in line) assertTrue(file.name, "DialogSystemBars()" in lines[i + 1])
            }
        }
    }

    @Test fun `terminal 0 means the terminal is unknown`() {
        assertNull(FlightEndpoint(iata = "MAD", terminal = "0").displayTerminal)
        assertEquals("4S", FlightEndpoint(iata = "MAD", terminal = "4S").displayTerminal)
        assertEquals("4S", FlightEndpoint(iata = "MAD", terminal = "0").mergeMissingFrom(FlightEndpoint(iata = "MAD", terminal = "4S")).terminal)
    }

    @Test fun `hazard label comes with its reason`() {
        val airport = AirportMonitorState(iata = "DME", icao = "UUDD", cityName = "Москва", airportName = "Домодедово",
            weatherSeverity = WeatherSeverity.SEVERE, phenomena = "BR", windMs = 5, visibilityMeters = 5000, cloudCeilingMeters = 91)
        assertEquals("Дымка · Низкая облачность (~91 м)", severeWeatherReason(airport))
        assertNull(severeWeatherReason(airport.copy(weatherSeverity = WeatherSeverity.GOOD)))
    }
}
