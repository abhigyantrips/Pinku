package org.winkwink.app.protocol

import android.nfc.TagLostException
import android.nfc.tech.NfcA
import android.os.SystemClock
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

open class ProtocolException(message: String) : IOException(message)
class PacketHeadByteException : ProtocolException("Invalid packet header byte (expected 0x5A)")
class CantSyncException : ProtocolException("Controller out of sync")
class CantSyncSeqException(expected: Int, got: Int) :
    ProtocolException("Sequence mismatch (expected $expected, got $got)")
class PacketLossException : ProtocolException("Controller reported packet loss")
class PasswordVerificationException : ProtocolException("Keychain rejected handshake password (0xFD 0xFD)")
class CancelledException : ProtocolException("Transfer cancelled")

/**
 * Low-level NFC-A transport implementing the TNEPD `0x5A` framed packet protocol:
 * - Outgoing frame: `[0x5A, (seq << 4) | (sync << 2), ...payload]`
 * - Incoming frame: `[0x5A, (seq << 4) | (status << 2), ...payload]`
 * - Inter-packet pacing: 10 ms normal, 100 ms every 50 packets (matches `h.c`).
 */
class NfcTransport(
    private val nfcA: NfcA,
    private val cancelled: AtomicBoolean = AtomicBoolean(false),
    private val onLog: ((String) -> Unit)? = null,
) : AutoCloseable {

    private var packetCounter = 0

    fun connect() {
        if (!nfcA.isConnected) {
            nfcA.connect()
        }
        nfcA.timeout = 50
    }

    fun resetPacing() {
        packetCounter = 0
    }

    fun transceiveRaw(bytes: ByteArray, maxRetries: Int = 3): ByteArray {
        var lastError: Exception? = null
        for (attempt in 0 until maxRetries) {
            if (cancelled.get()) throw CancelledException()
            try {
                val resp = nfcA.transceive(bytes)
                packetCounter++
                if (packetCounter > 50) {
                    SystemClock.sleep(100L)
                    packetCounter = 0
                } else {
                    SystemClock.sleep(10L)
                }
                return resp
            } catch (e: TagLostException) {
                lastError = e
                SystemClock.sleep(500L)
                try {
                    if (!nfcA.isConnected) {
                        nfcA.connect()
                        nfcA.timeout = 50
                    }
                } catch (_: IOException) {
                }
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw lastError ?: IOException("NFC transceive failed")
    }

    fun newFramedSession(): FramedSession = FramedSession(this)

    override fun close() {
        packetCounter = 0
        try {
            if (nfcA.isConnected) {
                nfcA.close()
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Per-controller sequence-numbered framed session (`h.d` + `e.a`).
     * Starts with `seq = 0, sync = 1` (header `0x5A 0x04`), then increments `seq` mod 16 with `sync = 0`.
     */
    class FramedSession(private val transport: NfcTransport) {
        private var seq = 0
        private var sync = 1

        private fun nextSeq() {
            seq = (seq + 1) and 0x0F
            sync = 0
        }

        fun exchange(payload: ByteArray): ByteArray {
            val frame = ByteArray(payload.size + 2)
            frame[0] = 0x5A
            frame[1] = ((seq shl 4) or (sync shl 2)).toByte()
            System.arraycopy(payload, 0, frame, 2, payload.size)

            val expectedSeq = seq
            try {
                val rawResp = transport.transceiveRaw(frame)
                return unwrap(rawResp, expectedSeq)
            } finally {
                nextSeq()
            }
        }

        private fun unwrap(raw: ByteArray, expectedSeq: Int): ByteArray {
            if (raw.size < 2 || raw[0] != 0x5A.toByte()) {
                throw PacketHeadByteException()
            }
            val hdr = raw[1].toInt() and 0xFF
            val respSeq = (hdr ushr 4) and 0x0F
            val status = (hdr ushr 2) and 0x03
            val body = raw.copyOfRange(2, raw.size)

            if (status == 1) throw CantSyncException()
            if (respSeq != expectedSeq) throw CantSyncSeqException(expectedSeq, respSeq)
            if (status == 2) throw PacketLossException()
            if (body.size == 2 && body[0] == 0xFD.toByte() && body[1] == 0xFD.toByte()) {
                throw PasswordVerificationException()
            }
            return body
        }

        /**
         * Retries a multi-step block on sync/loss/header errors (matches `h.d.a(retries, delay, ...)`).
         */
        fun runWithRetry(retries: Int = 3, delayMs: Long = 200L, block: () -> Boolean): Boolean {
            for (attempt in 0 until retries) {
                try {
                    if (block()) return true
                } catch (e: CantSyncException) {
                    transport.onLog?.invoke("Sync retry ${attempt + 1}: ${e.message}")
                } catch (e: PacketHeadByteException) {
                    transport.onLog?.invoke("Header retry ${attempt + 1}: ${e.message}")
                } catch (e: PacketLossException) {
                    transport.onLog?.invoke("Packet-loss retry ${attempt + 1}: ${e.message}")
                } catch (e: CantSyncSeqException) {
                    transport.onLog?.invoke("Seq retry ${attempt + 1}: ${e.message}")
                }
                if (attempt + 1 < retries) {
                    SystemClock.sleep(delayMs)
                }
            }
            return false
        }
    }

    companion object {
        const val MAX_FRAME_PAYLOAD = 120
    }
}
