/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.audio

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Rhythm Audio Processor - Base class for real-time audio effects.
 * 
 * Processes audio samples in-place using custom DSP algorithms for zero-latency playback.
 * Part of the Rhythm music player's advanced audio processing pipeline.
 */
@OptIn(UnstableApi::class)
@Suppress("OVERRIDE_DEPRECATION")
abstract class RhythmAudioProcessor : AudioProcessor {
    
    companion object {
        private const val TAG = "RhythmAudioProcessor"
    }
    
    private var inputAudioFormat: AudioProcessor.AudioFormat = AudioProcessor.AudioFormat.NOT_SET
    private var outputAudioFormat: AudioProcessor.AudioFormat = AudioProcessor.AudioFormat.NOT_SET
    private var buffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var sampleBuffer: ShortArray = ShortArray(0)
    private var inputEnded = false

    // Audio format parameters
    protected var sampleRate: Int = 44100
    protected var channelCount: Int = 2
    protected var encoding: Int = C.ENCODING_PCM_16BIT
    
    /**
     * Process audio samples in-place using custom DSP algorithm
     * @param samples Array of audio samples (16-bit PCM)
     * @param sampleCount Number of valid samples in the array
     */
    abstract fun processSamples(samples: ShortArray, sampleCount: Int)
    
    /**
     * Check if the processor is enabled
     */
    abstract fun isEnabled(): Boolean

    /**
     * Check if the processor should bypass processing (default: not enabled)
     */
    open fun isBypassed(): Boolean {
        return !isEnabled()
    }
    
    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        Log.d(TAG, "configure() - sampleRate=${inputAudioFormat.sampleRate}, channels=${inputAudioFormat.channelCount}, encoding=${inputAudioFormat.encoding}")
        
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            this.inputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
            this.outputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        
        this.inputAudioFormat = inputAudioFormat
        this.sampleRate = inputAudioFormat.sampleRate
        this.channelCount = inputAudioFormat.channelCount
        this.encoding = inputAudioFormat.encoding
        this.outputAudioFormat = inputAudioFormat
        
        return outputAudioFormat
    }
    
    override fun isActive(): Boolean {
        return inputAudioFormat != AudioProcessor.AudioFormat.NOT_SET &&
            encoding == C.ENCODING_PCM_16BIT
    }
    
    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) {
            return
        }

        if (isBypassed()) {
            // Media3 requires queueInput to consume the supplied buffer. A slice keeps the
            // readable output range while advancing the caller's buffer to its limit.
            outputBuffer = inputBuffer.slice().order(inputBuffer.order())
            inputBuffer.position(inputBuffer.limit())
            return
        }
        
        val size = inputBuffer.remaining()
        if (buffer.capacity() < size) {
            buffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        }
        buffer.clear()
        buffer.put(inputBuffer)
        buffer.flip()
        
        val sampleCount = size / 2
        if (sampleBuffer.size < sampleCount) {
            sampleBuffer = ShortArray(sampleCount)
        }
        
        buffer.position(0)
        buffer.asShortBuffer().get(sampleBuffer, 0, sampleCount)
        
        processSamples(sampleBuffer, sampleCount)
        
        buffer.position(0)
        buffer.asShortBuffer().put(sampleBuffer, 0, sampleCount)
        
        buffer.position(0)
        buffer.limit(size)
        outputBuffer = buffer
    }
    
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOutput(): ByteBuffer {
        val output = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return output
    }
    
    override fun queueEndOfStream() {
        Log.d(TAG, "queueEndOfStream()")
        inputEnded = true
    }
    
    override fun isEnded(): Boolean {
        return inputEnded && outputBuffer === AudioProcessor.EMPTY_BUFFER
    }
    
    override fun flush() {
        Log.d(TAG, "flush()")
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
    }
    
    override fun reset() {
        Log.d(TAG, "reset() called - preserving audio format configuration")
        flush()
    }
}
