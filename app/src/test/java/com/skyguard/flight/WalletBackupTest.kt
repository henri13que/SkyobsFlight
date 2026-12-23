package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WalletBackupTest {
    @Test
    fun encodeAndDecodeRoundTripCrossPlatformBundle() {
        val original = WalletBackupBundle(
            baggageItems = listOf(
                BaggageItem(
                    id = "b1",
                    passId = "p1",
                    kind = BaggageKind.CHECKED,
                    status = BaggageStatus.IN_TRANSIT,
                    label = "Black Samsonite",
                    tagNumber = "0235123456",
                    weightKg = 19.5,
                    notes = "Fragile",
                ),
            ),
            loungeCards = listOf(
                ProfileLoungeCode(id = "l1", service = "LoungeKey", rawValue = "LK-123456", format = BarcodeDisplayFormat.QR),
            ),
            travelWalletItems = listOf(
                TravelWalletItem(id = "t1", kind = TravelWalletKind.INSURANCE, title = "Travel Insurance", phone = "+79990000000"),
            ),
        )
        val encrypted = WalletBackup.encode(original, "сильный-пароль-2026")
        assertEquals("SkyWal01", encrypted.copyOfRange(0, 8).toString(Charsets.UTF_8))

        val restored = WalletBackup.decode(encrypted, "сильный-пароль-2026")
        assertEquals(1, restored.baggageItems.size)
        assertEquals(BaggageKind.CHECKED, restored.baggageItems[0].kind)
        assertEquals(BaggageStatus.IN_TRANSIT, restored.baggageItems[0].status)
        assertEquals("0235123456", restored.baggageItems[0].tagNumber)
        assertEquals(19.5, restored.baggageItems[0].weightKg ?: 0.0, 0.001)
        assertEquals("LoungeKey", restored.loungeCards[0].service)
        assertEquals(TravelWalletKind.INSURANCE, restored.travelWalletItems[0].kind)

        assertThrows(Exception::class.java) {
            WalletBackup.decode(encrypted, "wrong-password-123")
        }
    }
}
