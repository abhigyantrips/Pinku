package org.winkwink.app.protocol

/**
 * Parsed hardware & firmware metadata returned by the keychain controller in response
 * to command `0xBC 0xB1`.
 */
data class BoardHardwareInfo(
    val capValueF: Double,
    val vMaxV: Double,
    val vMinV: Double,
    val efficiency: Double,
    val r1: Double,
    val r2: Double,
    val hwMode: Int,
) {
    companion object {
        val DEFAULT_TNEPD_V3 = BoardHardwareInfo(
            capValueF = 0.0066,
            vMaxV = 5.0,
            vMinV = 2.0,
            efficiency = 0.8,
            r1 = 0.0,
            r2 = 0.002,
            hwMode = 0,
        )
    }
}

data class BoardFirmwareInfo(
    val deviceName: String,
    val apiMajor: Int,
    val apiMinor: Int,
    val apiPatch: Int,
    val authRequired: Boolean,
    val bleSupported: Boolean,
    val compressFlag: Int,
    val measureFlag: Int,
    val eepromFlag: Int,
    val epdCount: Int,
    val hwMode: Int,
    val vMinTenths: Int,
    val vMaxTenths: Int,
    val capMicroFarads: Int,
    val r1TenThousandths: Int,
    val efficiencyHundredths: Int,
    val r2TenThousandths: Int,
) {
    val apiVersionString: String get() = "$apiMajor.$apiMinor.$apiPatch"

    val compressionSupported: Boolean get() = compressFlag != 0

    /** Sliding-window size (bytes) supported by the MCU's FastLZ1 decompressor. */
    val compressionWindowSize: Int get() = 1 shl (((compressFlag ushr 4) and 0x0F) + 8)

    val signalMeasureSupported: Boolean get() = measureFlag != 0
    val signalMeasureV2: Boolean get() = measureFlag >= 2
    val signalMeasureV1: Boolean get() = measureFlag == 1

    val hasEeprom: Boolean get() = (eepromFlag and 0xF0) != 0
    val eepromSizeBytes: Int get() = if (hasEeprom) (1 shl (eepromFlag and 0x0F)) shl 10 else 0

    fun supportsApiAtLeast(major: Int, minor: Int, patch: Int): Boolean {
        if (apiMajor != major) return apiMajor > major
        if (apiMinor != minor) return apiMinor > minor
        return apiPatch >= patch
    }

    fun toHardwareInfo(fallback: BoardHardwareInfo = BoardHardwareInfo.DEFAULT_TNEPD_V3): BoardHardwareInfo {
        return if (apiMinor >= 3) {
            BoardHardwareInfo(
                capValueF = capMicroFarads / 1_000_000.0,
                vMaxV = vMaxTenths / 10.0,
                vMinV = vMinTenths / 10.0,
                efficiency = efficiencyHundredths / 100.0,
                r1 = r1TenThousandths / 10_000.0,
                r2 = r2TenThousandths / 10_000.0,
                hwMode = hwMode,
            )
        } else {
            fallback
        }
    }

    companion object {
        fun parse(raw: ByteArray): BoardFirmwareInfo {
            require(raw.size >= 35) { "Firmware info response too short (${raw.size} bytes)" }

            var nameEnd = 0
            while (nameEnd < 30 && raw[nameEnd].toInt() != 0) {
                nameEnd++
            }
            val name = String(raw, 0, nameEnd, Charsets.UTF_8)
            val major = raw[30].toInt() and 0xFF
            val minor = raw[31].toInt() and 0xFF
            val patch = raw[32].toInt() and 0xFF
            val auth = raw[33].toInt() != 0
            val ble = raw[34].toInt() != 0

            if (major < 1) {
                return BoardFirmwareInfo(
                    deviceName = name,
                    apiMajor = major, apiMinor = minor, apiPatch = patch,
                    authRequired = auth, bleSupported = ble,
                    compressFlag = 0, measureFlag = 1, eepromFlag = 0, epdCount = 1,
                    hwMode = 0, vMinTenths = 50, vMaxTenths = -96, capMicroFarads = 600,
                    r1TenThousandths = 0, efficiencyHundredths = 80, r2TenThousandths = 30,
                )
            }

            fun u8(idx: Int): Int = if (idx < raw.size) raw[idx].toInt() and 0xFF else 0
            fun u32be(idx: Int): Int =
                (u8(idx) shl 24) or (u8(idx + 1) shl 16) or (u8(idx + 2) shl 8) or u8(idx + 3)

            return when (minor) {
                2, 3 -> BoardFirmwareInfo(
                    deviceName = name,
                    apiMajor = major, apiMinor = minor, apiPatch = patch,
                    authRequired = auth, bleSupported = ble,
                    compressFlag = u8(35), measureFlag = u8(36), eepromFlag = 0, epdCount = 1,
                    hwMode = 0, vMinTenths = 50, vMaxTenths = -96, capMicroFarads = 600,
                    r1TenThousandths = 0, efficiencyHundredths = 80, r2TenThousandths = 30,
                )
                4 -> BoardFirmwareInfo(
                    deviceName = name,
                    apiMajor = major, apiMinor = minor, apiPatch = patch,
                    authRequired = auth, bleSupported = ble,
                    compressFlag = u8(35), measureFlag = u8(36), eepromFlag = 0, epdCount = u8(37),
                    hwMode = u8(38), vMinTenths = u8(39), vMaxTenths = u8(40),
                    capMicroFarads = u32be(41), r1TenThousandths = u8(45),
                    efficiencyHundredths = u8(46), r2TenThousandths = u8(47),
                )
                5, 6, 7 -> BoardFirmwareInfo(
                    deviceName = name,
                    apiMajor = major, apiMinor = minor, apiPatch = patch,
                    authRequired = auth, bleSupported = ble,
                    compressFlag = u8(35), measureFlag = u8(36), eepromFlag = u8(37), epdCount = u8(38),
                    hwMode = u8(39), vMinTenths = u8(40), vMaxTenths = u8(41),
                    capMicroFarads = u32be(42), r1TenThousandths = u8(46),
                    efficiencyHundredths = u8(47), r2TenThousandths = u8(48),
                )
                else -> BoardFirmwareInfo(
                    deviceName = name,
                    apiMajor = major, apiMinor = minor, apiPatch = patch,
                    authRequired = auth, bleSupported = ble,
                    compressFlag = 0, measureFlag = 1, eepromFlag = 0, epdCount = 1,
                    hwMode = 0, vMinTenths = 50, vMaxTenths = -96, capMicroFarads = 600,
                    r1TenThousandths = 0, efficiencyHundredths = 80, r2TenThousandths = 30,
                )
            }
        }

        fun legacyDefault(bleAvailable: Boolean = false): BoardFirmwareInfo {
            val bytes = ByteArray(35)
            "TDL020AA".toByteArray(Charsets.US_ASCII).copyInto(bytes)
            bytes[30] = 1
            bytes[31] = 0
            bytes[32] = 0
            bytes[33] = 1
            bytes[34] = if (bleAvailable) 1 else 0
            return parse(bytes)
        }
    }
}
