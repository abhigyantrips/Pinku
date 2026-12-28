package org.winkwink.app.protocol

/**
 * Offline product-batch handshake code table extracted from the vendor app's bundled
 * offline lookup table (`assets/CodeAll.txt`).
 *
 * The TNEPD controller expects a 15-byte (30-hex-char) handshake sequence via command `0xFD`
 * matched by the 5-character SN prefix (`snStr.substring(2, 7)`). Most batches use all-zeroes.
 * Zero network requests are made.
 */
object ProductAuthTable {
    const val DEFAULT_PASSWORD_HEX = "000000000000000000000000000000"

    private val BUNDLED_CODES: Map<String, String> = mapOf(
        "DP00q" to "000000000000000000000000000000",
        "DP01q" to "1A003F005C007E009100B200D400F6",
        "DP11q" to "8200900065008900D50067006500B6",
        "EC00q" to "000000000000000000000000000000",
        "EC01q" to "000000000000000000000000000000",
        "EC02q" to "000000000000000000000000000000",
        "EC03q" to "000000000000000000000000000000",
        "EC10q" to "710072000100440024004200A900CB",
        "EC21q" to "960076004A008C0007006600BA0059",
        "XK01q" to "6C005B0055002900DD00D400260062",
    )

    fun lookup(snHead: String?, customOverrideHex: String? = null): String {
        val trimmedOverride = customOverrideHex?.trim()?.replace(" ", "")
        if (!trimmedOverride.isNullOrEmpty() && trimmedOverride.length == 30 &&
            trimmedOverride.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        ) {
            return trimmedOverride.uppercase()
        }
        if (snHead != null) {
            BUNDLED_CODES[snHead]?.let { return it }
        }
        return DEFAULT_PASSWORD_HEX
    }

    fun hasKnownCode(snHead: String?): Boolean = snHead != null && BUNDLED_CODES.containsKey(snHead)

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim().replace(" ", "")
        require(clean.length % 2 == 0) { "Hex string length must be even" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
}
