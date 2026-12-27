package com.zerowaste.music.player.dsp

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@OptIn(UnstableApi::class)
class SixteenBandEqAudioProcessorTest {

    private val sampleRate = 48_000
    private val pcm16Mono = AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT)

    @Test
    fun allPresetsHaveSixteenBandsAndExpectedCount() {
        assertEquals(16, EqPreset.frequenciesHz.size)
        assertEquals(16, EqPreset.frequencyLabels.size)
        assertEquals(16, EqPreset.BASS_BOOSTED_BANDS.size)
        assertEquals(16, EqPreset.INSTRUMENT_SPECIAL_BANDS.size)
        assertEquals(16, EqPreset.ROCK_BANDS.size)
        assertEquals(16, EqPreset.FLAT_BANDS.size)
        assertEquals(-4.5f, EqPreset.preampDbFor(EqMode.BASS_BOOSTED, EqPreset.BASS_BOOSTED_BANDS), 0.001f)
        assertEquals(-2.5f, EqPreset.preampDbFor(EqMode.INSTRUMENT_SPECIAL, EqPreset.INSTRUMENT_SPECIAL_BANDS), 0.001f)
        assertEquals(-3.5f, EqPreset.preampDbFor(EqMode.ROCK, EqPreset.ROCK_BANDS), 0.001f)
    }

    @Test
    fun flatZeroDbIsNearIdentity() {
        val processor = SixteenBandEqAudioProcessor()
        processor.configure(pcm16Mono)
        processor.flush()
        processor.updateParams(enabled = true, preampDb = 0f, bandsDb = EqPreset.FLAT_BANDS)

        val input = generateSine(frequencyHz = 1000.0, frames = 4096, amplitude = 0.5)
        val output = process(processor, input)

        assertEquals(input.size, output.size)
        var maxDiff = 0
        for (i in input.indices) {
            maxDiff = maxOf(maxDiff, abs(input[i].toInt() - output[i].toInt()))
        }
        assertTrue("Expected flat 0 dB to be near-identity, maxDiff=$maxDiff", maxDiff <= 2)
    }

    @Test
    fun bassBoostedIncreases64HzRmsRelativeToFlat() {
        val input = generateSine(frequencyHz = 64.0, frames = 16_384, amplitude = 0.25)

        val flatProc = SixteenBandEqAudioProcessor().apply {
            configure(pcm16Mono)
            flush()
            updateParams(enabled = true, preampDb = 0f, bandsDb = EqPreset.FLAT_BANDS)
        }
        val bassProc = SixteenBandEqAudioProcessor().apply {
            configure(pcm16Mono)
            flush()
            updateParams(
                enabled = true,
                preampDb = EqPreset.preampDbFor(EqMode.BASS_BOOSTED, EqPreset.BASS_BOOSTED_BANDS),
                bandsDb = EqPreset.BASS_BOOSTED_BANDS
            )
        }

        val flatOut = process(flatProc, input)
        val bassOut = process(bassProc, input)

        // Measure steady-state tail to skip initial filter transient
        val skip = 4096
        val flatRms = rms(flatOut, skip)
        val bassRms = rms(bassOut, skip)
        assertTrue(
            "Expected Bass Boosted 64Hz RMS ($bassRms) > flat RMS ($flatRms)",
            bassRms > flatRms * 1.15
        )
    }

    @Test
    fun highGainNeverOverflowsOrProducesNaN() {
        val maxGainBands = List(EqPreset.BAND_COUNT) { EqPreset.MAX_GAIN_DB }
        val processor = SixteenBandEqAudioProcessor().apply {
            configure(pcm16Mono)
            flush()
            updateParams(enabled = true, preampDb = 6f, bandsDb = maxGainBands)
        }

        val hotInput = ShortArray(8192) { idx ->
            if (idx % 2 == 0) Short.MAX_VALUE else Short.MIN_VALUE
        }
        val output = process(processor, hotInput)
        assertEquals(hotInput.size, output.size)
        for (sample in output) {
            assertTrue(sample in Short.MIN_VALUE..Short.MAX_VALUE)
        }
        assertEquals(0.0, SixteenBandEqAudioProcessor.softLimit(Double.NaN), 0.0)
        assertEquals(0.0, SixteenBandEqAudioProcessor.softLimit(Double.POSITIVE_INFINITY), 0.0)
        assertTrue(SixteenBandEqAudioProcessor.softLimit(10.0) <= 1.0)
        assertTrue(SixteenBandEqAudioProcessor.softLimit(-10.0) >= -1.0)
    }

    @Test
    fun unsupportedEncodingReturnsNotSet() {
        val processor = SixteenBandEqAudioProcessor()
        val floatFormat = AudioFormat(sampleRate, 2, C.ENCODING_PCM_FLOAT)
        assertEquals(AudioFormat.NOT_SET, processor.configure(floatFormat))
        assertFalse(processor.isActive)
    }

    @Test
    fun draggingBandWhilePresetActiveSeedsCustomCurve() {
        val controller = EqController.createForTest()
        assertEquals(EqMode.CUSTOM, controller.uiState.value.mode)

        // Edit a custom band before selecting a preset.
        controller.setCustomBandGain(0, 4.5f)
        assertEquals(4.5f, controller.uiState.value.customBandsDb[0], 0.001f)

        controller.selectMode(EqMode.ROCK)
        assertEquals(EqMode.ROCK, controller.uiState.value.mode)
        assertEquals(EqPreset.ROCK_BANDS, controller.uiState.value.activeBandsDb)

        val editedBand = 0
        val draggedGain = -8.0f
        controller.setCustomBandGain(editedBand, draggedGain)

        val customState = controller.uiState.value
        assertEquals(EqMode.CUSTOM, customState.mode)
        assertEquals(draggedGain, customState.customBandsDb[editedBand], 0.001f)
        assertEquals(customState.customBandsDb, customState.activeBandsDb)
        for (index in EqPreset.ROCK_BANDS.indices) {
            if (index != editedBand) {
                assertEquals(
                    "Band $index should retain the Rock preset gain",
                    EqPreset.ROCK_BANDS[index],
                    customState.customBandsDb[index],
                    0.001f
                )
            }
        }

        // Flat reset returns all bands to 0 dB in CUSTOM mode.
        controller.selectMode(EqMode.BASS_BOOSTED)
        controller.resetFlat()
        assertEquals(EqMode.CUSTOM, controller.uiState.value.mode)
        assertEquals(EqPreset.FLAT_BANDS, controller.uiState.value.customBandsDb)
    }

    private fun process(processor: SixteenBandEqAudioProcessor, input: ShortArray): ShortArray {
        val byteBuffer = ByteBuffer.allocateDirect(input.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in input) {
            byteBuffer.putShort(sample)
        }
        byteBuffer.flip()
        processor.queueInput(byteBuffer)
        val outputBuffer = processor.output.order(ByteOrder.LITTLE_ENDIAN)
        val result = ShortArray(outputBuffer.remaining() / 2)
        for (i in result.indices) {
            result[i] = outputBuffer.short
        }
        return result
    }

    private fun generateSine(frequencyHz: Double, frames: Int, amplitude: Double): ShortArray =
        ShortArray(frames) { i ->
            val value = sin(2.0 * PI * frequencyHz * i / sampleRate) * amplitude
            (value * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
        }

    private fun rms(samples: ShortArray, skipFrames: Int): Double {
        var sumSq = 0.0
        val count = (samples.size - skipFrames).coerceAtLeast(1)
        for (i in skipFrames until samples.size) {
            val v = samples[i].toDouble() / 32768.0
            sumSq += v * v
        }
        return sqrt(sumSq / count)
    }
}
