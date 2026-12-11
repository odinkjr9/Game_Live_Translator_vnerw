package com.falah.gametranslator

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

class GameVocalFilterProcessor(private val sampleRate: Int = 16000) {

    // 2-stage cascaded band-pass (220 Hz - 3800 Hz) + consonant pre-emphasis for crystal-clear ASR
    private val hpAlpha: Double
    private val lpAlpha: Double

    private var preEmphPrev = 0.0
    private var hp1PrevIn = 0.0
    private var hp1PrevOut = 0.0
    private var hp2PrevIn = 0.0
    private var hp2PrevOut = 0.0

    private var lp1PrevOut = 0.0
    private var lp2PrevOut = 0.0

    private var noiseFloorRms = 125.0
    private var crowdSustainedFrames = 0
    private var currentGain = 1.35
    private var hangoverFrames = 0

    init {
        val dt = 1.0 / sampleRate
        val rcHp = 1.0 / (2.0 * PI * 220.0)
        hpAlpha = rcHp / (rcHp + dt)

        val rcLp = 1.0 / (2.0 * PI * 3800.0)
        lpAlpha = dt / (rcLp + dt)
    }

    data class FrameResult(
        val filteredPcmBytes: ByteArray,
        val isVocalActive: Boolean,
        val vocalRms: Double,
        val isCrowded: Boolean
    )

    fun reset() {
        preEmphPrev = 0.0
        hp1PrevIn = 0.0
        hp1PrevOut = 0.0
        hp2PrevIn = 0.0
        hp2PrevOut = 0.0
        lp1PrevOut = 0.0
        lp2PrevOut = 0.0
        noiseFloorRms = 125.0
        crowdSustainedFrames = 0
        currentGain = 1.35
        hangoverFrames = 0
    }

    fun processFrame(samples: ShortArray, count: Int): FrameResult {
        if (count <= 0) return FrameResult(ByteArray(0), false, 0.0, false)

        val filtered = DoubleArray(count)
        var sumSq = 0.0
        var peakAbs = 0.0
        var zeroCrossings = 0
        var prevSign = 0

        for (i in 0 until count) {
            val raw = samples[i].toDouble()

            // First-order consonant pre-emphasis (y[n] = x[n] - 0.55 * x[n-1]) sharpens speech consonants for Vosk
            val x = raw - 0.55 * preEmphPrev
            preEmphPrev = raw

            val hp1 = hpAlpha * (hp1PrevOut + x - hp1PrevIn)
            hp1PrevIn = x
            hp1PrevOut = hp1

            val hp2 = hpAlpha * (hp2PrevOut + hp1 - hp2PrevIn)
            hp2PrevIn = hp1
            hp2PrevOut = hp2

            val lp1 = lp1PrevOut + lpAlpha * (hp2 - lp1PrevOut)
            lp1PrevOut = lp1

            val lp2 = lp2PrevOut + lpAlpha * (lp1 - lp2PrevOut)
            lp2PrevOut = lp2

            filtered[i] = lp2
            sumSq += lp2 * lp2
            val a = abs(lp2)
            if (a > peakAbs) peakAbs = a

            val sign = when {
                lp2 > 42.0 -> 1
                lp2 < -42.0 -> -1
                else -> 0
            }
            if (sign != 0 && prevSign != 0 && sign != prevSign) {
                zeroCrossings++
            }
            if (sign != 0) prevSign = sign
        }

        val rms = sqrt(sumSq / count)
        val zcrRatio = zeroCrossings.toDouble() / count.toDouble()
        val crestFactor = if (rms > 1.0) peakAbs / rms else 0.0

        if (rms < noiseFloorRms * 1.5) {
            noiseFloorRms = (noiseFloorRms * 0.90 + rms * 0.10).coerceIn(85.0, 920.0)
        } else if (crestFactor < 2.15 && rms > 220.0) {
            noiseFloorRms = (noiseFloorRms * 0.85 + rms * 0.15).coerceIn(105.0, 1350.0)
        }

        if (rms > 310.0 && crestFactor < 2.2) {
            crowdSustainedFrames = (crowdSustainedFrames + 1).coerceAtMost(100)
        } else {
            crowdSustainedFrames = (crowdSustainedFrames - 2).coerceAtLeast(0)
        }
        val isCrowded = crowdSustainedFrames >= 18

        val snrMultiplier = if (isCrowded) 2.10 else 1.70
        val minCrest = if (isCrowded) 2.20 else 1.80
        val energyThreshold = maxOf(195.0, noiseFloorRms * snrMultiplier)
        val isSpeechLikeZcr = zcrRatio in 0.022..0.45
        val rawVocalDetected = (rms >= energyThreshold) && isSpeechLikeZcr && (crestFactor >= minCrest)

        if (rawVocalDetected) {
            hangoverFrames = if (isCrowded) 6 else 8
        } else if (hangoverFrames > 0) {
            hangoverFrames--
        }

        val isVocal = rawVocalDetected || (hangoverFrames > 0 && rms >= noiseFloorRms * 1.30)

        val targetGain = if (isVocal) {
            if (rms > 1.0) (4900.0 / rms).coerceIn(1.0, 3.4) else 2.1
        } else {
            0.04
        }

        val alphaGain = if (targetGain > currentGain) 0.36 else 0.18
        currentGain += alphaGain * (targetGain - currentGain)

        val buf = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) {
            var v = filtered[i] * currentGain
            if (abs(v) > 27500.0) {
                val sign = if (v >= 0) 1.0 else -1.0
                v = sign * (27500.0 + (abs(v) - 27500.0) * 0.22)
            }
            buf.putShort(v.toInt().coerceIn(-32000, 32000).toShort())
        }

        return FrameResult(buf.array(), isVocal, rms, isCrowded)
    }
}
