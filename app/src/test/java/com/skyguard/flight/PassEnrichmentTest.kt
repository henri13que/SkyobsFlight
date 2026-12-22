package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PassEnrichmentTest {
    @Test
    fun resolvesTicketPrefixesAndExtractsTextDetails() {
        assertEquals("S7 Airlines", AirlineTicketPrefix.nameFor("421"))
        assertEquals("Аэрофлот", AirlineTicketPrefix.nameFor("555"))
        assertEquals("Turkish Airlines", AirlineTicketPrefix.nameFor("235"))

        val text = """
            Электронный билет: 421-2412345678
            Посадка до 18:20 · Группа посадки: B · Выход: A12 · Терминал: C
            Багаж: 23 кг · Ручная кладь: 10 кг · Тариф: QFLEX · Бронь: ABC123
            Самостоятельная пересадка (self-transfer), потребуется забрать и сдать багаж.
        """.trimIndent()
        val res = PassTextExtractor.extract(text)
        assertNotNull(res)
        assertEquals("421-2412345678", res!!.eTicket)
        assertEquals("S7 Airlines", res.validatingCarrier)
        assertEquals("18:20", res.boardingTime)
        assertEquals("B", res.boardingGroup)
        assertEquals("23 КГ", res.baggage)
        assertEquals("10 КГ", res.carryOn)
        assertEquals("QFLEX", res.fareCode)
        assertEquals("self_transfer", res.ticketLinkType)
    }

    @Test
    fun seatHintReturnsPositionSideAndSunEstimate() {
        val hint = SeatHint.describe("14A", 55.97, 37.41, 41.27, 28.75, 1782032400000L)
        assertNotNull(hint)
        assertTrue(hint!!.contains("окно"))
        assertTrue(hint.contains("левый борт"))
        assertTrue(hint.contains("приблизительно"))
    }
}
