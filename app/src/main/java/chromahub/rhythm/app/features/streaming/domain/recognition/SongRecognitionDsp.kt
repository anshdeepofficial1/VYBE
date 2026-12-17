/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.domain.recognition

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal data class RecognitionAudioCandidate(
    val stageId: String,
    val stageLabel: String,
    val wavBytes: ByteArray
)

internal data class ParsedWavPcm(
    val sampleRate: Int,
    val channels: Int,
    val samples: ShortArray
)

/**
 * Pure-Kotlin PCM preprocessing & vocal-reduction DSP for song recognition.
 *
 * When a user captures a Reel/Short where a creator talks over background funk, phonk, or synth
 * music, passing only raw microphone audio often fails because speech formants (350–2600 Hz)
 * mask musical landmarks. Generating targeted fallback passes gives recognition multiple shots
 * from clean normalization -> stereo center-voice isolation -> steady-beat window selection ->
 * vocal-band-attenuated groove emphasis without delaying clean one-shot tracks.
 */
internal object SongRecognitionDsp {

    private const val TARGET_PEAK = 27850.0 // ~85% of 16-bit full scale
    private const val MAX_GAIN = 8.0
    private const val MIN_TRIMMED_DURATION_SEC = 3.5
    private const val BEST_SEGMENT_WINDOW_SEC = 4.5
    private const val BEST_SEGMENT_STEP_SEC = 0.5
    private const val MIN_STEREO_SIDE_RATIO = 0.08

    fun parseWavPcm(wavBytes: ByteArray): ParsedWavPcm? {
        if (wavBytes.size < 44) return null
        if (
            wavBytes[0] != 'R'.code.toByte() ||
            wavBytes[1] != 'I'.code.toByte() ||
            wavBytes[2] != 'F'.code.toByte() ||
            wavBytes[3] != 'F'.code.toByte() ||
            wavBytes[8] != 'W'.code.toByte() ||
            wavBytes[9] != 'A'.code.toByte() ||
            wavBytes[10] != 'V'.code.toByte() ||
            wavBytes[11] != 'E'.code.toByte()
        ) {
            return null
        }

        var sampleRate = 0
        var channels = 0
        var bitsPerSample = 0
        var audioFormat = 0
        var dataOffset = -1
        var dataSize = 0

        var offset = 12
        while (offset + 8 <= wavBytes.size) {
            val id = String(wavBytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = readLeInt(wavBytes, offset + 4)
            if (chunkSize < 0) return null
            val payloadStart = offset + 8
            val available = (wavBytes.size - payloadStart).coerceAtLeast(0)
            val boundedSize = chunkSize.coerceAtMost(available)

            when (id) {
                "fmt " -> {
                    if (boundedSize < 16) return null
                    audioFormat = readLeShort(wavBytes, payloadStart) and 0xFFFF
                    channels = readLeShort(wavBytes, payloadStart + 2) and 0xFFFF
                    sampleRate = readLeInt(wavBytes, payloadStart + 4)
                    bitsPerSample = readLeShort(wavBytes, payloadStart + 14) and 0xFFFF
                }
                "data" -> {
                    dataOffset = payloadStart
                    dataSize = boundedSize - (boundedSize % 2)
                    break
                }
            }
            val paddedChunk = chunkSize + (chunkSize and 1)
            offset = payloadStart + paddedChunk
            if (offset <= payloadStart) break
        }

        if (audioFormat != 1 || bitsPerSample != 16 || sampleRate <= 0 || channels !in 1..2 || dataOffset < 0 || dataSize <= 0) {
            return null
        }

        val sampleCount = dataSize / 2
        val samples = ShortArray(sampleCount)
        var i = 0
        var p = dataOffset
        while (i < sampleCount && p + 1 < dataOffset + dataSize) {
            samples[i++] = readLeShort(wavBytes, p).toShort()
            p += 2
        }
        return ParsedWavPcm(sampleRate = sampleRate, channels = channels, samples = samples)
    }

    fun buildRecognitionCandidates(wavBytes: ByteArray): List<RecognitionAudioCandidate> {
        val parsed = parseWavPcm(wavBytes)
            ?: return listOf(
                RecognitionAudioCandidate(
                    stageId = "primary",
                    stageLabel = "Matching audio fingerprint…",
                    wavBytes = wavBytes
                )
            )

        val trimmed = trimSilence(parsed.samples, parsed.sampleRate, parsed.channels)
        val candidates = mutableListOf<RecognitionAudioCandidate>()

        val primarySamples = removeDcAndNormalize(trimmed, parsed.channels)
        candidates += RecognitionAudioCandidate(
            stageId = "primary",
            stageLabel = "Matching audio fingerprint…",
            wavBytes = encodeWavSamples(primarySamples, parsed.sampleRate, parsed.channels)
        )

        val mono = toMonoDouble(trimmed, parsed.channels)
        val monoFloatCount = mono.size
        val durationSec = monoFloatCount.toDouble() / parsed.sampleRate.toDouble()

        if (parsed.channels == 2 && hasMeaningfulStereoSide(trimmed)) {
            val sideIsolated = isolateStereoMusic(trimmed, parsed.sampleRate)
            candidates += RecognitionAudioCandidate(
                stageId = "stereo_isolated",
                stageLabel = "Isolating background music from speech…",
                wavBytes = encodeWavSamples(sideIsolated, parsed.sampleRate, 1)
            )
        }

        val bestSlice = if (durationSec > 5.5) {
            selectBestMusicWindow(mono, parsed.sampleRate)
        } else {
            mono
        }

        if (durationSec > 5.5 && bestSlice.size < mono.size) {
            val cleanSegment = normalizeDoubleToShorts(removeDc(bestSlice))
            candidates += RecognitionAudioCandidate(
                stageId = "best_segment",
                stageLabel = "Scanning steadiest groove segment…",
                wavBytes = encodeWavSamples(cleanSegment, parsed.sampleRate, 1)
            )
        }

        val grooveEnhanced = enhanceMusicOverSpeech(bestSlice, parsed.sampleRate)
        candidates += RecognitionAudioCandidate(
            stageId = "funk_groove",
            stageLabel = "Boosting beat & funk harmonics over voice…",
            wavBytes = encodeWavSamples(grooveEnhanced, parsed.sampleRate, 1)
        )

        return candidates
    }

    internal fun selectBestMusicWindow(mono: DoubleArray, sampleRate: Int): DoubleArray {
        val windowSamples = (BEST_SEGMENT_WINDOW_SEC * sampleRate).roundToInt()
        if (mono.size <= windowSamples + sampleRate) return mono

        val stepSamples = (BEST_SEGMENT_STEP_SEC * sampleRate).roundToInt().coerceAtLeast(1)
        val frameSize = (0.05 * sampleRate).roundToInt().coerceAtLeast(64)

        // Pre-compute filtered low/groove (< 260 Hz) and speech-core (~350-2400 Hz) envelopes
        val lowPass = BiquadFilter.lowPass(sampleRate, 260.0, 0.707)
        val speechBp = BiquadFilter.bandPass(sampleRate, 1050.0, 0.9)
        val highPass = BiquadFilter.highPass(sampleRate, 2900.0, 0.707)

        val nFrames = mono.size / frameSize
        if (nFrames <= 0) return mono

        val grooveEnergy = DoubleArray(nFrames)
        val speechEnergy = DoubleArray(nFrames)

        for (f in 0 until nFrames) {
            val start = f * frameSize
            val end = start + frameSize
            var gSum = 0.0
            var sSum = 0.0
            for (i in start until end) {
                val x = mono[i]
                val l = lowPass.process(x)
                val h = highPass.process(x)
                val s = speechBp.process(x)
                gSum += l * l + h * h
                sSum += s * s
            }
            grooveEnergy[f] = sqrt(gSum / frameSize)
            speechEnergy[f] = sqrt(sSum / frameSize)
        }

        val framesPerWindow = (windowSamples / frameSize).coerceAtLeast(1)
        val frameStep = (stepSamples / frameSize).coerceAtLeast(1)

        var bestStartSample = 0
        var bestScore = Double.NEGATIVE_INFINITY
        var frameStart = 0
        while (frameStart + framesPerWindow <= nFrames) {
            var gTotal = 0.0
            var sTotal = 0.0
            var gActive = 0
            for (f in frameStart until frameStart + framesPerWindow) {
                gTotal += grooveEnergy[f]
                sTotal += speechEnergy[f]
                if (grooveEnergy[f] > 180.0) gActive++
            }
            val sustainRatio = gActive.toDouble() / framesPerWindow.toDouble()
            // Favor sustained groove + high music energy relative to speech-band bursts
            val windowScore = ((gTotal + 1e-3) / (sTotal * 0.65 + gTotal * 0.35 + 1.0)) *
                sqrt(gTotal / framesPerWindow + 1.0) * (0.4 + 0.6 * sustainRatio)

            if (windowScore > bestScore) {
                bestScore = windowScore
                bestStartSample = frameStart * frameSize
            }
            frameStart += frameStep
        }

        val safeEnd = (bestStartSample + windowSamples).coerceAtMost(mono.size)
        return mono.copyOfRange(bestStartSample, safeEnd)
    }

    internal fun enhanceMusicOverSpeech(mono: DoubleArray, sampleRate: Int): ShortArray {
        val hpf = BiquadFilter.highPass(sampleRate, 55.0, 0.707)
        val lowShelf = BiquadFilter.lowShelf(sampleRate, 130.0, 4.5, 0.75)
        val voiceCut = BiquadFilter.peakingEq(sampleRate, 1150.0, -10.5, 0.70)
        val shimmerShelf = BiquadFilter.highShelf(sampleRate, 4200.0, 2.0, 0.70)

        val filtered = DoubleArray(mono.size)
        var mean = 0.0
        for (i in mono.indices) {
            var y = hpf.process(mono[i])
            y = lowShelf.process(y)
            y = voiceCut.process(y)
            y = shimmerShelf.process(y)
            filtered[i] = y
            mean += y
        }
        if (filtered.isNotEmpty()) {
            mean /= filtered.size.toDouble()
            for (i in filtered.indices) {
                filtered[i] -= mean
            }
        }
        return normalizeDoubleToShorts(filtered)
    }

    internal fun isolateStereoMusic(interleavedStereo: ShortArray, sampleRate: Int): ShortArray {
        val frames = interleavedStereo.size / 2
        if (frames <= 0) return interleavedStereo

        val midHpf = BiquadFilter.highPass(sampleRate, 55.0, 0.707)
        val midVoiceCut = BiquadFilter.peakingEq(sampleRate, 1150.0, -14.0, 0.65)
        val midLowShelf = BiquadFilter.lowShelf(sampleRate, 140.0, 3.5, 0.75)
        val sideHpf = BiquadFilter.highPass(sampleRate, 55.0, 0.707)

        val out = DoubleArray(frames)
        var mean = 0.0
        for (f in 0 until frames) {
            val l = interleavedStereo[f * 2].toDouble()
            val r = interleavedStereo[f * 2 + 1].toDouble()
            val mid = (l + r) * 0.5
            val side = (l - r) * 0.5

            var midProc = midHpf.process(mid)
            midProc = midVoiceCut.process(midProc)
            midProc = midLowShelf.process(midProc)

            val sideProc = sideHpf.process(side) * 1.2
            val combined = midProc * 0.55 + sideProc
            out[f] = combined
            mean += combined
        }
        mean /= frames.toDouble()
        for (i in out.indices) {
            out[i] -= mean
        }
        return normalizeDoubleToShorts(out)
    }

    internal fun hasMeaningfulStereoSide(interleavedStereo: ShortArray): Boolean {
        val frames = interleavedStereo.size / 2
        if (frames < 512) return false
        var midSq = 0.0
        var sideSq = 0.0
        for (f in 0 until frames) {
            val l = interleavedStereo[f * 2].toDouble()
            val r = interleavedStereo[f * 2 + 1].toDouble()
            val mid = (l + r) * 0.5
            val side = (l - r) * 0.5
            midSq += mid * mid
            sideSq += side * side
        }
        val midRms = sqrt(midSq / frames)
        val sideRms = sqrt(sideSq / frames)
        if (sideRms < 60.0) return false
        return (sideRms / max(midRms, 1.0)) >= MIN_STEREO_SIDE_RATIO
    }

    private fun trimSilence(samples: ShortArray, sampleRate: Int, channels: Int): ShortArray {
        val frames = samples.size / channels
        if (frames <= 0) return samples
        var peak = 0
        for (s in samples) {
            val a = abs(s.toInt())
            if (a > peak) peak = a
        }
        if (peak < 256) return samples

        val threshold = (peak * 0.025).roundToInt().coerceIn(96, 600)
        val blockFrames = (0.05 * sampleRate).roundToInt().coerceAtLeast(1)
        val nBlocks = frames / blockFrames
        if (nBlocks <= 2) return samples

        var firstActiveBlock = -1
        var lastActiveBlock = -1
        for (b in 0 until nBlocks) {
            val startIdx = b * blockFrames * channels
            val endIdx = ((b + 1) * blockFrames * channels).coerceAtMost(samples.size)
            var blockPeak = 0
            for (i in startIdx until endIdx) {
                val a = abs(samples[i].toInt())
                if (a > blockPeak) blockPeak = a
            }
            if (blockPeak >= threshold) {
                if (firstActiveBlock < 0) firstActiveBlock = b
                lastActiveBlock = b
            }
        }
        if (firstActiveBlock < 0) return samples

        val padBlocks = 3
        val startFrame = ((firstActiveBlock - padBlocks).coerceAtLeast(0)) * blockFrames
        val endFrame = ((lastActiveBlock + padBlocks + 1).coerceAtMost(nBlocks)) * blockFrames
        val minFrames = (MIN_TRIMMED_DURATION_SEC * sampleRate).roundToInt()
        if (endFrame - startFrame < minFrames && frames >= minFrames) {
            return samples
        }
        if (startFrame <= 0 && endFrame >= frames) return samples
        return samples.copyOfRange(startFrame * channels, endFrame * channels)
    }

    private fun removeDcAndNormalize(samples: ShortArray, channels: Int): ShortArray {
        if (samples.isEmpty()) return samples
        val doubles = DoubleArray(samples.size)
        for (ch in 0 until channels) {
            var sum = 0.0
            var count = 0
            var i = ch
            while (i < samples.size) {
                sum += samples[i].toDouble()
                count++
                i += channels
            }
            val mean = if (count > 0) sum / count else 0.0
            i = ch
            while (i < samples.size) {
                doubles[i] = samples[i].toDouble() - mean
                i += channels
            }
        }
        return normalizeDoubleToShorts(doubles)
    }

    private fun removeDc(values: DoubleArray): DoubleArray {
        if (values.isEmpty()) return values
        var sum = 0.0
        for (v in values) sum += v
        val mean = sum / values.size.toDouble()
        return DoubleArray(values.size) { values[it] - mean }
    }

    private fun normalizeDoubleToShorts(values: DoubleArray): ShortArray {
        if (values.isEmpty()) return ShortArray(0)
        var peak = 0.0
        for (v in values) {
            val a = abs(v)
            if (a > peak) peak = a
        }
        val gain = if (peak > 1e-3) min(MAX_GAIN, TARGET_PEAK / peak) else 1.0
        return ShortArray(values.size) { idx ->
            (values[idx] * gain).roundToInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private fun toMonoDouble(samples: ShortArray, channels: Int): DoubleArray {
        if (channels == 1) return DoubleArray(samples.size) { samples[it].toDouble() }
        val frames = samples.size / channels
        return DoubleArray(frames) { f ->
            (samples[f * channels].toDouble() + samples[f * channels + 1].toDouble()) * 0.5
        }
    }

    internal fun encodeWavSamples(
        samples: ShortArray,
        sampleRate: Int,
        channels: Int
    ): ByteArray {
        val pcmBytes = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = samples[i].toInt()
            pcmBytes[i * 2] = (s and 0xFF).toByte()
            pcmBytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        val bitsPerSample = 16
        val totalAudioLen = pcmBytes.size.toLong()
        val totalDataLen = totalAudioLen + 36
        val byteRate = sampleRate.toLong() * channels * bitsPerSample / 8
        val out = ByteArrayOutputStream(44 + pcmBytes.size)
        val header = ByteArray(44)
        header[0] = 'R'.code.toByte()
        header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte()
        header[3] = 'F'.code.toByte()
        header[4] = (totalDataLen and 0xff).toByte()
        header[5] = ((totalDataLen shr 8) and 0xff).toByte()
        header[6] = ((totalDataLen shr 16) and 0xff).toByte()
        header[7] = ((totalDataLen shr 24) and 0xff).toByte()
        header[8] = 'W'.code.toByte()
        header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte()
        header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte()
        header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte()
        header[15] = ' '.code.toByte()
        header[16] = 16
        header[20] = 1
        header[22] = channels.toByte()
        header[24] = (sampleRate and 0xff).toByte()
        header[25] = ((sampleRate shr 8) and 0xff).toByte()
        header[26] = ((sampleRate shr 16) and 0xff).toByte()
        header[27] = ((sampleRate shr 24) and 0xff).toByte()
        header[28] = (byteRate and 0xff).toByte()
        header[29] = ((byteRate shr 8) and 0xff).toByte()
        header[30] = ((byteRate shr 16) and 0xff).toByte()
        header[31] = ((byteRate shr 24) and 0xff).toByte()
        header[32] = (channels * bitsPerSample / 8).toByte()
        header[34] = bitsPerSample.toByte()
        header[36] = 'd'.code.toByte()
        header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte()
        header[39] = 'a'.code.toByte()
        header[40] = (totalAudioLen and 0xff).toByte()
        header[41] = ((totalAudioLen shr 8) and 0xff).toByte()
        header[42] = ((totalAudioLen shr 16) and 0xff).toByte()
        header[43] = ((totalAudioLen shr 24) and 0xff).toByte()
        out.write(header)
        out.write(pcmBytes)
        return out.toByteArray()
    }

    private fun readLeInt(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun readLeShort(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    /**
     * RBJ Audio EQ Cookbook 2nd-order Direct Form I biquad filter.
     */
    internal class BiquadFilter private constructor(
        private val b0: Double,
        private val b1: Double,
        private val b2: Double,
        private val a1: Double,
        private val a2: Double
    ) {
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0

        fun process(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            return y
        }

        companion object {
            fun highPass(sampleRate: Int, freqHz: Double, q: Double): BiquadFilter {
                val w0 = 2.0 * PI * freqHz / sampleRate
                val c = cos(w0)
                val alpha = sin(w0) / (2.0 * q)
                val a0 = 1.0 + alpha
                return BiquadFilter(
                    b0 = ((1.0 + c) * 0.5) / a0,
                    b1 = (-(1.0 + c)) / a0,
                    b2 = ((1.0 + c) * 0.5) / a0,
                    a1 = (-2.0 * c) / a0,
                    a2 = (1.0 - alpha) / a0
                )
            }

            fun lowPass(sampleRate: Int, freqHz: Double, q: Double): BiquadFilter {
                val w0 = 2.0 * PI * freqHz / sampleRate
                val c = cos(w0)
                val alpha = sin(w0) / (2.0 * q)
                val a0 = 1.0 + alpha
                return BiquadFilter(
                    b0 = ((1.0 - c) * 0.5) / a0,
                    b1 = (1.0 - c) / a0,
                    b2 = ((1.0 - c) * 0.5) / a0,
                    a1 = (-2.0 * c) / a0,
                    a2 = (1.0 - alpha) / a0
                )
            }

            fun bandPass(sampleRate: Int, freqHz: Double, q: Double): BiquadFilter {
                val w0 = 2.0 * PI * freqHz / sampleRate
                val c = cos(w0)
                val alpha = sin(w0) / (2.0 * q)
                val a0 = 1.0 + alpha
                return BiquadFilter(
                    b0 = alpha / a0,
                    b1 = 0.0,
                    b2 = -alpha / a0,
                    a1 = (-2.0 * c) / a0,
                    a2 = (1.0 - alpha) / a0
                )
            }

            fun peakingEq(sampleRate: Int, freqHz: Double, gainDb: Double, q: Double): BiquadFilter {
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * freqHz / sampleRate
                val c = cos(w0)
                val alpha = sin(w0) / (2.0 * q)
                val a0 = 1.0 + alpha / a
                return BiquadFilter(
                    b0 = (1.0 + alpha * a) / a0,
                    b1 = (-2.0 * c) / a0,
                    b2 = (1.0 - alpha * a) / a0,
                    a1 = (-2.0 * c) / a0,
                    a2 = (1.0 - alpha / a) / a0
                )
            }

            fun lowShelf(sampleRate: Int, freqHz: Double, gainDb: Double, slope: Double): BiquadFilter {
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * freqHz / sampleRate
                val c = cos(w0)
                val s = sin(w0)
                val alpha = (s / 2.0) * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                val a0 = (a + 1.0) + (a - 1.0) * c + twoSqrtAAlpha
                return BiquadFilter(
                    b0 = (a * ((a + 1.0) - (a - 1.0) * c + twoSqrtAAlpha)) / a0,
                    b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * c)) / a0,
                    b2 = (a * ((a + 1.0) - (a - 1.0) * c - twoSqrtAAlpha)) / a0,
                    a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * c)) / a0,
                    a2 = ((a + 1.0) + (a - 1.0) * c - twoSqrtAAlpha) / a0
                )
            }

            fun highShelf(sampleRate: Int, freqHz: Double, gainDb: Double, slope: Double): BiquadFilter {
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * freqHz / sampleRate
                val c = cos(w0)
                val s = sin(w0)
                val alpha = (s / 2.0) * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                val a0 = (a + 1.0) - (a - 1.0) * c + twoSqrtAAlpha
                return BiquadFilter(
                    b0 = (a * ((a + 1.0) + (a - 1.0) * c + twoSqrtAAlpha)) / a0,
                    b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * c)) / a0,
                    b2 = (a * ((a + 1.0) + (a - 1.0) * c - twoSqrtAAlpha)) / a0,
                    a1 = (2.0 * ((a - 1.0) - (a + 1.0) * c)) / a0,
                    a2 = ((a + 1.0) - (a - 1.0) * c - twoSqrtAAlpha) / a0
                )
            }
        }
    }
}
