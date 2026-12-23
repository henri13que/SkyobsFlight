package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BaggageModelsTest {
    @Test
    fun parseBagTagDecodesTenAndNineDigitIataPlates() {
        val tk = parseBagTag("0235 123456")
        assertNotNull(tk)
        assertEquals("0235123456", tk?.plate)
        assertEquals("235", tk?.airlineCode)
        assertEquals("123456", tk?.serial)
        assertEquals("Turkish Airlines", tk?.airlineName)
        assertEquals("0235 123456", tk?.formattedPlate)

        val su = parseBagTag("555-987654")
        assertNotNull(su)
        assertEquals("0555987654", su?.plate)
        assertEquals("Аэрофлот", su?.airlineName)

        assertNull(parseBagTag("12345"))
        assertNull(parseBagTag("0000123456"))
    }

    @Test
    fun formatBaggageAllowanceSupportsMultipliersAndNoBagAliases() {
        assertEquals("2 × 23 кг (46 кг)", formatBaggageAllowance("2x23KG", english = false))
        assertEquals("2 × 23 kg (46 kg)", formatBaggageAllowance("2×23k", english = true))
        assertEquals("2 места", formatBaggageAllowance("2x1PC", english = false))
        assertEquals("2 pieces", formatBaggageAllowance("2P", english = true))
        assertEquals("Без багажа", formatBaggageAllowance("NIL", english = false))
        assertEquals("No checked bag", formatBaggageAllowance("NONE", english = true))
        assertEquals("50 lb (≈ 23 kg)", formatBaggageAllowance("50LB", english = true))
    }

    @Test
    fun baggageRulesCoversMajorCarriersAndWeightTotalsAreAccurate() {
        assertTrue(baggageRulesFor("VJ775").orEmpty().contains("vietjetair"))
        assertTrue(baggageRulesFor("W61336").orEmpty().contains("wizzair"))
        assertEquals(
            30.5,
            BaggageStore.totalWeightKg(
                listOf(
                    BaggageItem(passId = "p1", weightKg = 18.4),
                    BaggageItem(passId = "p1", weightKg = 12.1),
                    BaggageItem(passId = "p1", weightKg = null),
                ),
            ),
            0.001,
        )
        assertEquals(BaggageStatus.IN_TRANSIT, BaggageStatus.DROPPED.next())
        assertEquals(BaggageStatus.RECEIVED, BaggageStatus.DELAYED.next())
    }
}
