package org.winkwink.app.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    @Test
    fun parsesFirmwareInfoV16() {
        val raw = ByteArray(49)
        "TNEPD-KEYCHAIN".toByteArray().copyInto(raw)
        raw[30] = 1
        raw[31] = 6
        raw[32] = 5
        raw[33] = 1 // auth
        raw[34] = 0 // ble
        raw[35] = 0x31 // compress flag -> upper nibble 3 -> 1 << (3+8) = 2048 B window
        raw[36] = 2 // measure v2
        raw[37] = 0x15 // eeprom: high nibble != 0, low nibble 5 -> (1 << 5) << 10 = 32768 B
        raw[38] = 1 // epdCount
        raw[39] = 0 // hwMode
        raw[40] = 20 // vMin = 2.0 V
        raw[41] = 50 // vMax = 5.0 V
        // cap = 6600 uF (0x000019C8)
        raw[42] = 0x00
        raw[43] = 0x00
        raw[44] = 0x19
        raw[45] = 0xC8.toByte()
        raw[46] = 0
        raw[47] = 80
        raw[48] = 20

        val fw = BoardFirmwareInfo.parse(raw)
        assertEquals("TNEPD-KEYCHAIN", fw.deviceName)
        assertEquals("1.6.5", fw.apiVersionString)
        assertTrue(fw.authRequired)
        assertFalse(fw.bleSupported)
        assertTrue(fw.compressionSupported)
        assertEquals(2048, fw.compressionWindowSize)
        assertTrue(fw.signalMeasureV2)
        assertTrue(fw.hasEeprom)
        assertEquals(32768, fw.eepromSizeBytes)
        assertTrue(fw.supportsApiAtLeast(1, 6, 5))
        assertFalse(fw.supportsApiAtLeast(1, 6, 6))

        val hw = fw.toHardwareInfo()
        assertEquals(0.0066, hw.capValueF, 1e-6)
        assertEquals(5.0, hw.vMaxV, 1e-6)
        assertEquals(2.0, hw.vMinV, 1e-6)
    }

    @Test
    fun detectsKeychainPanelsFromSn() {
        assertEquals("HE0154203Y", EpdCatalog.detectFromSn("00DP00q12345")?.id)
        assertEquals("HINKE0154A07A1", EpdCatalog.detectFromSn("10DP00q12345")?.id)
        assertEquals("E0154A66", EpdCatalog.detectFromSn("11DP11q12345")?.id)
        assertEquals("E0154A206", EpdCatalog.detectFromSn("12DP00q12345")?.id)
        assertEquals("T0154A01_A0", EpdCatalog.detectFromSn("23DP01q12345")?.id)
        assertNull(EpdCatalog.detectFromSn("99XX00q"))
    }

    @Test
    fun resolvesProductAuthCodes() {
        assertEquals("8200900065008900D50067006500B6", ProductAuthTable.lookup("DP11q"))
        assertEquals("000000000000000000000000000000", ProductAuthTable.lookup("DP00q"))
        assertEquals("000000000000000000000000000000", ProductAuthTable.lookup("UNKNOWN"))
        assertEquals(
            "AABBCCDDEEFF001122334455667788",
            ProductAuthTable.lookup("DP11q", "aabbccddeeff001122334455667788"),
        )
    }
}
