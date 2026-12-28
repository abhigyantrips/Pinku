package org.winkwink.app.protocol

import org.winkwink.app.R

enum class ColorModel(val label: String) {
    BW("2-Color (Black / White)"),
    BWR("3-Color (Black / White / Red)"),
    BWRY("4-Color (Black / White / Yellow / Red)"),
    SPECTRA6("6-Color (Spectra 6)"),
}

data class PaletteSpec(
    val name: String,
    /** ARGB colors used for dithering & preview */
    val colors: IntArray,
    /** Relative distance weights per palette color (higher = less preferred) */
    val weights: FloatArray = FloatArray(colors.size) { 1.0f },
    /** Color indices written into the EPD framebuffer */
    val rawIndices: IntArray,
    /** Bits per pixel in the raw EPD framebuffer */
    val rawBitWidth: Int,
    /** Optional bit-remapped transmission indices (e.g. 6-color Spectra 6: 4bpp -> 3bpp) */
    val txIndices: IntArray? = null,
    val txBitWidth: Int = 0,
    val gamma: Float = 1.0f,
) {
    val supportsBitRemap: Boolean get() = txBitWidth > 0 && txIndices != null

    fun bitWidth(useRemap: Boolean): Int = if (useRemap && supportsBitRemap) txBitWidth else rawBitWidth

    fun colorId(argb: Int, useRemap: Boolean): Int {
        val idx = colors.indexOf(argb)
        if (idx < 0) return 0
        return if (useRemap && txIndices != null) txIndices[idx] else rawIndices[idx]
    }

    fun colorIdByIndex(index: Int, useRemap: Boolean): Int {
        return if (useRemap && txIndices != null) txIndices[index] else rawIndices[index]
    }

    fun buildRemappingTable(): IntArray {
        val txIdx = txIndices ?: return IntArray(0)
        val count = 1 shl txBitWidth
        return IntArray(count) { i ->
            if (i < rawIndices.size) (rawIndices[i] shl 8) or txIdx[i] else 0
        }
    }
}

enum class BitmapTransform {
    MIRROR_X,
    MIRROR_Y,
}

enum class DataPlane {
    BLACK_WHITE,
    RED,
    UNIFIED,
}

/**
 * High-level script commands matching the TNEPD driver script VM (`c.c`).
 */
sealed class ScriptCmd {
    data class ResetPulse(val durationMs: Int) : ScriptCmd()
    data class Delay(val durationMs: Int) : ScriptCmd()
    data class WaitBusy(val overrideLevel: Int? = null) : ScriptCmd()
    data class SpiCmd(val bytes: ByteArray) : ScriptCmd()
    data class SendImage(val dataId: Int, val plane: DataPlane) : ScriptCmd()
    data object NotifyDone : ScriptCmd()
}

data class EpdPanelSpec(
    val id: String,
    val displayName: String,
    val snCodes: List<String>,
    val colorModel: ColorModel,
    val width: Int,
    val height: Int,
    val dataTxType: Int, // 0 = unified, 1 = 2-section (BW + Red)
    val busyHigh: Boolean, // true -> expect 0x11 0x11; false -> expect 0x22 0x22
    val busyDurationNormalMs: Long,
    val busyDurationRefreshMs: Long,
    val powerProfileRawRes: Int,
    val palettes: List<PaletteSpec>,
    val transforms: List<BitmapTransform>,
    val initBlock: List<ScriptCmd>,
    val dataBlocks: List<List<ScriptCmd>>,
    val refreshBlock: List<ScriptCmd>,
    val sendNotifyDoneAfterRefresh: Boolean = false,
) {
    val busyLevelByte: Int get() = if (busyHigh) 0 else 1
}

object EpdCatalog {
    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val RED = 0xFFFF0000.toInt()
    private const val YELLOW = 0xFFFFFF00.toInt()
    private const val BLUE = 0xFF0000FF.toInt()
    private const val GREEN = 0xFF00FF00.toInt()

    private fun b(vararg ints: Int): ByteArray = ByteArray(ints.size) { ints[it].toByte() }

    val PALETTE_BW = PaletteSpec(
        name = "Black & White",
        colors = intArrayOf(BLACK, WHITE),
        rawIndices = intArrayOf(0, 1),
        rawBitWidth = 1,
    )

    val PALETTE_BWR = PaletteSpec(
        name = "3-Color (B/W/R)",
        colors = intArrayOf(BLACK, WHITE, RED),
        rawIndices = intArrayOf(1, 0, 0),
        rawBitWidth = 1,
    )

    val PALETTE_BWRY = PaletteSpec(
        name = "4-Color (B/W/Y/R)",
        colors = intArrayOf(BLACK, WHITE, YELLOW, RED),
        rawIndices = intArrayOf(0, 1, 2, 3),
        rawBitWidth = 2,
    )

    val PALETTE_BWR_4C = PaletteSpec(
        name = "3-Color on 4C (B/W/R)",
        colors = intArrayOf(BLACK, WHITE, RED),
        rawIndices = intArrayOf(0, 1, 3),
        rawBitWidth = 2,
    )

    val PALETTE_SPECTRA6_DEFAULT = PaletteSpec(
        name = "Spectra 6 (Default)",
        colors = intArrayOf(BLACK, WHITE, YELLOW, RED, BLUE, GREEN),
        weights = floatArrayOf(1.0f, 1.0f, 1.5f, 1.0f, 1.0f, 1.0f),
        rawIndices = intArrayOf(0, 1, 2, 3, 5, 6),
        rawBitWidth = 4,
        txIndices = intArrayOf(0, 1, 2, 3, 5, 6),
        txBitWidth = 3,
        gamma = 1.1f,
    )

    val PALETTE_SPECTRA6_PHOTO = PaletteSpec(
        name = "Spectra 6 (Photo)",
        colors = intArrayOf(BLACK, WHITE, 0xFFFFEC13.toInt(), 0xFF830000.toInt(), 0xFF0246DC.toInt(), 0xFF1F4E1E.toInt()),
        weights = floatArrayOf(1.0f, 1.0f, 1.5f, 1.0f, 1.0f, 1.0f),
        rawIndices = intArrayOf(0, 1, 2, 3, 5, 6),
        rawBitWidth = 4,
        txIndices = intArrayOf(0, 1, 2, 3, 5, 6),
        txBitWidth = 3,
        gamma = 1.2f,
    )

    // 1.54" 4-Color Keychain (200x200) — Default LaiTuShow model
    val E0154A66 = EpdPanelSpec(
        id = "E0154A66",
        displayName = "1.54\" 4-Color (E0154A66)",
        snCodes = listOf("11", "3131"),
        colorModel = ColorModel.BWRY,
        width = 200,
        height = 200,
        dataTxType = 0,
        busyHigh = true,
        busyDurationNormalMs = 0L,
        busyDurationRefreshMs = 20_000L,
        powerProfileRawRes = R.raw.power_hinke0154a07a1,
        palettes = listOf(PALETTE_BWRY, PALETTE_BWR_4C),
        transforms = emptyList(),
        initBlock = listOf(
            ScriptCmd.Delay(100),
            ScriptCmd.ResetPulse(100),
            ScriptCmd.WaitBusy(),
            ScriptCmd.Delay(100),
            ScriptCmd.SpiCmd(b(0x00, 0xCF, 0x09)),
            ScriptCmd.SpiCmd(b(0x01, 0x07)),
            ScriptCmd.SpiCmd(b(0x03, 0x10, 0x54, 0x44)),
            ScriptCmd.SpiCmd(b(0x06, 0x40, 0x00, 0x00)),
            ScriptCmd.SpiCmd(b(0x30, 0x08)),
            ScriptCmd.SpiCmd(b(0x50, 0x37)),
            ScriptCmd.SpiCmd(b(0x60, 0x03, 0x03)),
            ScriptCmd.SpiCmd(b(0x61, 0x00, 0xC8, 0x00, 0xC8)),
            ScriptCmd.SpiCmd(b(0x65, 0x00, 0x00, 0x00)),
            ScriptCmd.SpiCmd(b(0xE7, 0x1C)),
            ScriptCmd.SpiCmd(b(0xE9, 0x01)),
            ScriptCmd.SpiCmd(b(0xFF, 0xA5)),
            ScriptCmd.SpiCmd(b(0xEF, 0x03, 0x2C, 0x07, 0x20, 0x07, 0x10, 0x09, 0x21)),
            ScriptCmd.SpiCmd(b(0xDC, 0x01)),
            ScriptCmd.SpiCmd(b(0xDD, 0x06)),
            ScriptCmd.SpiCmd(b(0xDE, 0x46)),
            ScriptCmd.SpiCmd(b(0xDA, 0x00)),
            ScriptCmd.SpiCmd(b(0xE8, 0x00)),
            ScriptCmd.SpiCmd(b(0xFF, 0xE3)),
        ),
        dataBlocks = listOf(
            listOf(
                ScriptCmd.SpiCmd(b(0x10)),
                ScriptCmd.SendImage(1, DataPlane.UNIFIED),
            )
        ),
        refreshBlock = listOf(
            ScriptCmd.SpiCmd(b(0x04)),
            ScriptCmd.WaitBusy(),
            ScriptCmd.SpiCmd(b(0x12, 0x00)),
            ScriptCmd.WaitBusy(),
            ScriptCmd.SpiCmd(b(0x02, 0x00)),
            ScriptCmd.WaitBusy(),
            ScriptCmd.SpiCmd(b(0x07, 0xA5)),
        ),
    )

    // 1.54" 3-Color L Keychain (152x152)
    val HE0154203Y = EpdPanelSpec(
        id = "HE0154203Y",
        displayName = "1.54\" 3-Color L (HE0154203Y)",
        snCodes = listOf("00", "3030"),
        colorModel = ColorModel.BWR,
        width = 152,
        height = 152,
        dataTxType = 1,
        busyHigh = false,
        busyDurationNormalMs = 0L,
        busyDurationRefreshMs = 20_000L,
        powerProfileRawRes = R.raw.power_he0154203y,
        palettes = listOf(PALETTE_BWR, PALETTE_BW),
        transforms = listOf(BitmapTransform.MIRROR_Y),
        initBlock = listOf(
            ScriptCmd.ResetPulse(50),
            ScriptCmd.SpiCmd(b(0x12)),
            ScriptCmd.WaitBusy(),
            ScriptCmd.SpiCmd(b(0x01, 0x97, 0x00, 0x00)),
            ScriptCmd.SpiCmd(b(0x11, 0x01)),
            ScriptCmd.SpiCmd(b(0x44, 0x00, 0x12)),
            ScriptCmd.SpiCmd(b(0x45, 0x97, 0x00, 0x00, 0x00)),
            ScriptCmd.SpiCmd(b(0x3C, 0x05)),
            ScriptCmd.SpiCmd(b(0x21, 0x00, 0x80)),
            ScriptCmd.Delay(100),
        ),
        dataBlocks = listOf(
            listOf(
                ScriptCmd.SpiCmd(b(0x4E, 0x00)),
                ScriptCmd.SpiCmd(b(0x4F, 0x97, 0x00)),
                ScriptCmd.SpiCmd(b(0x24)),
                ScriptCmd.SendImage(1, DataPlane.BLACK_WHITE),
            ),
            listOf(
                ScriptCmd.SpiCmd(b(0x4E, 0x00)),
                ScriptCmd.SpiCmd(b(0x4F, 0x97, 0x00)),
                ScriptCmd.SpiCmd(b(0x26)),
                ScriptCmd.SendImage(2, DataPlane.RED),
            ),
        ),
        refreshBlock = listOf(
            ScriptCmd.SpiCmd(b(0x22, 0xF7)),
            ScriptCmd.Delay(100),
            ScriptCmd.SpiCmd(b(0x20)),
            ScriptCmd.WaitBusy(),
        ),
    )

    // 1.54" 3-Color H Keychain (200x200)
    val HINKE0154A07A1 = EpdPanelSpec(
        id = "HINKE0154A07A1",
        displayName = "1.54\" 3-Color H (HINK-E0154A07)",
        snCodes = listOf("10", "3130"),
        colorModel = ColorModel.BWR,
        width = 200,
        height = 200,
        dataTxType = 1,
        busyHigh = false,
        busyDurationNormalMs = 0L,
        busyDurationRefreshMs = 15_000L,
        powerProfileRawRes = R.raw.power_hinke0154a07a1,
        palettes = listOf(PALETTE_BWR, PALETTE_BW),
        transforms = emptyList(),
        initBlock = listOf(
            ScriptCmd.ResetPulse(50),
            ScriptCmd.SpiCmd(b(0x01, 0xC7, 0x00, 0x01)),
            ScriptCmd.SpiCmd(b(0x11, 0x01)),
            ScriptCmd.SpiCmd(b(0x44, 0x00, 0x18)),
            ScriptCmd.SpiCmd(b(0x45, 0xC7, 0x00, 0x00, 0x00)),
            ScriptCmd.SpiCmd(b(0x02, 0x3C, 0x05)),
            ScriptCmd.SpiCmd(b(0x02, 0x18, 0x80)),
            ScriptCmd.Delay(100),
        ),
        dataBlocks = listOf(
            listOf(
                ScriptCmd.SpiCmd(b(0x4E, 0x00)),
                ScriptCmd.SpiCmd(b(0x4F, 0xC7, 0x00)),
                ScriptCmd.SpiCmd(b(0x24)),
                ScriptCmd.SendImage(1, DataPlane.BLACK_WHITE),
            ),
            listOf(
                ScriptCmd.SpiCmd(b(0x4E, 0x00)),
                ScriptCmd.SpiCmd(b(0x4F, 0xC7, 0x00)),
                ScriptCmd.SpiCmd(b(0x26)),
                ScriptCmd.SendImage(2, DataPlane.RED),
            ),
        ),
        refreshBlock = listOf(
            ScriptCmd.SpiCmd(b(0x22, 0xF7)),
            ScriptCmd.Delay(100),
            ScriptCmd.SpiCmd(b(0x20)),
            ScriptCmd.WaitBusy(),
        ),
    )

    // 1.54" 2-Color B/W Fast Keychain (200x200)
    val E0154A206 = EpdPanelSpec(
        id = "E0154A206",
        displayName = "1.54\" Black & White F (E0154A206)",
        snCodes = listOf("12", "3132"),
        colorModel = ColorModel.BW,
        width = 200,
        height = 200,
        dataTxType = 0,
        busyHigh = false,
        busyDurationNormalMs = 0L,
        busyDurationRefreshMs = 15_000L,
        powerProfileRawRes = R.raw.power_e0154a206,
        palettes = listOf(PALETTE_BW),
        transforms = listOf(BitmapTransform.MIRROR_Y),
        initBlock = listOf(
            ScriptCmd.Delay(10),
            ScriptCmd.ResetPulse(100),
            ScriptCmd.WaitBusy(),
            ScriptCmd.Delay(10),
            ScriptCmd.SpiCmd(b(0x01, 0xC7, 0x00, 0x00)),
            ScriptCmd.SpiCmd(b(0x11, 0x01)),
            ScriptCmd.SpiCmd(b(0x44, 0x00, 0x18)),
            ScriptCmd.SpiCmd(b(0x45, 0xC7, 0x00, 0x00, 0x00)),
            ScriptCmd.SpiCmd(b(0x3C, 0x05)),
            ScriptCmd.SpiCmd(b(0x21, 0x00)),
            ScriptCmd.Delay(10),
        ),
        dataBlocks = listOf(
            listOf(
                ScriptCmd.SpiCmd(b(0x4E, 0x00)),
                ScriptCmd.SpiCmd(b(0x4F, 0xC7, 0x00)),
                ScriptCmd.SpiCmd(b(0x24)),
                ScriptCmd.SendImage(1, DataPlane.UNIFIED),
            ),
            listOf(
                ScriptCmd.SpiCmd(b(0x20)),
                ScriptCmd.SendImage(1, DataPlane.UNIFIED),
            ),
        ),
        refreshBlock = listOf(
            ScriptCmd.SpiCmd(b(0x3C, 0x80)),
            ScriptCmd.WaitBusy(),
            ScriptCmd.SpiCmd(b(0x18, 0x80)),
            ScriptCmd.WaitBusy(),
            ScriptCmd.SpiCmd(b(0x22, 0xF7)),
            ScriptCmd.WaitBusy(),
        ),
    )

    // 1.54" 6-Color Spectra 6 Keychain (240x240)
    val T0154A01_A0 = EpdPanelSpec(
        id = "T0154A01_A0",
        displayName = "1.54\" 6-Color Spectra 6 (T0154A01)",
        snCodes = listOf("23"),
        colorModel = ColorModel.SPECTRA6,
        width = 240,
        height = 240,
        dataTxType = 0,
        busyHigh = true,
        busyDurationNormalMs = 0L,
        busyDurationRefreshMs = 35_000L,
        powerProfileRawRes = R.raw.power_hinke0154a07a1,
        palettes = listOf(PALETTE_SPECTRA6_DEFAULT, PALETTE_SPECTRA6_PHOTO),
        transforms = emptyList(),
        initBlock = listOf(
            ScriptCmd.Delay(100),
            ScriptCmd.ResetPulse(100),
            ScriptCmd.WaitBusy(),
            ScriptCmd.Delay(100),
            ScriptCmd.SpiCmd(b(0x4D, 0x78)),
            ScriptCmd.SpiCmd(b(0xE9, 0x01)),
            ScriptCmd.WaitBusy(),
        ),
        dataBlocks = listOf(
            listOf(
                ScriptCmd.SpiCmd(b(0x10)),
                ScriptCmd.SendImage(1, DataPlane.UNIFIED),
            )
        ),
        refreshBlock = listOf(
            ScriptCmd.SpiCmd(b(0x04)),
            ScriptCmd.WaitBusy(),
            ScriptCmd.SpiCmd(b(0x12, 0x00)),
            ScriptCmd.WaitBusy(),
            ScriptCmd.SpiCmd(b(0x02, 0x00)),
            ScriptCmd.WaitBusy(),
            ScriptCmd.SpiCmd(b(0x07, 0xA5)),
        ),
    )

    val ALL_PANELS: List<EpdPanelSpec> = listOf(
        E0154A66,
        HE0154203Y,
        HINKE0154A07A1,
        E0154A206,
        T0154A01_A0,
    )

    fun byId(id: String): EpdPanelSpec = ALL_PANELS.firstOrNull { it.id == id } ?: E0154A66

    /**
     * Recognizes a 1.54" keychain panel from the ASCII SN string read from NfcA pages 24 & 28.
     * E.g. `11DP11q...` -> prefix `11`, family `DP` -> `E0154A66`.
     */
    fun detectFromSn(snAscii: String): EpdPanelSpec? {
        if (snAscii.length < 4) return null
        val code = snAscii.substring(0, 2)
        val family = snAscii.substring(2, 4)
        if (family != "DP") return null
        return ALL_PANELS.firstOrNull { code in it.snCodes }
    }

    /** Fallback recognition from the raw 4-hex-char UID prefix. */
    fun detectFromUidHex(uidHex: String): EpdPanelSpec? {
        if (uidHex.length < 4) return null
        val prefix = uidHex.substring(0, 4).uppercase()
        return ALL_PANELS.firstOrNull { prefix in it.snCodes }
    }
}
