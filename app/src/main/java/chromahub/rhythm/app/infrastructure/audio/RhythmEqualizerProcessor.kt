/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.audio

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * Software 10-band peaking graphic equalizer AudioProcessor.
 *
 * Runs directly inside ExoPlayer's [DefaultAudioSink] PCM chain so equalization works identically
 * over speakers, wired headphones, USB DACs (non-exclusive routing), and Bluetooth A2DP without
 * attaching a hardware [android.media.audiofx.Equalizer] to AudioFlinger (which can mute A2DP on
 * Samsung One UI / modern Android devices).
 */
@OptIn(UnstableApi::class)
class RhythmEqualizerProcessor : RhythmAudioProcessor() {

    companion object {
        private const val TAG = "RhythmEqualizerProc"
        const val NUM_BANDS = 10
        private const val BAND_Q = 1.41421356 // 1-octave Q for smooth musical summing
        val CENTER_FREQUENCIES_HZ = floatArrayOf(
            31.25f, 62.5f, 125f, 250f, 500f,
            1000f, 2000f, 4000f, 8000f, 16000f
        )

        /** Converts a 5-band UI array to 10 standard octave bands if a legacy caller passes 5 bands. */
        fun normalizeTo10Bands(levels: FloatArray): FloatArray {
            if (levels.isEmpty()) return FloatArray(NUM_BANDS)
            if (levels.size == NUM_BANDS) {
                return FloatArray(NUM_BANDS) { idx -> levels[idx].coerceIn(-12f, 12f) }
            }
            val result = FloatArray(NUM_BANDS)
            if (levels.size == 1) {
                result.fill(levels[0].coerceIn(-12f, 12f))
                return result
            }
            val ratio = (levels.size - 1).toFloat() / (NUM_BANDS - 1).toFloat()
            for (i in 0 until NUM_BANDS) {
                val srcPos = i * ratio
                val lo = srcPos.toInt().coerceIn(0, levels.lastIndex)
                val hi = (lo + 1).coerceIn(0, levels.lastIndex)
                val frac = srcPos - lo
                result[i] = (levels[lo] * (1f - frac) + levels[hi] * frac).coerceIn(-12f, 12f)
            }
            return result
        }
    }

    private class BiquadCoeffs(
        val active: Boolean,
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double
    )

    private class EqSnapshot(
        val version: Long,
        val bandsDb: FloatArray,
        val preampLinear: Float,
        val allFlat: Boolean,
        val builtSampleRate: Int,
        val coeffs: Array<BiquadCoeffs>
    )

    @Volatile
    private var parentProcessor: RhythmEqualizerProcessor? = null

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var bandLevelsDb: FloatArray = FloatArray(NUM_BANDS)

    @Volatile
    private var configVersion: Long = 1L

    @Volatile
    private var cachedSnapshot: EqSnapshot? = null

    // Direct Form II Transposed filter states: [band][channel * 2 + stateIndex(z1=0, z2=1)]
    private var filterStates: Array<DoubleArray> = Array(NUM_BANDS) { DoubleArray(4) }
    private var allocatedChannels: Int = 2
    private var appliedSnapshotVersion: Long = -1L

    fun setParent(parent: RhythmEqualizerProcessor?) {
        this.parentProcessor = parent
    }

    fun setEnabled(enable: Boolean) {
        if (this.enabled != enable) {
            this.enabled = enable
            if (!enable) {
                clearFilterStates()
            }
            runCatching { Log.d(TAG, "Software EQ enabled: $enable") }
        }
    }

    override fun isEnabled(): Boolean = parentProcessor?.isEnabled() ?: enabled

    fun setBandLevels(levels: FloatArray) {
        val normalized = normalizeTo10Bands(levels)
        synchronized(this) {
            bandLevelsDb = normalized
            configVersion++
            cachedSnapshot = null
        }
        runCatching {
            Log.d(TAG, "Updated software EQ bands: ${normalized.joinToString(",") { "%.1f".format(it) }}")
        }
    }

    fun setBandLevel(bandIndex: Int, levelDb: Float) {
        if (bandIndex !in 0 until NUM_BANDS) return
        synchronized(this) {
            val copy = bandLevelsDb.copyOf()
            copy[bandIndex] = levelDb.coerceIn(-12f, 12f)
            bandLevelsDb = copy
            configVersion++
            cachedSnapshot = null
        }
    }

    fun getBandLevels(): FloatArray {
        val p = parentProcessor
        return p?.getBandLevels() ?: bandLevelsDb.copyOf()
    }

    fun getBandLevelDb(bandIndex: Int): Float {
        if (bandIndex !in 0 until NUM_BANDS) return 0f
        return parentProcessor?.getBandLevelDb(bandIndex) ?: bandLevelsDb[bandIndex]
    }

    private fun readSnapshot(currentSampleRate: Int): EqSnapshot {
        val p = parentProcessor
        if (p != null) {
            return p.readSnapshot(currentSampleRate)
        }
        val safeRate = currentSampleRate.coerceAtLeast(8_000)
        val existing = cachedSnapshot
        if (existing != null && existing.version == configVersion && existing.builtSampleRate == safeRate) {
            return existing
        }
        return synchronized(this) {
            val recheck = cachedSnapshot
            if (recheck != null && recheck.version == configVersion && recheck.builtSampleRate == safeRate) {
                return recheck
            }
            val bands = bandLevelsDb.copyOf()
            val maxBoostDb = bands.maxOrNull()?.coerceAtLeast(0f) ?: 0f
            // Compensate part of peak positive boost so boosted EQ stays loud and punchy without hard clipping.
            val headroomDb = maxBoostDb * 0.45f
            val preampLinear = 10.0.pow(-headroomDb / 20.0).toFloat()
            var anyActive = false
            val coeffs = Array(NUM_BANDS) { idx ->
                val gainDb = bands[idx].toDouble()
                if (abs(gainDb) < 0.05) {
                    BiquadCoeffs(active = false, b0 = 1.0, b1 = 0.0, b2 = 0.0, a1 = 0.0, a2 = 0.0)
                } else {
                    anyActive = true
                    computePeakingBiquad(
                        fcHz = CENTER_FREQUENCIES_HZ[idx].toDouble().coerceAtMost(safeRate * 0.45),
                        fsHz = safeRate.toDouble(),
                        q = BAND_Q,
                        gainDb = gainDb
                    )
                }
            }
            EqSnapshot(
                version = configVersion,
                bandsDb = bands,
                preampLinear = preampLinear,
                allFlat = !anyActive,
                builtSampleRate = safeRate,
                coeffs = coeffs
            ).also { cachedSnapshot = it }
        }
    }

    private fun computePeakingBiquad(
        fcHz: Double,
        fsHz: Double,
        q: Double,
        gainDb: Double
    ): BiquadCoeffs {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * fcHz / fsHz
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * q)

        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cosW0
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cosW0
        val a2 = 1.0 - alpha / a

        return BiquadCoeffs(
            active = true,
            b0 = b0 / a0,
            b1 = b1 / a0,
            b2 = b2 / a0,
            a1 = a1 / a0,
            a2 = a2 / a0
        )
    }

    override fun isBypassed(): Boolean {
        if (!isEnabled()) return true
        val snapshot = readSnapshot(sampleRate)
        return snapshot.allFlat
    }

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val outputFormat = super.configure(inputAudioFormat)
        allocateFilterStates(inputAudioFormat.channelCount.coerceAtLeast(1))
        clearFilterStates()
        appliedSnapshotVersion = -1L
        return outputFormat
    }

    override fun flush() {
        super.flush()
        clearFilterStates()
    }

    fun onProcessorFlushed() {
        clearFilterStates()
    }

    private fun allocateFilterStates(channels: Int) {
        if (channels != allocatedChannels || filterStates[0].size != channels * 2) {
            allocatedChannels = channels
            filterStates = Array(NUM_BANDS) { DoubleArray(channels * 2) }
        }
    }

    private fun clearFilterStates() {
        for (band in filterStates.indices) {
            filterStates[band].fill(0.0)
        }
    }

    private fun softLimitSample(sample: Float): Float {
        val absValue = abs(sample)
        val threshold = 0.85f
        if (absValue <= threshold) return sample
        val over = absValue - threshold
        val maxOver = 1.0f - threshold
        val limited = threshold + over / (1.0f + over / maxOver)
        return sign(sample) * limited
    }

    override fun processSamples(samples: ShortArray, sampleCount: Int) {
        if (!isEnabled()) return
        val snapshot = readSnapshot(sampleRate)
        if (snapshot.allFlat) return

        val channels = channelCount.coerceAtLeast(1)
        allocateFilterStates(channels)
        val preamp = snapshot.preampLinear.toDouble()
        val coeffs = snapshot.coeffs

        // Reset filter memory cleanly only if channel format changed; keep continuity across preset switches.
        if (appliedSnapshotVersion != snapshot.version) {
            appliedSnapshotVersion = snapshot.version
        }

        var ch = 0
        for (i in 0 until sampleCount) {
            var y = (samples[i] / 32768.0) * preamp
            val sOffset = ch * 2
            for (b in 0 until NUM_BANDS) {
                val c = coeffs[b]
                if (!c.active) continue
                val st = filterStates[b]
                val z1 = st[sOffset]
                val z2 = st[sOffset + 1]
                val out = c.b0 * y + z1
                st[sOffset] = c.b1 * y - c.a1 * out + z2
                st[sOffset + 1] = c.b2 * y - c.a2 * out
                y = out
            }
            val limited = softLimitSample(y.toFloat())
            val scaled = (limited * 32767.0f).toInt().coerceIn(-32768, 32767)
            samples[i] = scaled.toShort()

            ch++
            if (ch == channels) ch = 0
        }
    }
}
