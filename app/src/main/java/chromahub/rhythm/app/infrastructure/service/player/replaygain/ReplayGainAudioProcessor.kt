/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.service.player.replaygain

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.Log
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.ToFloatPcmAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.abs

@androidx.media3.common.util.UnstableApi
class ReplayGainAudioProcessor : BaseAudioProcessor() {
    companion object {
        private const val TAG = "ReplayGainAP"
    }

    @Volatile
    private var compressor: AdaptiveDynamicRangeCompression? = null
    var mode = ReplayGainUtil.Mode.None
        private set
    var rgGain = 0 // dB
        private set
    var nonRgGain = 0 // dB
        private set
    var boostGain = 0 // dB
        private set
    var offloadEnabled = false
        private set
    var reduceGain = false
        private set
    var settingsChangedListener: (() -> Unit)? = null
    var boostGainChangedListener: (() -> Unit)? = null
    var offloadEnabledChangedListener: (() -> Unit)? = null
    private val toFloatPcmAudioProcessor = ToFloatPcmAudioProcessor()
    private val dspLock = Any()
    @Volatile
    var targetGain = 1f
        private set
    @Volatile
    var currentGain = 1f
        private set
    val gain: Float
        get() = targetGain
    @Volatile
    private var kneeThresholdDb: Float? = null
    private var compressorNeedsInit = false
    private var outputFloat: Boolean? = null
    private var pendingOutputFloat: Boolean? = null
    private var floatScratchBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    @Volatile
    private var tags: ReplayGainUtil.ReplayGainInfo? = null

    private fun scaleByte(sample: Byte, gain: Float): Byte =
        (sample.toInt() * gain).toInt().coerceIn(Byte.MIN_VALUE.toInt(), Byte.MAX_VALUE.toInt()).toByte()

    private fun scaleShort(sample: Short, gain: Float): Short =
        (sample.toInt() * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    private fun scaleInt24(sample: Int, gain: Float): Int =
        (sample.toDouble() * gain).toLong().coerceIn(-8_388_608L, 8_388_607L).toInt()

    private fun scaleInt32(sample: Int, gain: Float): Int =
        (sample.toDouble() * gain).toLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

    private fun pcmSampleToFloat(input: ByteBuffer, encoding: Int): Float = when (encoding) {
        C.ENCODING_PCM_8BIT -> (input.get().toInt()) / 128f
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> input.getShort() / 32768f
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
            val s = Util.getInt24(input, input.position())
            input.position(input.position() + 3)
            s / 8_388_608f
        }
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> (input.getInt() / 2_147_483_648.0).toFloat()
        C.ENCODING_PCM_FLOAT -> input.getFloat()
        else -> 0f
    }

    private fun putFloatAsPcmSample(output: ByteBuffer, encoding: Int, sample: Float) {
        val clamped = sample.coerceIn(-1f, 1f)
        when (encoding) {
            C.ENCODING_PCM_8BIT -> output.put((clamped * 127f).toInt().coerceIn(Byte.MIN_VALUE.toInt(), Byte.MAX_VALUE.toInt()).toByte())
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN ->
                output.putShort((clamped * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN ->
                Util.putInt24(output, (clamped * 8_388_607.0).toLong().coerceIn(-8_388_608L, 8_388_607L).toInt())
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN ->
                output.putInt((clamped * 2_147_483_647.0).toLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt())
            C.ENCODING_PCM_FLOAT -> output.putFloat(clamped)
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val frameCount = if (inputAudioFormat.bytesPerFrame > 0) {
            inputBuffer.remaining() / inputAudioFormat.bytesPerFrame
        } else {
            0
        }
        val outputBuffer = replaceOutputBuffer(frameCount * outputAudioFormat.bytesPerFrame)
        if (frameCount > 0 && inputBuffer.hasRemaining()) {
            val localTargetGain: Float
            val localCurrentGain: Float
            val localThreshold: Float?
            val activeCompressor: AdaptiveDynamicRangeCompression?

            synchronized(dspLock) {
                localTargetGain = targetGain
                localCurrentGain = currentGain
                localThreshold = kneeThresholdDb
                if (localThreshold != null && inputAudioFormat.sampleRate > 0) {
                    val instance = compressor ?: AdaptiveDynamicRangeCompression().also { compressor = it }
                    if (compressorNeedsInit) {
                        instance.init(
                            inputAudioFormat.sampleRate,
                            ReplayGainUtil.TAU_ATTACK,
                            ReplayGainUtil.TAU_RELEASE,
                            ReplayGainUtil.RATIO
                        )
                        compressorNeedsInit = false
                    }
                    activeCompressor = instance
                } else {
                    activeCompressor = null
                }
            }

            if (activeCompressor != null && localThreshold != null) {
                val sampleCount = frameCount * inputAudioFormat.channelCount
                if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
                    activeCompressor.compress(
                        inputAudioFormat.channelCount,
                        localTargetGain,
                        localThreshold,
                        1f,
                        inputBuffer,
                        outputBuffer,
                        frameCount
                    )
                    inputBuffer.position(inputBuffer.limit())
                    outputBuffer.position(frameCount * outputAudioFormat.bytesPerFrame)
                } else {
                    val neededBytes = sampleCount * 4
                    if (floatScratchBuffer.capacity() < neededBytes * 2) {
                        floatScratchBuffer = ByteBuffer
                            .allocateDirect(neededBytes * 2)
                            .order(java.nio.ByteOrder.nativeOrder())
                    }
                    val floatIn = floatScratchBuffer.duplicate().order(java.nio.ByteOrder.nativeOrder())
                    floatIn.position(0)
                    floatIn.limit(neededBytes)
                    val floatOut = floatScratchBuffer.duplicate().order(java.nio.ByteOrder.nativeOrder())
                    floatOut.position(neededBytes)
                    floatOut.limit(neededBytes * 2)

                    for (i in 0 until sampleCount) {
                        floatIn.putFloat(i * 4, pcmSampleToFloat(inputBuffer, inputAudioFormat.encoding))
                    }
                    floatIn.position(0)
                    val slicedOut = floatOut.slice().order(java.nio.ByteOrder.nativeOrder())
                    activeCompressor.compress(
                        inputAudioFormat.channelCount,
                        localTargetGain,
                        localThreshold,
                        1f,
                        floatIn,
                        slicedOut,
                        frameCount
                    )
                    for (i in 0 until sampleCount) {
                        putFloatAsPcmSample(outputBuffer, inputAudioFormat.encoding, slicedOut.getFloat(i * 4))
                    }
                }
                currentGain = localTargetGain
            } else {
                if (localCurrentGain == 1f && localTargetGain == 1f) {
                    outputBuffer.put(inputBuffer)
                } else {
                    val needsRamp = abs(localTargetGain - localCurrentGain) > 0.0001f
                    if (!needsRamp) {
                        val g = localTargetGain
                        while (inputBuffer.hasRemaining()) {
                            when (inputAudioFormat.encoding) {
                                C.ENCODING_PCM_8BIT -> outputBuffer.put(
                                    scaleByte(inputBuffer.get(), g)
                                )

                                C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN ->
                                    outputBuffer.putShort(
                                        scaleShort(inputBuffer.getShort(), g)
                                    )

                                C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                                    Util.putInt24(
                                        outputBuffer, scaleInt24(Util.getInt24(
                                            inputBuffer,
                                            inputBuffer.position()
                                        ), g)
                                    )
                                    inputBuffer.position(inputBuffer.position() + 3)
                                }

                                C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN ->
                                    outputBuffer.putInt(scaleInt32(inputBuffer.getInt(), g))

                                C.ENCODING_PCM_FLOAT -> outputBuffer.putFloat(
                                    (inputBuffer.getFloat() * g).coerceIn(-1f, 1f)
                                )

                                C.ENCODING_PCM_DOUBLE -> outputBuffer.putDouble(
                                    (inputBuffer.getDouble() * g).coerceIn(-1.0, 1.0)
                                )

                                else -> throw IllegalStateException("unreachable, bad encoding")
                            }
                        }
                        currentGain = localTargetGain
                    } else {
                        val gainStep = if (frameCount > 0) (localTargetGain - localCurrentGain) / frameCount else 0f
                        var effectiveGain = localCurrentGain
                        val channels = inputAudioFormat.channelCount
                        for (f in 0 until frameCount) {
                            effectiveGain += gainStep
                            for (c in 0 until channels) {
                                when (inputAudioFormat.encoding) {
                                    C.ENCODING_PCM_8BIT -> outputBuffer.put(
                                        scaleByte(inputBuffer.get(), effectiveGain)
                                    )

                                    C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN ->
                                        outputBuffer.putShort(
                                            scaleShort(inputBuffer.getShort(), effectiveGain)
                                        )

                                    C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                                        Util.putInt24(
                                            outputBuffer, scaleInt24(Util.getInt24(
                                                inputBuffer,
                                                inputBuffer.position()
                                            ), effectiveGain)
                                        )
                                        inputBuffer.position(inputBuffer.position() + 3)
                                    }

                                    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN ->
                                        outputBuffer.putInt(scaleInt32(inputBuffer.getInt(), effectiveGain))

                                    C.ENCODING_PCM_FLOAT -> outputBuffer.putFloat(
                                        (inputBuffer.getFloat() * effectiveGain).coerceIn(-1f, 1f)
                                    )

                                    C.ENCODING_PCM_DOUBLE -> outputBuffer.putDouble(
                                        (inputBuffer.getDouble() * effectiveGain).coerceIn(-1.0, 1.0)
                                    )

                                    else -> throw IllegalStateException("unreachable, bad encoding")
                                }
                            }
                        }
                        currentGain = localTargetGain
                    }
                }
            }
        }
        outputBuffer.flip()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        val isSupportedPcm = encoding == C.ENCODING_PCM_8BIT ||
                encoding == C.ENCODING_PCM_16BIT ||
                encoding == C.ENCODING_PCM_24BIT ||
                encoding == C.ENCODING_PCM_32BIT ||
                encoding == C.ENCODING_PCM_FLOAT ||
                encoding == C.ENCODING_PCM_16BIT_BIG_ENDIAN ||
                encoding == C.ENCODING_PCM_24BIT_BIG_ENDIAN ||
                encoding == C.ENCODING_PCM_32BIT_BIG_ENDIAN
        if (!isSupportedPcm || inputAudioFormat.bytesPerFrame <= 0) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }

        synchronized(dspLock) {
            pendingOutputFloat = false
            compressorNeedsInit = kneeThresholdDb != null
        }
        return inputAudioFormat
    }

    fun setMode(mode: ReplayGainUtil.Mode, doNotNotifyListener: Boolean = false): Boolean {
        val listener: (() -> Unit)?
        synchronized(this) {
            if (this.mode == mode) {
                return true
            }
            listener = settingsChangedListener
            this.mode = mode
        }
        if (!doNotNotifyListener) {
            listener?.invoke()
            return applyGain()
        } else return true
    }

    fun setRgGain(rgGain: Int): Boolean {
        val listener: (() -> Unit)?
        synchronized(this) {
            if (this.rgGain == rgGain) {
                return true
            }
            listener = settingsChangedListener
            this.rgGain = rgGain
        }
        listener?.invoke()
        return applyGain()
    }

    fun setNonRgGain(nonRgGain: Int): Boolean {
        val listener: (() -> Unit)?
        synchronized(this) {
            if (this.nonRgGain == nonRgGain) {
                return true
            }
            listener = settingsChangedListener
            this.nonRgGain = nonRgGain
        }
        listener?.invoke()
        return applyGain()
    }

    fun setBoostGain(boostGain: Int): Boolean {
        val listener: (() -> Unit)?
        synchronized(this) {
            if (this.boostGain == boostGain) {
                return true
            }
            listener = boostGainChangedListener
            this.boostGain = boostGain
        }
        listener?.invoke()
        return applyGain()
    }

    fun setReduceGain(reduceGain: Boolean): Boolean {
        val listener: (() -> Unit)?
        synchronized(this) {
            if (this.reduceGain == reduceGain) {
                return true
            }
            listener = settingsChangedListener
            this.reduceGain = reduceGain
        }
        listener?.invoke()
        return applyGain()
    }

    fun setOffloadEnabled(offloadEnabled: Boolean): Boolean {
        val listener: (() -> Unit)?
        synchronized(this) {
            if (this.offloadEnabled == offloadEnabled) {
                return true
            }
            listener = offloadEnabledChangedListener
            this.offloadEnabled = offloadEnabled
        }
        listener?.invoke()
        return applyGain()
    }

    fun setRootFormat(inputFormat: Format) {
        val parsedTags = ReplayGainUtil.parse(inputFormat)
        synchronized(this) {
            tags = parsedTags
        }
        applyGain()
    }

    fun setTags(newTags: ReplayGainUtil.ReplayGainInfo?) {
        synchronized(this) {
            tags = newTags
        }
        applyGain()
    }

    fun getTags(): ReplayGainUtil.ReplayGainInfo? = synchronized(this) { tags }

    private fun computeGain(): Pair<Float, Float?>? {
        val mode: ReplayGainUtil.Mode
        val rgGain: Int
        val reduceGain: Boolean
        synchronized(this) {
            mode = this.mode
            rgGain = this.rgGain
            reduceGain = this.reduceGain
        }
        return ReplayGainUtil.calculateGain(
            tags, mode, rgGain,
            reduceGain, ReplayGainUtil.RATIO
        )
    }

    private fun applyGain(): Boolean {
        val nonRgGain: Int
        val reduceGain: Boolean
        synchronized(this) {
            nonRgGain = this.nonRgGain
            reduceGain = this.reduceGain
        }
        val gainPair = computeGain()

        // Always update targetGain so gain attenuation is never blocked even if float configuration is pending
        val newTargetGain = gainPair?.first ?: ReplayGainUtil.dbToAmpl(nonRgGain.toFloat())
        this.targetGain = newTargetGain

        // If currentGain was at default full volume (1f) and we now have an attenuation target,
        // snap currentGain directly to newTargetGain so audio starts immediately at normalized level
        if (currentGain == 1f && newTargetGain != 1f && mode != ReplayGainUtil.Mode.None) {
            currentGain = newTargetGain
        }

        val computedThreshold: Float? = if (gainPair != null) {
            gainPair.second
        } else if (reduceGain && nonRgGain > 0) {
            val postGainPeakDb = nonRgGain.toFloat()
            postGainPeakDb - postGainPeakDb * ReplayGainUtil.RATIO / (ReplayGainUtil.RATIO - 1f)
        } else {
            null
        }

        synchronized(dspLock) {
            this.kneeThresholdDb = computedThreshold
            if (computedThreshold != null) {
                compressorNeedsInit = true
            } else {
                compressorNeedsInit = false
            }
        }
        return true
    }

    override fun isActive(): Boolean {
        synchronized(this) {
            return super.isActive() && mode != ReplayGainUtil.Mode.None
        }
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        synchronized(dspLock) {
            outputFloat = pendingOutputFloat
            toFloatPcmAudioProcessor.flush(streamMetadata)
            resolveTagsFromStreamMetadata(streamMetadata)
            applyGain()
            if (kneeThresholdDb != null && inputAudioFormat.sampleRate > 0) {
                val instance = compressor ?: AdaptiveDynamicRangeCompression().also { compressor = it }
                instance.init(
                    inputAudioFormat.sampleRate,
                    ReplayGainUtil.TAU_ATTACK,
                    ReplayGainUtil.TAU_RELEASE,
                    ReplayGainUtil.RATIO
                )
                compressorNeedsInit = false
            } else {
                compressor?.release()
                compressor = null
                compressorNeedsInit = false
            }
            if (mode != ReplayGainUtil.Mode.None) {
                currentGain = targetGain
            }
        }
    }

    private fun resolveTagsFromStreamMetadata(streamMetadata: AudioProcessor.StreamMetadata) {
        try {
            val timeline = streamMetadata.timeline
            val periodUid = streamMetadata.periodUid
            if (!timeline.isEmpty && periodUid != null) {
                val period = Timeline.Period()
                val periodIndex = timeline.getIndexOfPeriod(periodUid)
                if (periodIndex != C.INDEX_UNSET) {
                    timeline.getPeriod(periodIndex, period)
                    val window = Timeline.Window()
                    timeline.getWindow(period.windowIndex, window)
                    val mediaId = window.mediaItem.mediaId
                    val cachedTags = ReplayGainCache.get(mediaId)
                    if (cachedTags != null) {
                        synchronized(this) {
                            tags = cachedTags
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not resolve ReplayGain tags from streamMetadata", e)
        }
    }

    override fun onReset() {
        synchronized(dspLock) {
            toFloatPcmAudioProcessor.reset()
            compressor?.release()
            compressor = null
            compressorNeedsInit = false
        }
    }
}
