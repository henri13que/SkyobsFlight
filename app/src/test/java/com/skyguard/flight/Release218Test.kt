package com.skyguard.flight

import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Release218Test {
    @Test fun sharedBrands() {
        listOf("RK", "RUK", "RYR").forEach { assertEquals(carrierPalette("FR", null), carrierPalette(it, null)) }
        listOf("5W", "W4", "W9", "WUK").forEach { assertEquals(carrierPalette("W6", null), carrierPalette(it, null)) }
        assertEquals("FR", boardingBrand("RR", "Ryanair Sun"))
        assertEquals("RR", boardingBrand("RR", "Buzz"))
        assertEquals("U2", boardingBrand("EJU", null))
        assertEquals("LA", boardingBrand("LP", null))
        assertEquals("HV", boardingBrand("TO", null))
        assertEquals("AK", boardingBrand("FD", null))
    }

    @Test fun palettes() {
        assertEquals(carrierPalette("W6", null), carrierPalette("wzz", null))
        assertEquals(0xFFF1C933L, carrierPalette("FR", null)?.accent)
        assertNull(carrierPalette("4O", null))
        assertNull(carrierPalette("4O", "Interjet"))
        assertNotNull(carrierPalette("4O", "Air Montenegro"))
    }

    @Test fun localMidnight() {
        val hours = OpenMeteoHourly(time = listOf("2026-01-02T00:00", "2026-01-02T01:00"),
            temperature = listOf(4.8), precipitationProbability = listOf(0.0, 72.0))
        val weather = BoardingAirportWeather(null, hours, "Europe/Paris", null)
        val time = Instant.parse("2026-01-01T23:20:00Z")
        assertEquals(ArrivalForecast(5, 72), weather.atArrival(time))
        assertNull(weather.copy(forecastZone = null).atArrival(time))
        assertNull(weather.atArrival(time.plusSeconds(7200)))
    }

    @Test fun ambiguousHour() {
        val hours = OpenMeteoHourly(time = listOf("2026-10-25T02:00"), temperature = listOf(3.0))
        assertNull(BoardingAirportWeather(null, hours, "Europe/Paris", null)
            .atArrival(Instant.parse("2026-10-25T00:20:00Z")))
    }

    @Test fun manualBoard() = runBlocking {
        var calls = 0
        var level = ProviderQuota.LOW
        val date = "2026-01-01"
        val row = AdbFidsItemDto(number = "FR123", movement = AdbMovementDto(
            scheduledTime = AdbTimeDto(utc = "2026-01-01T12:00:00Z")))
        val provider = AeroBoardProvider({ level }, {
            calls++
            Fetch(AdbFidsResponseDto(listOf(row, row), listOf(row)))
        }, { "error" }, { "UTC" }, { Instant.parse("2026-01-01T11:00:00Z").toEpochMilli() })
        assertNull(provider.board("LHR", date, true, 0).value)
        level = ProviderQuota.NORMAL
        assertNull(provider.board("LHR", "2026-01-02", true, 0).value)
        assertNull(provider.board("LED", date, true, 0).value)
        assertEquals(0, calls)
        assertTrue(provider.board("LGW", date, true, 0).value!!.items.single().fromAeroBoard)
        assertEquals(1, provider.board("LGW", date, false, 0).value!!.items.size)
        assertEquals(1, calls)
    }
}
