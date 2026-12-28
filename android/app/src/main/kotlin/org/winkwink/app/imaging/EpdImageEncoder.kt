package org.winkwink.app.imaging

import android.graphics.Bitmap
import android.graphics.Matrix
import org.winkwink.app.protocol.BitmapTransform
import org.winkwink.app.protocol.DataPlane
import org.winkwink.app.protocol.EpdPanelSpec
import org.winkwink.app.protocol.PaletteSpec

/**
 * Encodes a palette-quantized [Bitmap] into raw EPD framebuffer byte streams matching
 * `com.tnepd.ImageProcess.Util`.
 */
object EpdImageEncoder {

    fun applyTransforms(bitmap: Bitmap, transforms: List<BitmapTransform>): Bitmap {
        var current = bitmap
        for (t in transforms) {
            val matrix = Matrix()
            when (t) {
                BitmapTransform.MIRROR_X -> matrix.setScale(-1f, 1f)
                BitmapTransform.MIRROR_Y -> matrix.setScale(1f, -1f)
            }
            val next = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
            if (current !== bitmap) current.recycle()
            current = next
        }
        return current
    }

    /**
     * 1-bpp planar encoding for 2-section (BW + Red) panels (`Util.EPD_getSectionData`).
     * [paletteColorIndex] is `0` (Black) for the BW plane or `2` (Red) for the Red plane.
     */
    fun encodeSectionData(
        bitmap: Bitmap,
        width: Int,
        height: Int,
        palette: PaletteSpec,
        paletteColorIndex: Int,
        useBitRemap: Boolean,
    ): ByteArray {
        val count = width * height
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val targetColor = if (paletteColorIndex < palette.colors.size) {
            palette.colors[paletteColorIndex]
        } else {
            // E.g. BW palette on a 3-color screen: no red pixels at all
            0
        }
        val matchBit = if (paletteColorIndex < palette.colors.size) {
            palette.colorIdByIndex(paletteColorIndex, useBitRemap)
        } else {
            0
        }
        val otherBit = 1 - matchBit

        val out = ByteArray(count / 8)
        var outIdx = 0
        var i = 0
        while (i < count) {
            var b = 0
            for (bit in 0 until 8) {
                val px = pixels[i + bit]
                val v = if (targetColor != 0 && px == targetColor) matchBit else otherBit
                b = (b shl 1) or v
            }
            out[outIdx++] = b.inv().toByte()
            i += 8
        }
        return out
    }

    /**
     * Packed N-bpp unified framebuffer encoding (`Util.EPD_getUnifiedData`).
     * Pixels are packed MSB-first with [bitWidth] bits per pixel (1, 2, 3, or 4).
     */
    fun encodeUnifiedData(
        bitmap: Bitmap,
        width: Int,
        height: Int,
        palette: PaletteSpec,
        useBitRemap: Boolean,
    ): ByteArray {
        val count = width * height
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val bitWidth = palette.bitWidth(useBitRemap)
        val totalBits = count * bitWidth
        val outLen = if (totalBits % 8 == 0) totalBits / 8 else (totalBits / 8) + 1
        val out = ByteArray(outLen)

        var bitBuf = 0
        var bitsInBuf = 0
        var outIdx = 0
        for (i in 0 until count) {
            val id = palette.colorId(pixels[i], useBitRemap) and 0xFF
            bitBuf = (bitBuf shl bitWidth) or id
            bitsInBuf += bitWidth
            while (bitsInBuf >= 8) {
                bitsInBuf -= 8
                out[outIdx++] = ((bitBuf ushr bitsInBuf) and 0xFF).toByte()
            }
        }
        if (bitsInBuf > 0 && outIdx < outLen) {
            out[outIdx] = ((bitBuf shl (8 - bitsInBuf)) and 0xFF).toByte()
        }
        return out
    }

    fun encodePlane(
        transformedBitmap: Bitmap,
        panel: EpdPanelSpec,
        palette: PaletteSpec,
        plane: DataPlane,
        useBitRemap: Boolean,
    ): ByteArray {
        return when (plane) {
            DataPlane.BLACK_WHITE -> encodeSectionData(transformedBitmap, panel.width, panel.height, palette, 0, useBitRemap)
            DataPlane.RED -> encodeSectionData(transformedBitmap, panel.width, panel.height, palette, 2, useBitRemap)
            DataPlane.UNIFIED -> encodeUnifiedData(transformedBitmap, panel.width, panel.height, palette, useBitRemap)
        }
    }
}
