package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test

class WalletIdentityTest {
    @Test fun exactPassOnly() {
        val pass = BoardingPass(id = "1",rawValue = "demo",passengerName = "VOLKOVA/ANNA")
        assertTrue(pass.sameImportedPass(pass.copy(id = "2")))
        assertFalse(pass.sameImportedPass(pass.copy(rawValue = "new")))
        assertFalse(pass.sameImportedPass(pass.copy(fromIata = "TIV")))
        assertEquals("ANNA VOLKOVA", normalizedBcbpPassengerName("VOLKOVA/ANNA"))
    }
}
