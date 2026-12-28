package org.winkwink.app.protocol

import android.content.Context
import android.graphics.Bitmap
import android.nfc.Tag
import android.nfc.tech.NfcA
import android.os.SystemClock
import org.winkwink.app.imaging.EpdImageEncoder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.CRC32
import kotlin.math.min

data class TagDiagnostics(
    val uidHex: String,
    val firmware: BoardFirmwareInfo,
    val snAscii: String,
    val snHead: String?,
    val detectedPanel: EpdPanelSpec?,
    val hasKnownAuthCode: Boolean,
)

interface FlashProgressListener {
    fun onStatus(message: String)
    fun onProgress(percent: Int)
    fun onSignal(percent: Int)
    fun onTagIdentified(diag: TagDiagnostics)
    fun onLog(line: String)
}

/**
 * Clean-room Kotlin implementation of the complete TNEPD NFC e-ink flashing protocol.
 */
class EpdFlasher(
    private val context: Context,
    private val cancelled: AtomicBoolean = AtomicBoolean(false),
) {
    private val signalMinThreshold = 39
    private val signalGoodCountRequired = 10
    private val signalMeasureLimitMs = 10_000L

    fun inspectTag(tag: Tag, onLog: ((String) -> Unit)? = null): TagDiagnostics {
        val nfcA = NfcA.get(tag) ?: throw ProtocolException("Tag does not support NFC-A (ISO 14443-3A)")
        val uidHex = ProductAuthTable.bytesToHex(tag.id)
        NfcTransport(nfcA, cancelled, onLog).use { transport ->
            transport.connect()
            val fw = readFirmwareInfo(transport, onLog)
            val sn = readSnAscii(transport, fw, preferKeychainPages = true, onLog = onLog)
            val snHead = if (sn.length >= 7) sn.substring(2, 7) else null
            val detected = EpdCatalog.detectFromSn(sn) ?: EpdCatalog.detectFromUidHex(uidHex)
            return TagDiagnostics(
                uidHex = uidHex,
                firmware = fw,
                snAscii = sn,
                snHead = snHead,
                detectedPanel = detected,
                hasKnownAuthCode = ProductAuthTable.hasKnownCode(snHead),
            )
        }
    }

    /**
     * Flashes an image to the connected NFC-A e-ink keychain.
     *
     * [bitmapProvider] receives the active [EpdPanelSpec] (auto-detected from the tag if recognized,
     * otherwise [selectedPanel]) and returns the palette-quantized [Bitmap] and active [PaletteSpec].
     * This lets the flasher seamlessly adapt if the user taps a different keychain model!
     */
    fun flashImage(
        tag: Tag,
        selectedPanel: EpdPanelSpec,
        customPasswordHex: String?,
        skipSignalWait: Boolean,
        bitmapProvider: (EpdPanelSpec) -> Pair<Bitmap, PaletteSpec>,
        listener: FlashProgressListener,
    ): TagDiagnostics {
        val nfcA = NfcA.get(tag) ?: throw ProtocolException("Tag does not support NFC-A (ISO 14443-3A)")
        val uidHex = ProductAuthTable.bytesToHex(tag.id)
        val startTime = System.currentTimeMillis()

        NfcTransport(nfcA, cancelled, listener::onLog).use { transport ->
            transport.connect()

            // 1. Read board firmware info (0xBC 0xB1)
            listener.onStatus("Reading keychain info…")
            listener.onProgress(2)
            val fw = readFirmwareInfo(transport, listener::onLog)
            val hw = fw.toHardwareInfo()
            listener.onLog(
                "FW: ${fw.deviceName} API ${fw.apiVersionString} " +
                    "compress=${fw.compressionSupported}(win=${fw.compressionWindowSize}B) " +
                    "measure=${fw.measureFlag} eeprom=${fw.eepromSizeBytes}B"
            )

            // 2. Read product SN from raw NfcA memory pages 24 & 28
            listener.onStatus("Identifying screen model…")
            val sn = readSnAscii(transport, fw, preferKeychainPages = true, onLog = listener::onLog)
            val snHead = if (sn.length >= 7) sn.substring(2, 7) else null
            val detectedPanel = EpdCatalog.detectFromSn(sn) ?: EpdCatalog.detectFromUidHex(uidHex)
            val activePanel = detectedPanel ?: selectedPanel

            val diag = TagDiagnostics(
                uidHex = uidHex,
                firmware = fw,
                snAscii = sn,
                snHead = snHead,
                detectedPanel = detectedPanel,
                hasKnownAuthCode = ProductAuthTable.hasKnownCode(snHead),
            )
            listener.onTagIdentified(diag)
            listener.onLog("SN: '$sn' (prefix=$snHead) -> panel=${activePanel.id}")

            // Prepare quantized bitmap for the exact active panel
            val (ditheredBitmap, palette) = bitmapProvider(activePanel)

            // 3. Optional NFC signal / power-harvesting check (0xBD 0x57 / 0xBD 0x51)
            if (fw.signalMeasureSupported && !skipSignalWait) {
                listener.onStatus("Checking NFC signal strength…")
                measureSignal(transport, fw, hw, activePanel, listener)
                SystemClock.sleep(10L)
            }

            // 4. Handshake password verification (0xFD <15 bytes>)
            listener.onStatus("Authenticating…")
            listener.onProgress(8)
            val pwdHex = ProductAuthTable.lookup(snHead, customPasswordHex)
            verifyPassword(transport, pwdHex, listener::onLog)

            // 5. Encode + compress image planes & execute EPD script
            listener.onStatus("Encoding image…")
            listener.onProgress(10)
            val useBitRemap = fw.supportsApiAtLeast(1, 6, 1) && palette.supportsBitRemap
            val transformed = EpdImageEncoder.applyTransforms(ditheredBitmap, activePanel.transforms)
            try {
                val useEeprom = shouldUseEeprom(fw, activePanel, palette, useBitRemap)
                if (useEeprom) {
                    listener.onLog("Using EEPROM script mode (${fw.eepromSizeBytes} B available)")
                    executeEepromMode(transport, fw, activePanel, palette, transformed, useBitRemap, listener)
                } else {
                    executeDirectMode(transport, fw, activePanel, palette, transformed, useBitRemap, listener)
                }
            } finally {
                if (transformed !== ditheredBitmap) {
                    transformed.recycle()
                }
            }

            val elapsedSec = (System.currentTimeMillis() - startTime) / 1000.0
            listener.onProgress(100)
            listener.onStatus("Done in ${"%.1f".format(elapsedSec)}s!")
            listener.onLog("Flash succeeded in ${"%.2f".format(elapsedSec)}s")
            return diag
        }
    }

    private fun readFirmwareInfo(transport: NfcTransport, onLog: ((String) -> Unit)?): BoardFirmwareInfo {
        transport.resetPacing()
        val session = transport.newFramedSession()
        var parsed: BoardFirmwareInfo? = null
        var emptyResp = false

        val ok = session.runWithRetry(retries = 2, delayMs = 100L) {
            val resp = session.exchange(byteArrayOf(0xBC.toByte(), 0xB1.toByte()))
            if (resp.size >= 35) {
                parsed = BoardFirmwareInfo.parse(resp)
                true
            } else if (resp.isEmpty()) {
                emptyResp = true
                true
            } else {
                false
            }
        }

        if (ok && parsed != null) return parsed!!
        if (emptyResp) {
            onLog?.invoke("Legacy board (empty 0xBC 0xB1 response), using TDL020AA defaults")
            return BoardFirmwareInfo.legacyDefault()
        }
        throw ProtocolException("Failed to read keychain firmware info. Keep phone steady on the keychain.")
    }

    private fun readSnAscii(
        transport: NfcTransport,
        fw: BoardFirmwareInfo,
        preferKeychainPages: Boolean,
        onLog: ((String) -> Unit)?,
    ): String {
        val usePage24 = preferKeychainPages || fw.supportsApiAtLeast(1, 6, 5)
        val p1Cmd = if (usePage24) byteArrayOf(0x30, 24, 0x00) else byteArrayOf(0x30, 32, 0x00)
        val p2Cmd = if (usePage24) byteArrayOf(0x30, 28, 0x00) else byteArrayOf(0x30, 36, 0x00)

        return try {
            val r1 = transport.transceiveRaw(p1Cmd, maxRetries = 3)
            val r2 = transport.transceiveRaw(p2Cmd, maxRetries = 3)
            val sb = StringBuilder()
            for (b in r1) {
                val v = b.toInt() and 0xFF
                if (v in 32..126) sb.append(v.toChar())
            }
            val takeR2 = min(3, r2.size)
            for (i in 0 until takeR2) {
                val v = r2[i].toInt() and 0xFF
                if (v in 32..126) sb.append(v.toChar())
            }
            sb.toString()
        } catch (e: IOException) {
            onLog?.invoke("Warning: could not read SN pages (${e.message})")
            ""
        }
    }

    private fun measureSignal(
        transport: NfcTransport,
        fw: BoardFirmwareInfo,
        hw: BoardHardwareInfo,
        panel: EpdPanelSpec,
        listener: FlashProgressListener,
    ) {
        transport.resetPacing()
        val session = transport.newFramedSession()
        val startMs = System.currentTimeMillis()
        val profile = if (fw.signalMeasureV2) PowerProfile.loadFromRaw(context, panel.powerProfileRawRes) else null
        var goodStreak = 0
        val v1History = IntArray(20)
        var v1Idx = 0

        while (!cancelled.get()) {
            val cmd = if (fw.signalMeasureV2) byteArrayOf(0xBD.toByte(), 0x57) else byteArrayOf(0xBD.toByte(), 0x51)
            session.runWithRetry(retries = 3, delayMs = 100L) {
                val resp = session.exchange(cmd)
                if (resp.size < 4 || resp[0] != 0x01.toByte() || resp[1] != 0x01.toByte()) {
                    return@runWithRetry false
                }
                val body = resp.copyOfRange(2, resp.size)
                if (fw.signalMeasureV2 && body.size >= 11 && profile != null) {
                    val (pct, _) = PowerSimulator.computeSignalPercent(body, hw, profile)
                    listener.onSignal(pct)
                    if (pct > signalMinThreshold) {
                        goodStreak++
                    } else {
                        goodStreak = 0
                    }
                } else if (body.size >= 7) {
                    var v1 = ((body[1].toInt() and 0xFF) shl 8) or (body[2].toInt() and 0xFF)
                    if (v1 == 65535) v1 = 0
                    val pct = ((v1 * 100.0) / 15000.0).toInt().coerceIn(0, 100)
                    listener.onSignal(pct)
                    v1History[v1Idx % 20] = pct
                    v1Idx++
                    goodStreak = v1History.count { it > signalMinThreshold }
                }
                true
            }

            if (goodStreak >= signalGoodCountRequired) {
                listener.onLog("Signal locked (streak=$goodStreak)")
                return
            }
            if (System.currentTimeMillis() - startMs > signalMeasureLimitMs) {
                listener.onLog("Signal wait timed out after ${signalMeasureLimitMs}ms, continuing…")
                return
            }
            SystemClock.sleep(50L)
        }
        throw CancelledException()
    }

    private fun verifyPassword(transport: NfcTransport, pwdHex: String, onLog: (String) -> Unit) {
        transport.resetPacing()
        val session = transport.newFramedSession()
        val pwdBytes = ProductAuthTable.hexToBytes(pwdHex)
        val payload = ByteArray(pwdBytes.size + 1)
        payload[0] = 0xFD.toByte()
        System.arraycopy(pwdBytes, 0, payload, 1, pwdBytes.size)

        val ok = session.runWithRetry(retries = 3, delayMs = 200L) {
            val resp = session.exchange(payload)
            resp.size >= 2 && resp[0] == 0xFD.toByte() && resp[1] == 0x01.toByte()
        }
        if (!ok) {
            throw PasswordVerificationException()
        }
        onLog("Handshake password accepted")
    }

    private fun shouldUseEeprom(
        fw: BoardFirmwareInfo,
        panel: EpdPanelSpec,
        palette: PaletteSpec,
        useBitRemap: Boolean,
    ): Boolean {
        if (!fw.hasEeprom) return false
        val planeBytes = ((panel.height * panel.width) / 8) * palette.bitWidth(useBitRemap)
        val required = (((planeBytes / 1024) + 1) * 1024) * (panel.dataTxType + 1) + 1024
        return fw.eepromSizeBytes >= required
    }

    private fun checkExpectOk(resp: ByteArray): Boolean =
        resp.size >= 2 && resp[0] == 0x00.toByte() && resp[1] == 0x00.toByte()

    private fun sendSpiCmd(session: NfcTransport.FramedSession, spiBytes: ByteArray): Boolean {
        val frame = ByteArray(spiBytes.size + 3)
        frame[0] = 0xCD.toByte()
        frame[1] = 0x03
        frame[2] = spiBytes.size.toByte()
        System.arraycopy(spiBytes, 0, frame, 3, spiBytes.size)
        return checkExpectOk(session.exchange(frame))
    }

    private fun buildRemapCmd(palette: PaletteSpec, includeLengthByte: Boolean): ByteArray {
        val table = palette.buildRemappingTable()
        val headerSize = if (includeLengthByte) 5 else 4
        val out = ByteArray(headerSize + table.size * 2)
        out[0] = 0xCD.toByte()
        out[1] = 0x86.toByte()
        out[2] = palette.rawBitWidth.toByte()
        out[3] = palette.txBitWidth.toByte()
        if (includeLengthByte) {
            out[4] = table.size.toByte()
        }
        for (i in table.indices) {
            out[headerSize + i * 2] = (table[i] and 0xFF).toByte()
            out[headerSize + i * 2 + 1] = ((table[i] ushr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun executeDirectMode(
        transport: NfcTransport,
        fw: BoardFirmwareInfo,
        panel: EpdPanelSpec,
        palette: PaletteSpec,
        transformedBitmap: Bitmap,
        useBitRemap: Boolean,
        listener: FlashProgressListener,
    ) {
        transport.resetPacing()
        val session = transport.newFramedSession()

        // Device ready handshake (0xCD 0x01)
        listener.onStatus("Waking e-ink controller…")
        val ready = session.runWithRetry(retries = 25, delayMs = 200L) {
            checkExpectOk(session.exchange(byteArrayOf(0xCD.toByte(), 0x01)))
        }
        if (!ready) throw ProtocolException("Keychain controller not ready (0xCD 0x01)")

        // Pre-encode and optionally compress each SendImage plane
        data class PreparedPlane(val bytes: ByteArray, val compressed: Boolean)
        val prepared = mutableMapOf<Int, PreparedPlane>()
        for (block in panel.dataBlocks) {
            for (cmd in block) {
                if (cmd is ScriptCmd.SendImage) {
                    val raw = EpdImageEncoder.encodePlane(transformedBitmap, panel, palette, cmd.plane, useBitRemap)
                    if (fw.compressionSupported) {
                        val comp = FastLz1.compress(raw, fw.compressionWindowSize)
                        val useComp = (cmd.plane == DataPlane.UNIFIED) || (comp.size <= raw.size)
                        listener.onLog(
                            "Plane ${cmd.plane}: raw=${raw.size}B, fastlz=${comp.size}B (win=${fw.compressionWindowSize}B) -> " +
                                if (useComp) "compressed" else "raw"
                        )
                        prepared[cmd.dataId] = if (useComp) PreparedPlane(comp, true) else PreparedPlane(raw, false)
                    } else {
                        listener.onLog("Plane ${cmd.plane}: raw=${raw.size}B (no compression)")
                        prepared[cmd.dataId] = PreparedPlane(raw, false)
                    }
                }
            }
        }

        // Execute Init Block
        listener.onStatus("Initializing display…")
        listener.onProgress(12)
        for (cmd in panel.initBlock) {
            if (cancelled.get()) throw CancelledException()
            executeControlCmd(session, cmd, panel, isRefreshBlock = false, progressBase = 12, listener = listener)
        }

        // Execute Data Blocks (15% -> 80% progress)
        val totalBlocks = panel.dataBlocks.size.coerceAtLeast(1)
        panel.dataBlocks.forEachIndexed { blockIdx, block ->
            if (cancelled.get()) throw CancelledException()
            val blockStartPct = 15 + (blockIdx * 65) / totalBlocks
            val blockSpanPct = 65 / totalBlocks
            listener.onStatus("Transferring image (${blockIdx + 1}/$totalBlocks)…")

            val ok = session.runWithRetry(retries = 3, delayMs = 200L) {
                for (cmd in block) {
                    if (cancelled.get()) throw CancelledException()
                    when (cmd) {
                        is ScriptCmd.SpiCmd -> {
                            if (!sendSpiCmd(session, cmd.bytes)) return@runWithRetry false
                        }
                        is ScriptCmd.SendImage -> {
                            if (useBitRemap) {
                                if (!checkExpectOk(session.exchange(buildRemapCmd(palette, includeLengthByte = false)))) {
                                    return@runWithRetry false
                                }
                            }
                            val plane = prepared.getValue(cmd.dataId)
                            streamImageData(
                                session = session,
                                data = plane.bytes,
                                compressed = plane.compressed,
                                onChunkProgress = { frac ->
                                    listener.onProgress((blockStartPct + (blockSpanPct * frac).toInt()).coerceIn(15, 80))
                                },
                            )
                        }
                        else -> {
                            executeControlCmd(session, cmd, panel, isRefreshBlock = false, progressBase = blockStartPct, listener = listener)
                        }
                    }
                }
                true
            }
            if (!ok) throw ProtocolException("Image transfer failed on block ${blockIdx + 1}. Keep phone steady and retry.")
        }

        // Execute Refresh Block (80% -> 99%)
        listener.onStatus("Refreshing e-ink display — hold steady!")
        listener.onProgress(80)
        for (cmd in panel.refreshBlock) {
            if (cancelled.get()) throw CancelledException()
            executeControlCmd(session, cmd, panel, isRefreshBlock = true, progressBase = 80, listener = listener)
        }

        if (panel.sendNotifyDoneAfterRefresh) {
            session.runWithRetry(retries = 3, delayMs = 200L) {
                checkExpectOk(session.exchange(byteArrayOf(0xCD.toByte(), 0xDD.toByte())))
            }
        }
    }

    private fun executeControlCmd(
        session: NfcTransport.FramedSession,
        cmd: ScriptCmd,
        panel: EpdPanelSpec,
        isRefreshBlock: Boolean,
        progressBase: Int,
        listener: FlashProgressListener,
    ) {
        when (cmd) {
            is ScriptCmd.ResetPulse -> {
                val ok1 = session.runWithRetry { checkExpectOk(session.exchange(byteArrayOf(0xCD.toByte(), 0x01))) }
                if (!ok1) throw ProtocolException("EPD reset start failed")
                SystemClock.sleep(cmd.durationMs.toLong())
                val ok2 = session.runWithRetry { checkExpectOk(session.exchange(byteArrayOf(0xCD.toByte(), 0x02))) }
                if (!ok2) throw ProtocolException("EPD reset end failed")
            }
            is ScriptCmd.Delay -> {
                SystemClock.sleep(cmd.durationMs.toLong())
            }
            is ScriptCmd.WaitBusy -> {
                val durationMs = if (isRefreshBlock) panel.busyDurationRefreshMs else panel.busyDurationNormalMs
                if (durationMs <= 0L) return
                val expectByte: Byte = when (cmd.overrideLevel) {
                    null -> if (panel.busyHigh) 0x11 else 0x22
                    0 -> 0x22
                    else -> 0x11
                }
                val start = System.currentTimeMillis()
                val divisor = if (panel.id == "E0154A206") 15.0f else 40.0f
                val step = (100 - progressBase) / divisor
                var polls = 1
                while (System.currentTimeMillis() - start < durationMs) {
                    if (cancelled.get()) throw CancelledException()
                    val pct = (progressBase + (polls * step).toInt()).coerceAtMost(99)
                    listener.onProgress(pct)
                    val done = session.runWithRetry(retries = 1, delayMs = 200L) {
                        val resp = session.exchange(byteArrayOf(0xCD.toByte(), 0x08))
                        resp.size >= 2 && resp[0] == expectByte && resp[1] == expectByte
                    }
                    if (done) return
                    polls++
                    SystemClock.sleep(50L)
                }
                throw ProtocolException("Display refresh timed out — hold phone closer to the keychain.")
            }
            is ScriptCmd.SpiCmd -> {
                val ok = session.runWithRetry { sendSpiCmd(session, cmd.bytes) }
                if (!ok) throw ProtocolException("SPI command failed: ${ProductAuthTable.bytesToHex(cmd.bytes)}")
            }
            is ScriptCmd.NotifyDone -> {
                val ok = session.runWithRetry { checkExpectOk(session.exchange(byteArrayOf(0xCD.toByte(), 0xDD.toByte()))) }
                if (!ok) throw ProtocolException("Notify-done command failed")
            }
            is ScriptCmd.SendImage -> Unit
        }
    }

    private fun streamImageData(
        session: NfcTransport.FramedSession,
        data: ByteArray,
        compressed: Boolean,
        onChunkProgress: (Float) -> Unit,
    ) {
        val cmdByte: Byte = if (compressed) 0x05 else 0x04
        val maxChunk = NfcTransport.MAX_FRAME_PAYLOAD - 3 // 117 bytes per packet
        var offset = 0

        while (offset < data.size) {
            if (cancelled.get()) throw CancelledException()
            val len = min(maxChunk, data.size - offset)
            val pkt = ByteArray(len + 3)
            pkt[0] = 0xCD.toByte()
            pkt[1] = cmdByte
            pkt[2] = len.toByte()
            System.arraycopy(data, offset, pkt, 3, len)

            sendDataChunk(session, pkt, compressed)
            offset += len
            onChunkProgress(offset.toFloat() / data.size.toFloat())
        }

        // Zero-length terminator packet (matches `new g.h(new byte[0])` / `new g.i(new byte[0])`)
        val endPkt = byteArrayOf(0xCD.toByte(), cmdByte, 0x00)
        sendDataChunk(session, endPkt, compressed)
    }

    private fun sendDataChunk(
        session: NfcTransport.FramedSession,
        pkt: ByteArray,
        compressed: Boolean,
    ) {
        if (!compressed) {
            session.exchange(pkt)
            return
        }
        var waitedMs = 0L
        while (true) {
            if (cancelled.get()) throw CancelledException()
            val resp = session.exchange(pkt)
            val validLen = resp.size == 2 || resp.size == 6
            if (validLen && resp[0] == 0x00.toByte()) {
                when (resp[1].toInt() and 0xFF) {
                    0 -> return
                    1 -> {
                        SystemClock.sleep(20L)
                        waitedMs += 20L
                        if (waitedMs > 5000L) {
                            throw ProtocolException("Controller busy timeout while decompressing image")
                        }
                        continue
                    }
                }
            }
            throw ProtocolException("Compressed transfer error: ${ProductAuthTable.bytesToHex(resp)}")
        }
    }

    /**
     * EEPROM script mode (`d.d.c`), used on boards advertising an EEPROM large enough for the image
     * (e.g. `fw.hasEeprom && fw.eepromSizeBytes >= required`).
     */
    private fun executeEepromMode(
        transport: NfcTransport,
        fw: BoardFirmwareInfo,
        panel: EpdPanelSpec,
        palette: PaletteSpec,
        transformedBitmap: Bitmap,
        useBitRemap: Boolean,
        listener: FlashProgressListener,
    ) {
        transport.resetPacing()
        val session = transport.newFramedSession()

        val ready = session.runWithRetry(retries = 25, delayMs = 200L) {
            checkExpectOk(session.exchange(byteArrayOf(0xCD.toByte(), 0x01)))
        }
        if (!ready) throw ProtocolException("Keychain controller not ready (0xCD 0x01)")

        val planeRawSize = ((panel.height * panel.width) / 8) * palette.bitWidth(useBitRemap)
        val scriptBuf = ByteArrayOutputStream(256)
        val imagePayloads = mutableListOf<Pair<Int, ByteArray>>() // (dataId, bytes)
        var imageCrcAcc = 0L

        fun appendDelay(ms: Int) {
            scriptBuf.write(0xCC)
            scriptBuf.write(0x03)
            scriptBuf.write((ms ushr 8) and 0xFF)
            scriptBuf.write(ms and 0xFF)
        }

        fun appendReset(ms: Int) {
            scriptBuf.write(0xCD)
            scriptBuf.write(0x01)
            appendDelay(ms)
            scriptBuf.write(0xCD)
            scriptBuf.write(0x02)
        }

        fun appendSpi(bytes: ByteArray) {
            scriptBuf.write(0xCD)
            scriptBuf.write(0x03)
            scriptBuf.write(bytes.size)
            scriptBuf.write(bytes)
        }

        fun encodeEepromAddr(rawAddr: Int): Int =
            if (rawAddr > 32767) 0x8000 or (rawAddr ushr 6) else rawAddr

        fun planeEepromAddr(dataId: Int): Int {
            val raw = ((((planeRawSize + 1024) * (dataId - 1)) / 1024) + 1) * 1024
            return encodeEepromAddr(raw)
        }

        fun emitCommands(cmds: List<ScriptCmd>) {
            for (cmd in cmds) {
                when (cmd) {
                    is ScriptCmd.Delay -> appendDelay(cmd.durationMs)
                    is ScriptCmd.WaitBusy -> {
                        scriptBuf.write(0xCD)
                        scriptBuf.write(0x08)
                    }
                    is ScriptCmd.ResetPulse -> appendReset(cmd.durationMs)
                    is ScriptCmd.SpiCmd -> appendSpi(cmd.bytes)
                    is ScriptCmd.SendImage -> {
                        if (useBitRemap) {
                            scriptBuf.write(buildRemapCmd(palette, includeLengthByte = true))
                        }
                        val addr = planeEepromAddr(cmd.dataId)
                        scriptBuf.write(
                            byteArrayOf(
                                0xCD.toByte(), 0x24,
                                ((planeRawSize ushr 24) and 0xFF).toByte(),
                                ((planeRawSize ushr 16) and 0xFF).toByte(),
                                ((planeRawSize ushr 8) and 0xFF).toByte(),
                                (planeRawSize and 0xFF).toByte(),
                                ((addr ushr 8) and 0xFF).toByte(),
                                (addr and 0xFF).toByte(),
                            )
                        )
                        val raw = EpdImageEncoder.encodePlane(transformedBitmap, panel, palette, cmd.plane, useBitRemap)
                        val payload = if (fw.compressionSupported) FastLz1.compress(raw, fw.compressionWindowSize) else raw
                        val crc = CRC32().apply { update(payload) }.value.toInt()
                        imageCrcAcc = (imageCrcAcc shl 32) or (crc.toLong() and 0xFFFFFFFFL)
                        imagePayloads.add(cmd.dataId to payload)
                    }
                    is ScriptCmd.NotifyDone -> {
                        scriptBuf.write(0xCD)
                        scriptBuf.write(0xDD)
                    }
                }
            }
        }

        emitCommands(panel.initBlock)
        for (block in panel.dataBlocks) emitCommands(block)
        // Power check placeholder before refresh block (0xCD 0xD0 00 00 00 00)
        scriptBuf.write(byteArrayOf(0xCD.toByte(), 0xD0.toByte(), 0, 0, 0, 0))
        emitCommands(panel.refreshBlock)
        // Notify done
        scriptBuf.write(byteArrayOf(0xCD.toByte(), 0xDD.toByte()))

        val scriptBytes = scriptBuf.toByteArray()
        val scriptCrc = CRC32().apply { update(scriptBytes) }.value.toInt()

        val crcHeader16 = byteArrayOf(
            ((imageCrcAcc ushr 56) and 0xFF).toByte(),
            ((imageCrcAcc ushr 48) and 0xFF).toByte(),
            ((imageCrcAcc ushr 40) and 0xFF).toByte(),
            ((imageCrcAcc ushr 32) and 0xFF).toByte(),
            ((imageCrcAcc ushr 24) and 0xFF).toByte(),
            ((imageCrcAcc ushr 16) and 0xFF).toByte(),
            ((imageCrcAcc ushr 8) and 0xFF).toByte(),
            (imageCrcAcc and 0xFF).toByte(),
            0, 0, 0, 0,
            ((scriptCrc ushr 24) and 0xFF).toByte(),
            ((scriptCrc ushr 16) and 0xFF).toByte(),
            ((scriptCrc ushr 8) and 0xFF).toByte(),
            (scriptCrc and 0xFF).toByte(),
        )

        // Check if EEPROM already contains identical image + script (0xCC 0x02)
        val checkCmd = ByteArray(18)
        checkCmd[0] = 0xCC.toByte()
        checkCmd[1] = 0x02
        System.arraycopy(crcHeader16, 0, checkCmd, 2, 16)
        val identical = session.runWithRetry(retries = 1, delayMs = 100L) {
            checkExpectOk(session.exchange(checkCmd))
        }
        if (identical) {
            listener.onStatus("Identical image cached in EEPROM — refreshing…")
            val trig = session.runWithRetry { checkExpectOk(session.exchange(byteArrayOf(0xCC.toByte(), 0x01))) }
            if (!trig) throw ProtocolException("Failed to trigger EEPROM refresh")
            writeEepromChunked(session, ByteArray(0), addr = 1, compressed = false, timeoutMs = panel.busyDurationRefreshMs + 15_000L) {}
            return
        }

        SystemClock.sleep(1000L)
        val metaHeader = ByteArray(64)
        metaHeader[0] = panel.busyLevelByte.toByte()
        System.arraycopy(crcHeader16, 0, metaHeader, 16, 16)
        metaHeader[48] = 1

        // Write image planes to EEPROM
        val totalPlanes = imagePayloads.size.coerceAtLeast(1)
        imagePayloads.forEachIndexed { idx, (dataId, data) ->
            listener.onStatus("Writing image to EEPROM (${idx + 1}/$totalPlanes)…")
            val addr = planeEepromAddr(dataId)
            val basePct = 15 + (idx * 70) / totalPlanes
            val spanPct = 70 / totalPlanes
            val ok = session.runWithRetry(retries = 3, delayMs = 200L) {
                writeEepromChunked(session, data, addr, compressed = fw.compressionSupported, timeoutMs = 5000L) { frac ->
                    listener.onProgress((basePct + (spanPct * frac).toInt()).coerceIn(15, 85))
                }
                true
            }
            if (!ok) throw ProtocolException("EEPROM image write failed")
        }

        // Write script (addr 256), metadata header (addr 0), and commit (empty @ addr 1)
        listener.onStatus("Committing EEPROM script…")
        listener.onProgress(90)
        val committed = session.runWithRetry(retries = 3, delayMs = 200L) {
            writeEepromChunked(session, scriptBytes, addr = 256, compressed = false, timeoutMs = 5000L) {}
            writeEepromChunked(session, metaHeader, addr = 0, compressed = false, timeoutMs = 5000L) {}
            writeEepromChunked(session, ByteArray(0), addr = 1, compressed = false, timeoutMs = 5000L) {}
            true
        }
        if (!committed) throw ProtocolException("EEPROM script commit failed")
        SystemClock.sleep(1000L)
    }

    private fun writeEepromChunked(
        session: NfcTransport.FramedSession,
        data: ByteArray,
        addr: Int,
        compressed: Boolean,
        timeoutMs: Long,
        onProgress: (Float) -> Unit,
    ) {
        val cmdByte: Byte = if (compressed) 0x15 else 0x14
        val maxChunk = NfcTransport.MAX_FRAME_PAYLOAD - 5 // 115 bytes
        var offset = 0
        var first = true

        while (first || offset < data.size) {
            if (cancelled.get()) throw CancelledException()
            val len = min(maxChunk, data.size - offset)
            val pkt = ByteArray(len + 5)
            pkt[0] = 0xCD.toByte()
            pkt[1] = cmdByte
            pkt[2] = len.toByte()
            if (first) {
                pkt[3] = ((addr ushr 8) and 0xFF).toByte()
                pkt[4] = (addr and 0xFF).toByte()
                first = false
            } else {
                pkt[3] = 0xFF.toByte()
                pkt[4] = 0xFF.toByte()
            }
            if (len > 0) {
                System.arraycopy(data, offset, pkt, 5, len)
            }

            var waited = 0L
            while (true) {
                val resp = session.exchange(pkt)
                if (resp.size == 2 && resp[0] == 0x00.toByte()) {
                    when (resp[1].toInt() and 0xFF) {
                        0 -> break
                        1 -> {
                            SystemClock.sleep(20L)
                            waited += 20L
                            if (waited > timeoutMs) {
                                throw ProtocolException("EEPROM write timeout")
                            }
                            continue
                        }
                    }
                }
                throw ProtocolException("EEPROM write error: ${ProductAuthTable.bytesToHex(resp)}")
            }
            offset += len
            if (data.isNotEmpty()) {
                onProgress(offset.toFloat() / data.size.toFloat())
            }
        }
    }
}
