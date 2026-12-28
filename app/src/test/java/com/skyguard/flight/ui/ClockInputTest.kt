package com.skyguard.flight.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ClockInputTest {
    @Test fun `inserts colon after two digits and handles backspace cleanly`() {
        assertEquals("0", formatClockInput("", "0"))
        assertEquals("09:", formatClockInput("0", "09"))
        assertEquals("09:3", formatClockInput("09:", "09:3"))
        assertEquals("09:35", formatClockInput("09:3", "09:35"))
        assertEquals("09:35", formatClockInput("09:35", "09:359"))
        assertEquals("09", formatClockInput("09:", "09"))
        assertEquals("0", formatClockInput("09", "0"))
        assertEquals("14:25", formatClockInput("", "14:25"))
        assertEquals("14:25", formatClockInput("", "1425"))
    }

    @Test fun `inserts dashes in ISO date and handles backspace cleanly`() {
        assertEquals("2026-", formatIsoDateInput("202", "2026"))
        assertEquals("2026-12-", formatIsoDateInput("2026-1", "2026-12"))
        assertEquals("2026-12-28", formatIsoDateInput("2026-12-2", "2026-12-28"))
        assertEquals("2026", formatIsoDateInput("2026-", "2026"))
        assertEquals("2026-12", formatIsoDateInput("2026-12-", "2026-12"))
        assertEquals("2027-01-03", formatIsoDateInput("", "20270103"))
    }
}
