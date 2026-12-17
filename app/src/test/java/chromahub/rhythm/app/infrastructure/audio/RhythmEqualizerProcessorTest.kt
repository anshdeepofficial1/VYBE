/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import chromahub.rhythm.app.util.SmartEqualizerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@androidx.media3.common.util.UnstableApi
class RhythmEqualizerProcessorTest {

    private val sampleRate = 44100
    private val stereoFormat = AudioProcessor.AudioFormat(sampleRate, 2, C.ENCODING_PCM_16BIT)

    private fun generateStereoSineShorts(freqHz: Double, amplitude: Double, frames: Int): ShortArray {
        val pcm = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val sample = (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            pcm[i * 2] = sample
            pcm[i * 2 + 1] = sample
        }
        return pcm
    }

    private fun processThroughProcessor(
        processor: RhythmEqualizerProcessor,
        inputSamples: ShortArray
    ): ShortArray {
        val outputShorts = ArrayList<Short>(inputSamples.size)
        val chunkShorts = 2048 // 1024 stereo frames per queueInput
        var offset = 0
        while (offset < inputSamples.size) {
            val count = minOf(chunkShorts, inputSamples.size - offset)
            val buffer = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.nativeOrder())
            for (i in 0 until count) {
                buffer.putShort(inputSamples[offset + i])
            }
            buffer.flip()
            processor.queueInput(buffer)
            val out = processor.output.order(ByteOrder.nativeOrder())
            val outShorts = out.asShortBuffer()
            while (outShorts.hasRemaining()) {
                outputShorts.add(outShorts.get())
            }
            out.position(out.limit())
            offset += count
        }
        return outputShorts.toShortArray()
    }

    private fun leftChannelRmsSecondHalf(samples: ShortArray): Double {
        val totalFrames = samples.size / 2
        val startFrame = totalFrames / 2
        var sumSq = 0.0
        var count = 0
        for (frame in startFrame until totalFrames) {
            val s = samples[frame * 2].toDouble()
            sumSq += s * s
            count++
        }
        return if (count == 0) 0.0 else sqrt(sumSq / count)
    }

    @Test
    fun configureAndBypass_whenDisabledOrFlat_passesAudioUnmodified() {
        val processor = RhythmEqualizerProcessor()
        val configured = processor.configure(stereoFormat)
        assertEquals(stereoFormat, configured)
        assertTrue(processor.isActive())
        assertFalse(processor.isEnabled())
        assertTrue(processor.isBypassed())

        val input = generateStereoSineShorts(freqHz = 440.0, amplitude = 8000.0, frames = 512)

        // Disabled even with non-flat curve -> bypassed
        processor.setBandLevels(SmartEqualizerManager.PRESET_BASS_BOOST.toFloatArray())
        assertTrue(processor.isBypassed())
        val outDisabled = processThroughProcessor(processor, input)
        assertEquals(input.size, outDisabled.size)
        for (i in input.indices) {
            assertEquals("Disabled EQ should pass sample $i unchanged", input[i], outDisabled[i])
        }

        // Enabled with all-zero Flat curve -> bypassed
        processor.setEnabled(true)
        processor.setBandLevels(SmartEqualizerManager.PRESET_FLAT.toFloatArray())
        assertTrue(processor.isBypassed())
        val outFlat = processThroughProcessor(processor, input)
        assertEquals(input.size, outFlat.size)
        for (i in input.indices) {
            assertEquals("Flat EQ should pass sample $i unchanged", input[i], outFlat[i])
        }
    }

    @Test
    fun bassBoost_boosts62HzSignificantlyMoreThan4kHz() {
        val processor = RhythmEqualizerProcessor()
        processor.configure(stereoFormat)
        processor.setBandLevels(SmartEqualizerManager.PRESET_BASS_BOOST.toFloatArray())
        processor.setEnabled(true)
        assertFalse(processor.isBypassed())

        val frames = 4096
        val lowInput = generateStereoSineShorts(freqHz = 62.5, amplitude = 4000.0, frames = frames)
        val lowOutput = processThroughProcessor(processor, lowInput)
        val lowRms = leftChannelRmsSecondHalf(lowOutput)

        processor.flush()

        val highInput = generateStereoSineShorts(freqHz = 4000.0, amplitude = 4000.0, frames = frames)
        val highOutput = processThroughProcessor(processor, highInput)
        val highRms = leftChannelRmsSecondHalf(highOutput)

        assertTrue(
            "Expected Bass Boost 62.5Hz RMS ($lowRms) > 4kHz RMS ($highRms) * 1.15",
            lowRms > highRms * 1.15
        )
    }

    @Test
    fun vocalPreset_boosts1kHzSignificantlyMoreThan31Hz() {
        val processor = RhythmEqualizerProcessor()
        processor.configure(stereoFormat)
        processor.setBandLevels(SmartEqualizerManager.PRESET_VOCAL.toFloatArray())
        processor.setEnabled(true)
        assertFalse(processor.isBypassed())

        val frames = 6000
        val midInput = generateStereoSineShorts(freqHz = 1000.0, amplitude = 4000.0, frames = frames)
        val midOutput = processThroughProcessor(processor, midInput)
        val midRms = leftChannelRmsSecondHalf(midOutput)

        processor.flush()

        val subInput = generateStereoSineShorts(freqHz = 31.25, amplitude = 4000.0, frames = frames)
        val subOutput = processThroughProcessor(processor, subInput)
        val subRms = leftChannelRmsSecondHalf(subOutput)

        assertTrue(
            "Expected Vocal 1kHz RMS ($midRms) > 31.25Hz RMS ($subRms) * 1.25",
            midRms > subRms * 1.25
        )
    }

    @Test
    fun extremeGainAndParentMirroring_softLimitsWithoutWraparound() {
        val parent = RhythmEqualizerProcessor()
        val child = RhythmEqualizerProcessor().apply {
            setParent(parent)
        }
        child.configure(stereoFormat)

        parent.setBandLevels(FloatArray(RhythmEqualizerProcessor.NUM_BANDS) { 12.0f })
        parent.setEnabled(true)
        assertTrue(child.isEnabled())
        assertFalse(child.isBypassed())

        val loudInput = generateStereoSineShorts(freqHz = 1000.0, amplitude = 30000.0, frames = 2048)
        val output = processThroughProcessor(child, loudInput)
        assertEquals(loudInput.size, output.size)

        var maxAbs = 0
        var maxDelta = 0
        var signFlipAtHighAmplitude = false
        val totalFrames = output.size / 2
        for (frame in 1 until totalFrames) {
            val prev = output[(frame - 1) * 2].toInt()
            val curr = output[frame * 2].toInt()
            val delta = abs(curr - prev)
            maxAbs = maxOf(maxAbs, abs(curr))
            maxDelta = maxOf(maxDelta, delta)
            val crossedZero = (prev < 0 && curr > 0) || (prev > 0 && curr < 0)
            if (crossedZero && abs(prev) > 20000 && abs(curr) > 20000) {
                signFlipAtHighAmplitude = true
            }
        }
        assertTrue("Output must be non-silent", maxAbs > 25000)
        assertTrue("Peak must stay within 16-bit PCM range", maxAbs <= 32767)
        assertFalse("Must never wrap around between opposite rails", signFlipAtHighAmplitude)
        assertTrue(
            "Adjacent sample step must stay far below Short wraparound (~65535), was $maxDelta",
            maxDelta < 35000
        )

        // Verify per-band level API clamps to [-12, +12] dB cleanly
        parent.setBandLevel(3, 18.0f)
        parent.setBandLevel(4, -20.0f)
        assertEquals(12.0f, parent.getBandLevelDb(3), 0.001f)
        assertEquals(-12.0f, parent.getBandLevelDb(4), 0.001f)
    }
}
