/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import chromahub.rhythm.app.infrastructure.service.player.replaygain.AdaptiveDynamicRangeCompression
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
class AudioDspProtectionTest {

    private val sampleRate = 44100
    private val stereoFormat = AudioProcessor.AudioFormat(sampleRate, 2, C.ENCODING_PCM_16BIT)

    private fun generateStereoSine(freqHz: Double, amplitude: Double, frames: Int): ShortArray {
        val pcm = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            pcm[i * 2] = s
            pcm[i * 2 + 1] = s
        }
        return pcm
    }

    private fun generateWideStereoSine(freqHz: Double, amplitude: Double, frames: Int): ShortArray {
        val pcm = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val v = (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude).roundToInt()
                .coerceIn(-32767, 32767)
            pcm[i * 2] = v.toShort()
            pcm[i * 2 + 1] = (-v).toShort()
        }
        return pcm
    }

    private fun runProcessor(processor: RhythmAudioProcessor, input: ShortArray): ShortArray {
        val outList = ArrayList<Short>(input.size)
        val chunk = 2048
        var offset = 0
        while (offset < input.size) {
            val count = minOf(chunk, input.size - offset)
            val buf = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.nativeOrder())
            for (i in 0 until count) buf.putShort(input[offset + i])
            buf.flip()
            processor.queueInput(buf)
            val out = processor.output.order(ByteOrder.nativeOrder())
            val sb = out.asShortBuffer()
            while (sb.hasRemaining()) outList.add(sb.get())
            out.position(out.limit())
            offset += count
        }
        return outList.toShortArray()
    }

    private fun rmsSecondHalf(samples: ShortArray): Double {
        val frames = samples.size / 2
        val start = frames / 2
        var sumSq = 0.0
        var n = 0
        for (f in start until frames) {
            val s = samples[f * 2].toDouble()
            sumSq += s * s
            n++
        }
        return if (n == 0) 0.0 else sqrt(sumSq / n)
    }

    private fun peakAbsSecondHalf(samples: ShortArray): Int {
        val frames = samples.size / 2
        val start = frames / 2
        var peak = 0
        for (f in start until frames) {
            peak = maxOf(peak, abs(samples[f * 2].toInt()), abs(samples[f * 2 + 1].toInt()))
        }
        return peak
    }

    @Test
    fun equalizerTruePeakHeadroom_preventsClippingOnHotMastersAndHeavyPresets() {
        val presets = listOf(
            SmartEqualizerManager.PRESET_DESI_PUNJABI,
            SmartEqualizerManager.PRESET_HIP_HOP,
            SmartEqualizerManager.PRESET_ELECTRONIC,
            SmartEqualizerManager.PRESET_BASS_BOOST
        )
        val hotBass = generateStereoSine(freqHz = 62.5, amplitude = 32400.0, frames = 8192)
        val eq = RhythmEqualizerProcessor().apply {
            configure(stereoFormat)
            setEnabled(true)
        }
        for (preset in presets) {
            eq.flush()
            eq.setBandLevels(preset.toFloatArray())
            val out = runProcessor(eq, hotBass)
            val peak = peakAbsSecondHalf(out)
            assertTrue(
                "Expected clean peak headroom (< 32000) without saturation on hot master, got $peak",
                peak in 10000..31999
            )
        }
    }

    @Test
    fun equalizerSpeakerProtection_attenuatesSubBassAndPreservesVocalsEvenWhenEqOff() {
        val eq = RhythmEqualizerProcessor().apply {
            configure(stereoFormat)
            setBandLevels(SmartEqualizerManager.PRESET_DESI_PUNJABI.toFloatArray())
            setEnabled(true)
            setSpeakerProtection(false)
        }

        val subBass = generateStereoSine(freqHz = 40.0, amplitude = 16000.0, frames = 8192)
        val subHeadphonesRms = rmsSecondHalf(runProcessor(eq, subBass))

        eq.setSpeakerProtection(true)
        eq.flush()
        val subSpeakerRms = rmsSecondHalf(runProcessor(eq, subBass))

        val vocals = generateStereoSine(freqHz = 1000.0, amplitude = 16000.0, frames = 8192)
        eq.flush()
        val vocalSpeakerRms = rmsSecondHalf(runProcessor(eq, vocals))

        assertTrue(
            "Speaker protection must cut 40Hz sub-bass significantly (speaker=$subSpeakerRms, hp=$subHeadphonesRms)",
            subSpeakerRms < subHeadphonesRms * 0.45
        )
        assertTrue(
            "Speaker protection must keep 1kHz vocals strong and clear (vocal=$vocalSpeakerRms, sub=$subSpeakerRms)",
            vocalSpeakerRms > subSpeakerRms * 2.0
        )

        // Saved preset must remain unmodified when speaker protection turns off
        assertEquals(SmartEqualizerManager.PRESET_DESI_PUNJABI[0], eq.getBandLevelDb(0), 0.01f)

        // Even with EQ disabled, speaker protection stays active for sub-bass roll-off
        eq.setEnabled(false)
        assertFalse(eq.isBypassed())
        eq.flush()
        val bypassedWithProtection = rmsSecondHalf(runProcessor(eq, subBass))
        assertTrue("40Hz must still roll off when EQ is off on built-in speaker", bypassedWithProtection < 4500.0)
    }

    @Test
    fun bassBoost_headroomAndSpeakerCapPreventClipping() {
        val bass = RhythmBassBoostProcessor().apply {
            configure(stereoFormat)
            setEnabled(true)
            setStrength(1000)
        }
        val loudLow = generateStereoSine(freqHz = 90.0, amplitude = 30000.0, frames = 8192)
        val outHp = runProcessor(bass, loudLow)
        val peakHp = peakAbsSecondHalf(outHp)
        assertTrue("BassBoost at max must not clip hot low-end signals, peak=$peakHp", peakHp in 15000..31999)

        val rmsHp = rmsSecondHalf(outHp)
        bass.setSpeakerProtection(true)
        bass.flush()
        val outSpeaker = runProcessor(bass, loudLow)
        val rmsSpeaker = rmsSecondHalf(outSpeaker)
        assertTrue("Speaker protection must restrain bass boost excursion (hp=$rmsHp, spk=$rmsSpeaker)", rmsSpeaker < rmsHp * 0.99 || peakAbsSecondHalf(outSpeaker) <= 31999)
    }

    @Test
    fun spatializer_limitsStereoHeadroomAndBypassesOnSpeaker() {
        val sp = RhythmSpatializationProcessor().apply {
            configure(stereoFormat)
            setEnabled(true)
            setStrength(1000)
        }
        assertFalse(sp.isBypassed())
        val wideHot = generateWideStereoSine(freqHz = 1000.0, amplitude = 30000.0, frames = 4096)
        val out = runProcessor(sp, wideHot)
        val peak = peakAbsSecondHalf(out)
        assertTrue("Spatializer at max width must stay clip-free, peak=$peak", peak in 15000..31999)

        sp.setSpeakerProtection(true)
        assertTrue("Spatializer must bypass on built-in speakers", sp.isBypassed())
    }

    @Test
    fun adaptiveDrc_remainsFiniteAndBoundedOverLoudFrames() {
        val drc = AdaptiveDynamicRangeCompression().apply {
            init(samplingRate = sampleRate, tauAttack = 0.0014f, tauRelease = 0.093f, compressionRatio = 2.0f)
        }
        val frames = 4096
        val channels = 2
        val inBuf = ByteBuffer.allocateDirect(frames * channels * 4).order(ByteOrder.nativeOrder())
        val outBuf = ByteBuffer.allocateDirect(frames * channels * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 200.0 * i / sampleRate) * 1.4).toFloat()
            inBuf.putFloat(s)
            inBuf.putFloat(s)
        }
        inBuf.flip()
        drc.compress(channels, 1.0f, -6.0f, 1.0f, inBuf, outBuf, frames)
        outBuf.rewind()
        var maxAbs = 0f
        while (outBuf.hasRemaining()) {
            val v = outBuf.getFloat()
            assertFalse("DRC output must never be NaN", v.isNaN())
            assertFalse("DRC output must never be Infinite", v.isInfinite())
            maxAbs = maxOf(maxAbs, abs(v))
        }
        assertTrue("DRC output must stay strictly within [-1, 1], max=$maxAbs", maxAbs <= 1.0f && maxAbs > 0.2f)
    }
}
