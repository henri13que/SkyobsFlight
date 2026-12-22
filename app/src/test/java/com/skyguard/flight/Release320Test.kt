package com.skyguard.flight

import com.google.gson.JsonParser
import com.skyguard.flight.ui.itineraryRoute
import org.junit.Assert.*
import org.junit.Test

class Release320Test {
    @Test fun roundTripAndAirportChange() {
        assertEquals("TGD → IST ⇢ SAW → TGD", itineraryRoute(listOf("TGD" to "IST", "SAW" to "TGD")))
        assertEquals("TGD → IST → TGD", itineraryRoute(listOf("TGD" to "IST", "IST" to "TGD")))
    }

    @Test fun boundedJournalSkipsRepeatedUpdates() {
        var old = TrackedFlight("a", "TK1", aircraftReg = "REG0")
        repeat(30) {
            val next = old.copy(aircraftReg = "REG${it + 1}")
            old = next.copy(changes = next.revisionsSince(old))
        }
        assertEquals(24, old.changes?.size)
        assertEquals(old.changes, old.revisionsSince(old))
        assertEquals("REG30", old.changes?.last()?.after)
    }

    @Test fun ambiguousAircraftDoesNotGetAssigned() {
        val rows = sequenceOf("ABC\tabcdef\t2005", "ABC\taaaaaa\t2002")
        assertNull(uniqueRegistrationHex(rows, "ABC"))
        assertEquals("abcdef", uniqueRegistrationHex(rows.take(1), "ABC"))
        assertNull(uniqueRegistrationHex(rows, "AB"))
    }

    @Test fun directSensorsAndEstimates() {
        val row = JsonParser.parseString("""["abcdef",null,null,null,null,null,null,null,null,null,null,null,[14,null,25]]""").asJsonArray
        assertEquals(listOf(14L,25L), OpenSkyStateVectors(states = listOf(row)).stateFor("abcdef")?.sensors)
        val leg = OpenSkyDirectLeg(estArrivalAirportHorizDistance = 123)
        assertEquals(123L, leg.history().estimates?.get("estArrivalAirportHorizDistance"))
        assertEquals(leg.history().estimates, leg.inbound().estimates)
    }
}
