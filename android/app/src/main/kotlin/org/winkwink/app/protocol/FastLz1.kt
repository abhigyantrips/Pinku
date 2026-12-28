package org.winkwink.app.protocol

import java.io.ByteArrayOutputStream
import kotlin.math.min

/**
 * Clean-room Kotlin implementation of FastLZ Level 1 compression with a configurable
 * sliding-window maximum match distance (`maxDistance`), matching the MCU decompressor
 * used on TNEPD / LaiTuShow NFC e-ink controllers.
 *
 * Wire format (standard FastLZ Level 1):
 * - Literal run (1..32 bytes):  [len - 1] [lit_0 .. lit_{len-1}]   (ctrl byte in 0x00..0x1F)
 * - Short match (len 3..8):     [(len - 2) << 5 | (dist >> 8)] [dist & 0xFF]
 * - Long match (len >= 9):      [0xE0 | (dist >> 8)] [len - 9] [dist & 0xFF]
 *   (where dist = actual_distance - 1, and actual_distance < maxDistance <= 8192)
 */
object FastLz1 {
    private const val HASH_LOG = 13
    private const val HASH_SIZE = 1 shl HASH_LOG
    private const val HASH_MASK = HASH_SIZE - 1
    private const val MAX_COPY = 32
    private const val MAX_LEN = 264 // 256 + 8
    private const val MAX_L1_DISTANCE = 8192

    private fun readU24(data: ByteArray, pos: Int): Int {
        return (data[pos].toInt() and 0xFF) or
            ((data[pos + 1].toInt() and 0xFF) shl 8) or
            ((data[pos + 2].toInt() and 0xFF) shl 16)
    }

    private fun hash(v: Int): Int {
        val h = (v.toLong() * 2654435769L) ushr (32 - HASH_LOG)
        return h.toInt() and HASH_MASK
    }

    private fun emitLiterals(out: ByteArrayOutputStream, data: ByteArray, start: Int, length: Int) {
        var pos = start
        var remaining = length
        while (remaining >= MAX_COPY) {
            out.write(MAX_COPY - 1)
            out.write(data, pos, MAX_COPY)
            pos += MAX_COPY
            remaining -= MAX_COPY
        }
        if (remaining > 0) {
            out.write(remaining - 1)
            out.write(data, pos, remaining)
        }
    }

    private fun emitMatch(out: ByteArrayOutputStream, lenMinus2: Int, rawDistance: Int) {
        val dist = rawDistance - 1
        var len = lenMinus2
        while (len > MAX_LEN - 2) {
            out.write(0xE0 + (dist ushr 8))
            out.write(MAX_LEN - 2 - 7 - 2) // 253
            out.write(dist and 0xFF)
            len -= MAX_LEN - 2
        }
        if (len < 7) {
            out.write((len shl 5) + (dist ushr 8))
            out.write(dist and 0xFF)
        } else {
            out.write(0xE0 + (dist ushr 8))
            out.write(len - 7)
            out.write(dist and 0xFF)
        }
    }

    fun compress(input: ByteArray, maxDistance: Int = MAX_L1_DISTANCE): ByteArray {
        val length = input.size
        if (length == 0) return ByteArray(0)

        val effectiveMaxDist = min(maxDistance.coerceAtLeast(1), MAX_L1_DISTANCE)
        val out = ByteArrayOutputStream(length + (length / 16) + 16)

        if (length < 16) {
            emitLiterals(out, input, 0, length)
            return out.toByteArray()
        }

        val htab = IntArray(HASH_SIZE)
        val ipBound = length - 4
        val ipLimit = length - 13

        var anchor = 0
        var ip = 2

        while (ip < ipLimit) {
            var ref: Int
            var distance: Int
            var seq: Int

            // Find a potential 3-byte match
            while (true) {
                seq = readU24(input, ip)
                val h = hash(seq)
                ref = htab[h]
                htab[h] = ip
                distance = ip - ref
                val cmp = if (distance in 1 until effectiveMaxDist) readU24(input, ref) else 0x1000000
                if (ip >= ipLimit) break
                ip++
                if (seq == cmp) break
            }

            if (ip >= ipLimit) break

            // Step back onto the matching byte
            ip--

            if (ip > anchor) {
                emitLiterals(out, input, anchor, ip - anchor)
            }

            // Extend match length beyond the initial 3 bytes
            var r = ref + 3
            var p = ip + 3
            while (p < ipBound && input[r] == input[p]) {
                r++
                p++
            }
            val matchLenMinus2 = (p - ip) - 2 // = extra + 1, so 3-byte match -> 1
            emitMatch(out, matchLenMinus2, distance)

            ip += matchLenMinus2
            if (ip + 2 < length) {
                htab[hash(readU24(input, ip))] = ip
            }
            ip++
            if (ip + 2 < length) {
                htab[hash(readU24(input, ip))] = ip
            }
            ip++
            anchor = ip
        }

        if (anchor < length) {
            emitLiterals(out, input, anchor, length - anchor)
        }

        return out.toByteArray()
    }

    /**
     * Standard FastLZ Level 1 decompressor (used for self-verification & unit tests).
     */
    fun decompress(input: ByteArray, maxOutputSize: Int = 512 * 1024): ByteArray {
        val out = ByteArrayOutputStream(input.size * 2)
        var ip = 0
        val limit = input.size
        var buf = ByteArray(4096)
        var outLen = 0

        fun ensureCapacity(extra: Int) {
            val needed = outLen + extra
            require(needed <= maxOutputSize) { "Decompressed size exceeds limit $maxOutputSize" }
            if (needed > buf.size) {
                var newSize = buf.size * 2
                while (newSize < needed) newSize *= 2
                buf = buf.copyOf(newSize)
            }
        }

        while (ip < limit) {
            val ctrl = input[ip++].toInt() and 0xFF
            if (ctrl < 32) {
                val litLen = ctrl + 1
                require(ip + litLen <= limit) { "Truncated literal run" }
                ensureCapacity(litLen)
                System.arraycopy(input, ip, buf, outLen, litLen)
                ip += litLen
                outLen += litLen
            } else {
                var len = (ctrl ushr 5)
                var refOffset = (ctrl and 0x1F) shl 8
                if (len == 7) {
                    require(ip < limit) { "Truncated match length" }
                    len += input[ip++].toInt() and 0xFF
                }
                require(ip < limit) { "Truncated match distance" }
                refOffset += input[ip++].toInt() and 0xFF
                val copyLen = len + 2
                val srcPos = outLen - refOffset - 1
                require(srcPos >= 0) { "Invalid back-reference: outLen=$outLen refOffset=$refOffset" }
                ensureCapacity(copyLen)
                for (i in 0 until copyLen) {
                    buf[outLen] = buf[srcPos + i]
                    outLen++
                }
            }
        }
        out.write(buf, 0, outLen)
        return out.toByteArray()
    }
}
