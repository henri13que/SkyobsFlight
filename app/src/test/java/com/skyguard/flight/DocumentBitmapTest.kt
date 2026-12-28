package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentBitmapTest {
    @Test fun extremePageAspectRatios() {
        assertEquals(340 to 3400, documentBitmapSize(600,6000,2400,3400))
        assertEquals(2400 to 240, documentBitmapSize(6000,600,2400,3400))
    }
}
