package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookingTextParserTest {

    @Test
    fun parsesRussianConfirmation() {
        val sample = """
            Маршрутная квитанция
            Код бронирования: ab12cd
            Электронный билет: 555-1234567890
            Рейс SU 2404 SVO - FCO
            Итого к оплате: 24 500 ₽
        """.trimIndent()
        val parsed = BookingTextParser.parse(sample)
        assertTrue(parsed.hasAny)
        assertEquals("AB12CD", parsed.pnr)
        assertEquals("555-1234567890", parsed.ticketNumber)
        assertEquals("SVO → FCO", parsed.route)
        assertEquals("SU2404", parsed.flightNumber)
        assertEquals("24 500 ₽", parsed.price)
    }

    @Test
    fun parsesEnglishConfirmation() {
        val sample = "Booking reference: XYZ987. E-ticket 235-9876543210. Flight TK414 IST -> LED. Total €310."
        val parsed = BookingTextParser.parse(sample)
        assertEquals("XYZ987", parsed.pnr)
        assertEquals("235-9876543210", parsed.ticketNumber)
        assertEquals("IST → LED", parsed.route)
        assertEquals("TK414", parsed.flightNumber)
        assertEquals("€310", parsed.price)
    }

    @Test
    fun parsesRussianCitiesWithParenIataBare13DigitTicketAndBaggage() {
        val sample = """
            Подтверждение бронирования: KLM789
            Маршрут: Москва (SVO) — Рим (FCO)
            Дата: 29.12.2026
            Билет 5551234567890
            Багаж: 1 место до 23 кг + ручная кладь 10 кг
            Итого: 31 200 руб.
        """.trimIndent()
        val parsed = BookingTextParser.parse(sample)
        assertTrue(parsed.hasAny)
        assertEquals("KLM789", parsed.pnr)
        assertEquals("5551234567890", parsed.ticketNumber)
        assertEquals("SVO → FCO", parsed.route)
        assertTrue(parsed.baggageFare.orEmpty().contains("23"))
        assertEquals("31 200 руб", parsed.price)
    }

    @Test
    fun returnsEmptyForNoise() {
        assertFalse(BookingTextParser.parse("hello world").hasAny)
    }
}
