package org.winkwink.app.protocol

import android.content.Context
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max

/**
 * Capacitor energy & NFC power-harvesting simulator matching the TNEPD controller's
 * signal-quality measurements (`0xBD 0x57` / `0xBD 0x51`).
 */
data class PowerProfile(
    val samples: DoubleArray,
    val sampleIntervalSec: Double,
) {
    companion object {
        fun loadFromRaw(context: Context, rawResId: Int): PowerProfile {
            val text = context.resources.openRawResource(rawResId).bufferedReader().use { it.readText() }
            val json = JSONObject(text)
            val arr = json.getJSONArray("datas")
            val samples = DoubleArray(arr.length()) { arr.getDouble(it) }
            val interval = json.optDouble("sample_interval", 0.01)
            return PowerProfile(samples, interval)
        }
    }
}

object PowerSimulator {

    fun scoreMode0(
        profile: DoubleArray,
        vMax: Double,
        vCapLimit: Double,
        vCapInit: Double,
        rRx: Int,
        capF: Double,
        vMin: Double,
        @Suppress("UNUSED_PARAMETER") eff: Double,
        r1: Double,
        r2: Double,
        dt: Double,
    ): Int {
        val n = profile.size
        val scores = IntArray(n)
        val vSrc = if (vMax >= 0.1) vMax else 0.1
        var vCap = vCapInit
        for (i in 0 until n) {
            val iNet = ((vSrc - vCap) / rRx) - ((profile[i] / 1000.0) + r2 + r1)
            vCap += (iNet * dt) / capF
            if (vCap < 0.0) vCap = 0.0
            if (vCap > vSrc) vCap = vSrc
            if (vCap > vCapLimit) vCap = vCapLimit
            scores[i] = (0.5 * capF * (vCap * vCap - vMin * vMin) * 1_000_000.0 * dt).toInt()
        }
        var minScore = scores[0]
        for (s in scores) {
            if (s < minScore) minScore = s
        }
        if (minScore > 0) return minScore
        var sumNeg = 0
        for (i in 10 until n) {
            if (scores[i] < 0) sumNeg += scores[i]
        }
        return sumNeg
    }

    fun scoreMode1(
        profile: DoubleArray,
        vMax: Double,
        vCapLimit: Double,
        vCapInit: Double,
        rRx: Int,
        capF: Double,
        vMin: Double,
        eff: Double,
        r1: Double,
        r2: Double,
        dt: Double,
    ): Int {
        val n = profile.size
        val scores = IntArray(n)
        val vSrc = if (vMax >= 0.1) vMax else 0.1
        val capEff = 0.8 * capF
        val rEff = (rRx * 1.2).toInt().coerceAtLeast(1)
        var vCap = vCapInit
        for (i in 0 until n) {
            val pLoad = (((profile[i] * 1.2) / 1000.0 + r1) * 3.3) / eff
            val iLoad = pLoad / vCap
            var iCharge = (vSrc - vCap) / rEff
            if (iCharge < 0.0) iCharge = 0.0
            val iNet = (iCharge - iLoad) - r2
            vCap += (iNet * dt) / capEff
            if (vCap > vSrc) vCap = vSrc
            if (vCap > vCapLimit) vCap = vCapLimit
            if (vCap < vMin) {
                scores[i] = -(pLoad * 1_000_000.0 * dt).toInt()
                vCap = vMin
            } else {
                scores[i] = (0.5 * capEff * (vCap * vCap - vMin * vMin) * 1_000_000.0 * dt).toInt()
            }
        }
        var minScore = scores[0]
        for (i in 10 until n) {
            if (scores[i] < minScore) minScore = scores[i]
        }
        if (minScore <= 0) {
            var sumNeg = 0
            for (s in scores) {
                if (s < 0) sumNeg += s
            }
            return sumNeg
        }
        return minScore
    }

    fun bestScoreMode1(vRef: Double, vCapMax: Double, capF: Double, vMin: Double, dt: Double): Int {
        val v = if (vRef < 0.1) 0.1 else vRef
        val chosen = if (vCapMax < v) vCapMax else v
        return (0.5 * capF * (chosen * chosen - vMin * vMin) * 1_000_000.0 * dt).toInt()
    }

    fun worstScoreMode1(profile: DoubleArray, eff: Double, r1: Double, dt: Double): Int {
        var total = 0.0
        for (sample in profile) {
            total += (((sample / 1000.0 + r1) * 3.3) / eff) * 1_000_000.0 * dt
        }
        return (-total).toInt()
    }

    fun computeSignalPercent(
        payload: ByteArray,
        hw: BoardHardwareInfo,
        profile: PowerProfile,
    ): Pair<Int, Int> {
        val vMaxMv = ((payload[1].toInt() and 0xFF) shl 8) or (payload[2].toInt() and 0xFF)
        val vLoadMv = ((payload[3].toInt() and 0xFF) shl 8) or (payload[4].toInt() and 0xFF)
        val rRx = ((payload[7].toInt() and 0xFF) shl 8) or (payload[8].toInt() and 0xFF)
        var vCapMv = ((payload[9].toInt() and 0xFF) shl 8) or (payload[10].toInt() and 0xFF)
        if (vCapMv / 1000.0 > hw.vMaxV) {
            vCapMv = (hw.vMaxV * 1000.0).toInt()
        }

        val bestScore: Int
        val worstScore: Int
        val score: Int
        val vCapSim = max(hw.vMinV + 1.0, vCapMv / 1000.0)

        if (hw.hwMode == 0) {
            bestScore = scoreMode0(
                profile.samples, 16.0, 16.0, 12.8, 200,
                hw.capValueF, hw.vMinV, hw.efficiency, hw.r1, hw.r2, profile.sampleIntervalSec
            )
            worstScore = scoreMode0(
                profile.samples, 5.0, 5.0, 4.0, 1000,
                hw.capValueF, hw.vMinV, hw.efficiency, hw.r1, hw.r2, profile.sampleIntervalSec
            )
            score = scoreMode0(
                profile.samples, vMaxMv / 1000.0, hw.vMaxV, vCapSim, rRx.coerceAtLeast(1),
                hw.capValueF, hw.vMinV, hw.efficiency, hw.r1, hw.r2, profile.sampleIntervalSec
            )
        } else {
            bestScore = bestScoreMode1(12.0, hw.vMaxV, hw.capValueF, hw.vMinV, profile.sampleIntervalSec)
            worstScore = worstScoreMode1(profile.samples, hw.efficiency, hw.r1, profile.sampleIntervalSec)
            score = scoreMode1(
                profile.samples, vMaxMv / 1000.0, hw.vMaxV, vCapSim, rRx.coerceAtLeast(1),
                hw.capValueF, hw.vMinV, hw.efficiency, hw.r1, hw.r2, profile.sampleIntervalSec
            )
        }

        val pct = if (score > 0 && bestScore > 0) {
            val ratio = score.toDouble() / bestScore.toDouble()
            val mapped = if (ratio > 0.5) {
                0.7 + ((ratio - 0.5) / 0.5) * 0.3
            } else {
                0.4 + (ratio / 0.5) * 0.3
            }
            (mapped * 100.0).toInt().coerceIn(0, 100)
        } else if (worstScore != 0) {
            ((0.4 - (score.toDouble() / worstScore.toDouble()) * 0.4) * 100.0).toInt().coerceIn(0, 100)
        } else {
            0
        }

        val dropPct = if (vMaxMv > 0) ((abs(vMaxMv - vLoadMv) * 100.0) / vMaxMv).toInt() else 0
        return pct to dropPct
    }
}
