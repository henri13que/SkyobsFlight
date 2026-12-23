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

        val sched = SeatHint.describe("12D", aircraftModel = "Airbus A321")!!
        assertTrue(sched.contains("проход"))
        assertTrue(sched.contains("предполагаемый борт: Airbus A321"))

        val confirmed = SeatHint.describe("12D", aircraftModel = "Embraer E195", aircraftReg = "VP-BZZ")!!
        assertTrue(confirmed.contains("окно"))
        assertTrue(confirmed.contains("подтверждено: VP-BZZ (Embraer E195)"))

        assertEquals("Зарегистрирован", BcbpCodes.passengerStatusRu("1"))
        assertEquals("Пассажир: Женщина", BcbpCodes.passengerDescriptionRu("2"))
        assertEquals("Требуется проверка на стойке", BcbpCodes.docCheckStatusRu("1"))
        assertEquals("Веб-сайт", BcbpCodes.sourceRu("W"))
        assertEquals("Мобильное приложение", BcbpCodes.sourceRu("M"))
        assertEquals("Посадочный талон", BcbpCodes.docTypeRu("B"))
    }

    @Test
    fun formatsBaggageAllowanceHumanReadable() {
        assertEquals("20 кг", formatBaggageAllowanceRu("20K"))
        assertEquals("Без багажа", formatBaggageAllowanceRu("00K"))
        assertEquals("Без багажа", formatBaggageAllowanceRu("0PC"))
        assertEquals("1 место", formatBaggageAllowanceRu("1PC"))
        assertEquals("2 места", formatBaggageAllowanceRu("2PC"))
        assertEquals("5 мест", formatBaggageAllowanceRu("5PC"))
        assertEquals("30 фунтов (≈ 14 кг)", formatBaggageAllowanceRu("30L"))
        assertEquals("23 кг", formatBaggageAllowanceRu("23 КГ"))
        assertEquals("Не указан в талоне", formatBaggageAllowanceRu(null))
        assertEquals("Не указан в талоне", formatBaggageAllowanceRu(""))
    }
}
