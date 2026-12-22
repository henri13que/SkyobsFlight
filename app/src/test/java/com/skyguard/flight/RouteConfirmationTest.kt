package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test

class RouteConfirmationTest {
    @Test fun exactCodeRequiresSelectionAndEditingInvalidatesIt() {
        val raw = ScheduleState(date = "2026-12-13").editRoute("TGD", "IST")
        assertNull(raw.selectedOrigin())
        assertNull(raw.selectedDestination())
        val picked = raw.editRoute("TGD", null, true).editRoute(null, "IST", true)
        assertEquals("TGD", picked.selectedOrigin()?.iata)
        assertEquals("IST", picked.selectedDestination()?.iata)
        val edited = picked.editRoute(null, "IS").editRoute(null, "IST")
        assertNull(edited.selectedDestination())
        assertEquals("TGD", edited.selectedOrigin()?.iata)
        val swapped = edited.reversedRoute()
        assertNull(swapped.selectedOrigin())
        assertEquals("TGD", swapped.selectedDestination()?.iata)
        assertEquals(picked, picked.reversedRoute().reversedRoute())
    }

    @Test fun searchStillRanksExactCodesFirst() {
        assertEquals("TGD", AviationRegistry.searchAirports("TGD", true).first().iata)
        assertEquals("IST", AviationRegistry.searchAirports("IST", true).first().iata)
    }
}
