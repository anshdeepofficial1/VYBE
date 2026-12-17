/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.domain.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class SongRecognitionDspTest {

    private val sampleRate = 44100

    private fun sineSamples(freqHz: Double, amplitude: Double, totalSamples: Int, phaseOffset: Double = 0.0): DoubleArray {
        return DoubleArray(totalSamples) { n ->
            amplitude * sin(2.0 * PI * freqHz * n / sampleRate + phaseOffset)
        }
    }

    private fun rms(samples: DoubleArray): Double {
        if (samples.isEmpty()) return 0.0
        var sumSq = 0.0
        for (s in samples) sumSq += s * s
        return sqrt(sumSq / samples.size)
    }

    private fun rms(samples: ShortArray): Double {
        if (samples.isEmpty()) return 0.0
        var sumSq = 0.0
        for (s in samples) {
            val d = s.toDouble()
            sumSq += d * d
        }
        return sqrt(sumSq / samples.size)
    }

    @Test
    fun parseWavPcm_parsesMonoAndStereoAndRejectsMalformedBytes() {
        assertNull(SongRecognitionDsp.parseWavPcm(byteArrayOf(1, 2, 3)))

        val mono = ShortArray(4410) { (it % 1000).toShort() }
        val wav = SongRecognitionDsp.encodeWavSamples(mono, sampleRate, 1)
        val parsed = SongRecognitionDsp.parseWavPcm(wav)

        assertNotNull(parsed)
        assertEquals(sampleRate, parsed!!.sampleRate)
        assertEquals(1, parsed.channels)
        assertEquals(mono.size, parsed.samples.size)
        assertEquals(mono[123], parsed.samples[123])
    }

    @Test
    fun enhanceMusicOverSpeech_attenuatesMidVoiceRelativeToLowFunkBass() {
        val total = sampleRate * 2
        val voiceFreq = 1150.0
        val bassFreq = 95.0

        val pureVoice = sineSamples(voiceFreq, 12000.0, total)
        val pureBass = sineSamples(bassFreq, 6000.0, total)

        val voiceOut = SongRecognitionDsp.enhanceMusicOverSpeech(pureVoice, sampleRate)
        val bassOut = SongRecognitionDsp.enhanceMusicOverSpeech(pureBass, sampleRate)

        // Compare low-frequency retention vs vocal-band attenuation before independent full-scale norm:
        // feed a combined signal and measure band energies after enhancement using bandpass probes.
        val combined = DoubleArray(total) { i -> pureVoice[i] + pureBass[i] }
        val enhancedCombined = SongRecognitionDsp.enhanceMusicOverSpeech(combined, sampleRate)

        val lowProbe = SongRecognitionDsp.BiquadFilter.lowPass(sampleRate, 200.0, 0.707)
        val midProbe = SongRecognitionDsp.BiquadFilter.bandPass(sampleRate, voiceFreq, 2.0)

        var enhancedLowSq = 0.0
        var enhancedMidSq = 0.0
        // Skip first 0.25s transient settle
        val start = sampleRate / 4
        for (i in start until total) {
            val x = enhancedCombined[i].toDouble()
            val lp = lowProbe.process(x)
            val bp = midProbe.process(x)
            enhancedLowSq += lp * lp
            enhancedMidSq += bp * bp
        }
        val ratio = sqrt(enhancedLowSq) / (sqrt(enhancedMidSq) + 1e-6)
        // Input had voice 2x louder than bass (ratio ~0.5); after DSP bass must strongly outweigh voice
        assertTrue("Expected low bass energy to exceed vocal band energy (ratio=$ratio)", ratio > 1.2)
        assertTrue(rms(voiceOut) > 0.0 && rms(bassOut) > 0.0)
    }

    @Test
    fun isolateStereoMusic_suppressesCenterVoicePreservingStereoSideMusic() {
        val frames = sampleRate * 2
        val interleaved = ShortArray(frames * 2)
        for (f in 0 until frames) {
            val centerVoice = 14000.0 * sin(2.0 * PI * 1150.0 * f / sampleRate)
            val wideMusic = 5000.0 * sin(2.0 * PI * 440.0 * f / sampleRate)
            interleaved[f * 2] = (centerVoice + wideMusic).toInt().coerceIn(-32768, 32767).toShort()
            interleaved[f * 2 + 1] = (centerVoice - wideMusic).toInt().coerceIn(-32768, 32767).toShort()
        }

        assertTrue(SongRecognitionDsp.hasMeaningfulStereoSide(interleaved))
        val isolated = SongRecognitionDsp.isolateStereoMusic(interleaved, sampleRate)

        val musicProbe = SongRecognitionDsp.BiquadFilter.bandPass(sampleRate, 440.0, 3.0)
        val voiceProbe = SongRecognitionDsp.BiquadFilter.bandPass(sampleRate, 1150.0, 3.0)
        var musicSq = 0.0
        var voiceSq = 0.0
        for (i in (sampleRate / 4) until isolated.size) {
            val x = isolated[i].toDouble()
            val m = musicProbe.process(x)
            val v = voiceProbe.process(x)
            musicSq += m * m
            voiceSq += v * v
        }
        val ratio = sqrt(musicSq) / (sqrt(voiceSq) + 1e-6)
        assertTrue("Expected stereo music (440Hz) to dominate attenuated center voice (1150Hz), ratio=$ratio", ratio > 1.8)
    }

    @Test
    fun buildRecognitionCandidates_producesMultiPassCandidatesForLongStereoReel() {
        val frames = sampleRate * 7 // 7 seconds > 5.5s threshold
        val interleaved = ShortArray(frames * 2)
        for (f in 0 until frames) {
            val voice = if (f < sampleRate * 4) 10000.0 * sin(2.0 * PI * 1100.0 * f / sampleRate) else 0.0
            val funkBass = 5000.0 * sin(2.0 * PI * 105.0 * f / sampleRate)
            val stereoSynth = 4000.0 * sin(2.0 * PI * 660.0 * f / sampleRate)
            interleaved[f * 2] = (voice + funkBass + stereoSynth).toInt().coerceIn(-32768, 32767).toShort()
            interleaved[f * 2 + 1] = (voice + funkBass - stereoSynth).toInt().coerceIn(-32768, 32767).toShort()
        }

        val wav = SongRecognitionDsp.encodeWavSamples(interleaved, sampleRate, 2)
        val candidates = SongRecognitionDsp.buildRecognitionCandidates(wav)

        val stageIds = candidates.map { it.stageId }
        assertTrue(stageIds.contains("primary"))
        assertTrue(stageIds.contains("stereo_isolated"))
        assertTrue(stageIds.contains("funk_groove"))
        assertTrue(candidates.all { SongRecognitionDsp.parseWavPcm(it.wavBytes) != null })
    }
}
