package org.winkwink.app.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FastLz1Test {

    @Test
    fun roundTripVariousPayloadsAndWindowSizes() {
        val payloads = listOf(
            ByteArray(0),
            byteArrayOf(42),
            ByteArray(15) { it.toByte() },
            ByteArray(10_000) { 0x55 }, // uniform 200x200 2bpp white frame
            ByteArray(10_000) { i -> ((i / 25) and 0xFF).toByte() }, // horizontal bands
            ByteArray(10_000) { i -> if ((i % 2) == 0) 0xAA.toByte() else 0x55.toByte() }, // checkerboard
            Random(12345).nextBytes(10_000), // incompressible noise
            ByteArray(10_000) { i ->
                // Mixed pattern: repeated blocks + noise
                if ((i / 200) % 2 == 0) (i % 17).toByte() else ((i * 31) and 0xFF).toByte()
            },
        )

        val windows = listOf(256, 512, 1024, 2048, 4096, 8192)

        for (win in windows) {
            for (raw in payloads) {
                val compressed = FastLz1.compress(raw, maxDistance = win)
                val restored = FastLz1.decompress(compressed)
                assertArrayEquals("Round-trip mismatch (len=${raw.size}, win=$win)", raw, restored)
                assertMaxDistanceRespected(compressed, win)
            }
        }
    }

    @Test
    fun uniformImageCompressesStrongly() {
        val frame = ByteArray(10_000) { 0x55 }
        val comp = FastLz1.compress(frame, maxDistance = 1024)
        assertTrue("Expected strong compression, got ${comp.size} bytes", comp.size < 250)
        assertArrayEquals(frame, FastLz1.decompress(comp))
    }

    private fun assertMaxDistanceRespected(stream: ByteArray, maxDistance: Int) {
        var ip = 0
        while (ip < stream.size) {
            val ctrl = stream[ip++].toInt() and 0xFF
            if (ctrl < 32) {
                ip += ctrl + 1
            } else {
                val lenCode = ctrl ushr 5
                var refOffset = (ctrl and 0x1F) shl 8
                if (lenCode == 7) {
                    ip++ // extra length byte
                }
                refOffset += stream[ip++].toInt() and 0xFF
                val actualDistance = refOffset + 1
                assertTrue(
                    "Back-reference distance $actualDistance exceeded window $maxDistance",
                    actualDistance < maxDistance
                )
            }
        }
    }
}
