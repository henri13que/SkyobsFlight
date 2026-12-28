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
}
