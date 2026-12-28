package org.winkwink.app.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import org.winkwink.app.protocol.PaletteSpec
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class DitherAlgorithm(val label: String) {
    FLOYD_STEINBERG("Floyd-Steinberg"),
    ATKINSON("Atkinson (Crisp)"),
    STUCKI("Stucki (Smooth)"),
    JARVIS("Jarvis-Judice-Ninke"),
    BAYER_4X4("Ordered (Bayer 4×4)"),
    NEAREST("Threshold (No Dither)"),
}

enum class FitMode(val label: String) {
    CROP_FILL("Fill (Crop)"),
    FIT_PAD("Fit (White Pad)"),
}

data class ImageProcessOptions(
    val algorithm: DitherAlgorithm = DitherAlgorithm.FLOYD_STEINBERG,
    val fitMode: FitMode = FitMode.CROP_FILL,
    val rotationDegrees: Int = 0,
    val brightness: Int = 0,         // -50 .. +50
    val contrast: Float = 1.0f,      // 0.2 .. 2.0
    val saturation: Float = 1.0f,    // 0.0 .. 2.0
    val ditherStrength: Float = 0.85f, // 0.0 .. 1.0
    val paletteIndex: Int = 0,
)

/**
 * 100% pure-Kotlin image preparation and multi-color error-diffusion / ordered dithering engine.
 * Zero native `.so` dependencies.
 */
object ImageDitherer {

    private val BAYER_4X4 = arrayOf(
        floatArrayOf(0f / 16f, 8f / 16f, 2f / 16f, 10f / 16f),
        floatArrayOf(12f / 16f, 4f / 16f, 14f / 16f, 6f / 16f),
        floatArrayOf(3f / 16f, 11f / 16f, 1f / 16f, 9f / 16f),
        floatArrayOf(15f / 16f, 7f / 16f, 13f / 16f, 5f / 16f),
    )

    private data class KernelTap(val dx: Int, val dy: Int, val weight: Float)

    private val KERNEL_FS = listOf(
        KernelTap(1, 0, 7f / 16f),
        KernelTap(-1, 1, 3f / 16f),
        KernelTap(0, 1, 5f / 16f),
        KernelTap(1, 1, 1f / 16f),
    )

    private val KERNEL_ATKINSON = listOf(
        KernelTap(1, 0, 1f / 8f),
        KernelTap(2, 0, 1f / 8f),
        KernelTap(-1, 1, 1f / 8f),
        KernelTap(0, 1, 1f / 8f),
        KernelTap(1, 1, 1f / 8f),
        KernelTap(0, 2, 1f / 8f),
    )

    private val KERNEL_STUCKI = listOf(
        KernelTap(1, 0, 8f / 42f), KernelTap(2, 0, 4f / 42f),
        KernelTap(-2, 1, 2f / 42f), KernelTap(-1, 1, 4f / 42f), KernelTap(0, 1, 8f / 42f), KernelTap(1, 1, 4f / 42f), KernelTap(2, 1, 2f / 42f),
        KernelTap(-2, 2, 1f / 42f), KernelTap(-1, 2, 2f / 42f), KernelTap(0, 2, 4f / 42f), KernelTap(1, 2, 2f / 42f), KernelTap(2, 2, 1f / 42f),
    )

    private val KERNEL_JARVIS = listOf(
        KernelTap(1, 0, 7f / 48f), KernelTap(2, 0, 5f / 48f),
        KernelTap(-2, 1, 3f / 48f), KernelTap(-1, 1, 5f / 48f), KernelTap(0, 1, 7f / 48f), KernelTap(1, 1, 5f / 48f), KernelTap(2, 1, 3f / 48f),
        KernelTap(-2, 2, 1f / 48f), KernelTap(-1, 2, 3f / 48f), KernelTap(0, 2, 5f / 48f), KernelTap(1, 2, 3f / 48f), KernelTap(2, 2, 1f / 48f),
    )

    /**
     * Rotates, crops/fits, color-adjusts, and dithers [source] to exact panel dimensions [width]x[height].
     * Every pixel in the returned [Bitmap] is guaranteed to be an exact color from [palette].
     */
    fun process(
        source: Bitmap,
        width: Int,
        height: Int,
        palette: PaletteSpec,
        options: ImageProcessOptions,
    ): Bitmap {
        val oriented = if (options.rotationDegrees % 360 != 0) {
            val m = Matrix().apply { postRotate((options.rotationDegrees % 360).toFloat()) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
        } else {
            source
        }

        val scaled = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(scaled)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        when (options.fitMode) {
            FitMode.CROP_FILL -> {
                val srcRatio = oriented.width.toFloat() / oriented.height.toFloat()
                val dstRatio = width.toFloat() / height.toFloat()
                val srcRect = if (srcRatio > dstRatio) {
                    val newW = (oriented.height * dstRatio).roundToInt()
                    val left = (oriented.width - newW) / 2
                    Rect(left, 0, left + newW, oriented.height)
                } else {
                    val newH = (oriented.width / dstRatio).roundToInt()
                    val top = (oriented.height - newH) / 2
                    Rect(0, top, oriented.width, top + newH)
                }
                canvas.drawBitmap(oriented, srcRect, Rect(0, 0, width, height), paint)
            }
            FitMode.FIT_PAD -> {
                val scale = min(width.toFloat() / oriented.width, height.toFloat() / oriented.height)
                val dstW = (oriented.width * scale).roundToInt()
                val dstH = (oriented.height * scale).roundToInt()
                val left = (width - dstW) / 2
                val top = (height - dstH) / 2
                canvas.drawBitmap(
                    oriented,
                    Rect(0, 0, oriented.width, oriented.height),
                    Rect(left, top, left + dstW, top + dstH),
                    paint,
                )
            }
        }

        if (oriented !== source) {
            oriented.recycle()
        }

        val count = width * height
        val pixels = IntArray(count)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)

        // Convert to working RGB float buffers with brightness, contrast, saturation & gamma
        val bufR = FloatArray(count)
        val bufG = FloatArray(count)
        val bufB = FloatArray(count)
        val brightOffset = options.brightness * 2.55f
        val contrast = options.contrast
        val sat = options.saturation
        val gamma = palette.gamma

        for (i in 0 until count) {
            val px = pixels[i]
            var r = ((px ushr 16) and 0xFF).toFloat()
            var g = ((px ushr 8) and 0xFF).toFloat()
            var b = (px and 0xFF).toFloat()

            // Saturation
            if (sat != 1.0f) {
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                r = lum + (r - lum) * sat
                g = lum + (g - lum) * sat
                b = lum + (b - lum) * sat
            }

            // Contrast & brightness
            r = ((r - 128f) * contrast + 128f + brightOffset).coerceIn(0f, 255f)
            g = ((g - 128f) * contrast + 128f + brightOffset).coerceIn(0f, 255f)
            b = ((b - 128f) * contrast + 128f + brightOffset).coerceIn(0f, 255f)

            // Optional panel gamma correction
            if (gamma != 1.0f) {
                r = ((r / 255f).pow(gamma) * 255f).coerceIn(0f, 255f)
                g = ((g / 255f).pow(gamma) * 255f).coerceIn(0f, 255f)
                b = ((b / 255f).pow(gamma) * 255f).coerceIn(0f, 255f)
            }

            bufR[i] = r
            bufG[i] = g
            bufB[i] = b
        }

        val palColors = palette.colors
        val palWeights = palette.weights
        val palR = FloatArray(palColors.size) { ((palColors[it] ushr 16) and 0xFF).toFloat() }
        val palG = FloatArray(palColors.size) { ((palColors[it] ushr 8) and 0xFF).toFloat() }
        val palB = FloatArray(palColors.size) { (palColors[it] and 0xFF).toFloat() }

        fun nearestPaletteIndex(r: Float, g: Float, b: Float): Int {
            var bestIdx = 0
            var bestDist = Float.MAX_VALUE
            for (k in palColors.indices) {
                val dr = r - palR[k]
                val dg = g - palG[k]
                val db = b - palB[k]
                // Perceptual redmean-like RGB weighting + palette color weight
                val rMean = 0.5f * (r + palR[k])
                val dist = ((2f + rMean / 256f) * dr * dr + 4f * dg * dg + (2f + (255f - rMean) / 256f) * db * db) * palWeights[k]
                if (dist < bestDist) {
                    bestDist = dist
                    bestIdx = k
                }
            }
            return bestIdx
        }

        val outPixels = IntArray(count)
        val strength = options.ditherStrength.coerceIn(0f, 1f)

        when (options.algorithm) {
            DitherAlgorithm.NEAREST -> {
                for (i in 0 until count) {
                    outPixels[i] = palColors[nearestPaletteIndex(bufR[i], bufG[i], bufB[i])]
                }
            }

            DitherAlgorithm.BAYER_4X4 -> {
                val spread = 96f * strength
                for (y in 0 until height) {
                    val row = y * width
                    for (x in 0 until width) {
                        val idx = row + x
                        val bias = (BAYER_4X4[y and 3][x and 3] - 0.5f) * spread
                        val r = (bufR[idx] + bias).coerceIn(0f, 255f)
                        val g = (bufG[idx] + bias).coerceIn(0f, 255f)
                        val b = (bufB[idx] + bias).coerceIn(0f, 255f)
                        outPixels[idx] = palColors[nearestPaletteIndex(r, g, b)]
                    }
                }
            }

            DitherAlgorithm.FLOYD_STEINBERG,
            DitherAlgorithm.ATKINSON,
            DitherAlgorithm.STUCKI,
            DitherAlgorithm.JARVIS,
            -> {
                val kernel = when (options.algorithm) {
                    DitherAlgorithm.FLOYD_STEINBERG -> KERNEL_FS
                    DitherAlgorithm.ATKINSON -> KERNEL_ATKINSON
                    DitherAlgorithm.STUCKI -> KERNEL_STUCKI
                    DitherAlgorithm.JARVIS -> KERNEL_JARVIS
                    else -> KERNEL_FS
                }

                // Serpentine scan avoids directional worm artifacts on e-ink panels
                for (y in 0 until height) {
                    val leftToRight = (y and 1) == 0
                    val xStart = if (leftToRight) 0 else width - 1
                    val xEnd = if (leftToRight) width else -1
                    val xStep = if (leftToRight) 1 else -1
                    val row = y * width

                    var x = xStart
                    while (x != xEnd) {
                        val idx = row + x
                        val oldR = bufR[idx].coerceIn(0f, 255f)
                        val oldG = bufG[idx].coerceIn(0f, 255f)
                        val oldB = bufB[idx].coerceIn(0f, 255f)

                        val best = nearestPaletteIndex(oldR, oldG, oldB)
                        outPixels[idx] = palColors[best]

                        val errR = (oldR - palR[best]) * strength
                        val errG = (oldG - palG[best]) * strength
                        val errB = (oldB - palB[best]) * strength

                        for (tap in kernel) {
                            val nx = x + if (leftToRight) tap.dx else -tap.dx
                            val ny = y + tap.dy
                            if (nx in 0 until width && ny in 0 until height) {
                                val nIdx = ny * width + nx
                                bufR[nIdx] += errR * tap.weight
                                bufG[nIdx] += errG * tap.weight
                                bufB[nIdx] += errB * tap.weight
                            }
                        }

                        x += xStep
                    }
                }
            }
        }

        scaled.setPixels(outPixels, 0, width, 0, 0, width, height)
        return scaled
    }
}
