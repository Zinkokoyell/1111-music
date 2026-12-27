package com.zerowaste.music.player.dsp

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

@OptIn(UnstableApi::class)
class SixteenBandEqAudioProcessor : BaseAudioProcessor() {

    private class DspConfig(
        val enabled: Boolean,
        val preampLinear: Double,
        val bandsDb: DoubleArray
    )

    private class BiquadCoeffs(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double
    ) {
        companion object {
            val IDENTITY = BiquadCoeffs(1.0, 0.0, 0.0, 0.0, 0.0)
        }
    }

    @Volatile
    private var pendingConfig = DspConfig(
        enabled = false,
        preampLinear = 1.0,
        bandsDb = DoubleArray(EqPreset.BAND_COUNT)
    )

    private var appliedConfig: DspConfig? = null
    private var appliedSampleRate: Int = -1
    private var bandCoeffs: Array<BiquadCoeffs> = Array(EqPreset.BAND_COUNT) { BiquadCoeffs.IDENTITY }

    private var channelCount: Int = 0
    private var sampleRate: Int = 0
    private var x1: DoubleArray = DoubleArray(0)
    private var x2: DoubleArray = DoubleArray(0)
    private var y1: DoubleArray = DoubleArray(0)
    private var y2: DoubleArray = DoubleArray(0)

    fun updateParams(enabled: Boolean, preampDb: Float, bandsDb: List<Float>) {
        val normalized = DoubleArray(EqPreset.BAND_COUNT) { idx ->
            EqPreset.clampGain(bandsDb.getOrElse(idx) { 0f }).toDouble()
        }
        val preampLinear = dbToLinear(preampDb.toDouble())
        pendingConfig = DspConfig(
            enabled = enabled,
            preampLinear = if (preampLinear.isFinite()) preampLinear else 1.0,
            bandsDb = normalized
        )
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.channelCount <= 0 ||
            inputAudioFormat.sampleRate <= 0
        ) {
            return AudioFormat.NOT_SET
        }
        channelCount = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        val stateSize = channelCount * EqPreset.BAND_COUNT
        x1 = DoubleArray(stateSize)
        x2 = DoubleArray(stateSize)
        y1 = DoubleArray(stateSize)
        y2 = DoubleArray(stateSize)
        appliedSampleRate = -1
        return inputAudioFormat
    }

    override fun onFlush() {
        clearFilterState()
    }

    override fun onReset() {
        channelCount = 0
        sampleRate = 0
        appliedSampleRate = -1
        x1 = DoubleArray(0)
        x2 = DoubleArray(0)
        y1 = DoubleArray(0)
        y2 = DoubleArray(0)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val config = pendingConfig
        val out = replaceOutputBuffer(remaining)
        if (!config.enabled || channelCount <= 0 || sampleRate <= 0) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        if (config !== appliedConfig || sampleRate != appliedSampleRate) {
            bandCoeffs = computeCoeffs(config.bandsDb, sampleRate.toDouble())
            appliedConfig = config
            appliedSampleRate = sampleRate
        }

        inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        out.order(ByteOrder.LITTLE_ENDIAN)

        val totalSamples = remaining / 2
        val channels = channelCount
        val preamp = config.preampLinear
        val coeffs = bandCoeffs
        val localX1 = x1
        val localX2 = x2
        val localY1 = y1
        val localY2 = y2

        var ch = 0
        for (i in 0 until totalSamples) {
            val rawShort = inputBuffer.short
            var sample = (rawShort.toDouble() / 32768.0) * preamp
            val baseOffset = ch * EqPreset.BAND_COUNT

            for (b in 0 until EqPreset.BAND_COUNT) {
                val c = coeffs[b]
                val sIdx = baseOffset + b
                val sx1 = localX1[sIdx]
                val sx2 = localX2[sIdx]
                val sy1 = localY1[sIdx]
                val sy2 = localY2[sIdx]

                val y = c.b0 * sample + c.b1 * sx1 + c.b2 * sx2 - c.a1 * sy1 - c.a2 * sy2
                val safeY = if (y.isFinite()) y else 0.0

                localX2[sIdx] = sx1
                localX1[sIdx] = sample
                localY2[sIdx] = sy1
                localY1[sIdx] = safeY
                sample = safeY
            }

            val limited = softLimit(sample)
            val pcmOut = (limited * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
            out.putShort(pcmOut)

            ch++
            if (ch == channels) ch = 0
        }

        if (remaining % 2 != 0) {
            out.put(inputBuffer.get())
        }
        out.flip()
    }

    private fun clearFilterState() {
        x1.fill(0.0)
        x2.fill(0.0)
        y1.fill(0.0)
        y2.fill(0.0)
    }

    private fun computeCoeffs(bandsDb: DoubleArray, fs: Double): Array<BiquadCoeffs> {
        val nyquistLimit = fs * 0.45
        return Array(EqPreset.BAND_COUNT) { idx ->
            val gainDb = bandsDb[idx]
            if (abs(gainDb) < 1e-4) {
                BiquadCoeffs.IDENTITY
            } else {
                val f0 = EqPreset.frequenciesHz[idx].toDouble().coerceIn(10.0, nyquistLimit)
                when (idx) {
                    0 -> lowShelfCoeffs(f0, fs, gainDb, SHELF_Q)
                    EqPreset.BAND_COUNT - 1 -> highShelfCoeffs(f0, fs, gainDb, SHELF_Q)
                    else -> peakingCoeffs(f0, fs, gainDb, PEAKING_Q)
                }
            }
        }
    }

    private fun peakingCoeffs(f0: Double, fs: Double, gainDb: Double, q: Double): BiquadCoeffs {
        val a = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * f0 / fs
        val sinW = sin(omega)
        val cosW = cos(omega)
        val alpha = sinW / (2.0 * q)

        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cosW
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cosW
        val a2 = 1.0 - alpha / a
        return BiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }

    private fun lowShelfCoeffs(f0: Double, fs: Double, gainDb: Double, q: Double): BiquadCoeffs {
        val a = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * f0 / fs
        val sinW = sin(omega)
        val cosW = cos(omega)
        val alpha = sinW / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val b0 = a * ((a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha)
        val b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW)
        val b2 = a * ((a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha)
        val a0 = (a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha
        val a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW)
        val a2 = (a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha
        return BiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }

    private fun highShelfCoeffs(f0: Double, fs: Double, gainDb: Double, q: Double): BiquadCoeffs {
        val a = 10.0.pow(gainDb / 40.0)
        val omega = 2.0 * PI * f0 / fs
        val sinW = sin(omega)
        val cosW = cos(omega)
        val alpha = sinW / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val b0 = a * ((a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha)
        val b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW)
        val b2 = a * ((a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha)
        val a0 = (a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha
        val a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW)
        val a2 = (a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha
        return BiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }

    internal companion object {
        const val PEAKING_Q = 1.6
        const val SHELF_Q = 0.7071067811865476

        fun dbToLinear(db: Double): Double = 10.0.pow(db / 20.0)

        fun softLimit(sample: Double): Double {
            if (!sample.isFinite()) return 0.0
            val magnitude = abs(sample)
            if (magnitude <= 0.85) return sample
            val sign = if (sample < 0.0) -1.0 else 1.0
            val compressed = 0.85 + 0.15 * tanh((magnitude - 0.85) / 0.15)
            return (sign * compressed).coerceIn(-1.0, 1.0)
        }
    }
}
