/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.domain.recognition

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.util.Log
import chromahub.rhythm.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * Metadata for a track recognized from surrounding audio.
 */
data class RecognizedSong(
    val title: String,
    val artist: String,
    val album: String = "",
    val releaseDate: String = "",
    val timecode: String = "", // e.g. "01:23"
    val timecodeMs: Long = 0L,
    val songLink: String = "",
    val artworkUrl: String = ""
)

/**
 * Audio recorder and AudD client for identifying music playing nearby or inside foreground apps.
 */
object SongRecognizer {
    private const val TAG = "SongRecognizer"
    private const val SAMPLE_RATE = 44100
    private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
    private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    private const val PROGRESS_EMIT_INTERVAL_MS = 40L

    private const val DEFAULT_RECOGNITION_ENDPOINT = "https://api.audd.io/"

    private class NoMatchException(message: String) : Exception(message)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    /**
     * A release must use either VYBE's managed recognition proxy or a production AudD token.
     * The public AudD test token is intentionally not treated as production configuration: it
     * is rate-limited and would make Find Song appear to work only intermittently.
     */
    fun configurationIssue(apiToken: String? = null): String? {
        val endpoint = BuildConfig.VYBE_RECOGNITION_API_URL.trim()
            .ifBlank { DEFAULT_RECOGNITION_ENDPOINT }
        val token = apiToken?.takeIf { it.isNotBlank() }
            ?: BuildConfig.AUDD_API_TOKEN.takeIf { it.isNotBlank() }
        return if (endpoint.contains("api.audd.io", ignoreCase = true) && token.isNullOrBlank()) {
            "Song recognition service is not configured in this build. Add the VYBE managed recognition endpoint or production provider key."
        } else {
            null
        }
    }

    /**
     * Records audio from the device microphone for [durationMs] milliseconds,
     * packages it into a valid 16-bit PCM WAV byte array, and returns it.
     */
    @SuppressLint("MissingPermission")
    suspend fun recordAudioSnippet(
        context: Context? = null,
        durationMs: Long = 8500L,
        onProgress: ((Float) -> Unit)? = null
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val bufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
            .coerceAtLeast(4096)

        var audioRecord: AudioRecord? = null
        try {
            // Strictly use built-in microphone sources (MIC / CAMCORDER / UNPROCESSED).
            // NEVER use VOICE_RECOGNITION because it triggers Bluetooth SCO/HFP telephony profile,
            // suspends Bluetooth A2DP music output, and steals AudioFocus causing Instagram/YouTube reels to pause.
            val sources = intArrayOf(
                MediaRecorder.AudioSource.UNPROCESSED,
                MediaRecorder.AudioSource.CAMCORDER,
                MediaRecorder.AudioSource.MIC
            )
            for (src in sources) {
                try {
                    val candidate = AudioRecord(
                        src,
                        SAMPLE_RATE,
                        CHANNEL_CONFIG,
                        AUDIO_FORMAT,
                        bufferSize
                    )
                    if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                        audioRecord = candidate
                        Log.d(TAG, "AudioRecord initialized with source $src")
                        break
                    } else {
                        candidate.release()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed initializing source $src: ${e.message}")
                }
            }

            if (audioRecord == null || audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                return@withContext Result.failure(IllegalStateException("AudioRecord initialization failed on all sources"))
            }

            // Bind explicitly to phone physical built-in mic so Bluetooth headsets stay in A2DP music mode and active media keeps playing
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val ctx = context ?: try { chromahub.rhythm.app.RhythmApplication.instance } catch (_: Exception) { null }
                val audioManager = ctx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val builtInMic = audioManager?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
                }
                if (builtInMic != null) {
                    try {
                        audioRecord.setPreferredDevice(builtInMic)
                        Log.d(TAG, "Bound AudioRecord to phone built-in microphone to protect Bluetooth A2DP and media playback")
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not set preferred mic device", e)
                    }
                }
            }

            audioRecord.startRecording()
            val outputStream = ByteArrayOutputStream()
            val buffer = ByteArray(bufferSize)
            val startTime = System.currentTimeMillis()
            var lastProgressEmit = 0L

            while (System.currentTimeMillis() - startTime < durationMs) {
                val readBytes = audioRecord.read(buffer, 0, buffer.size)
                if (readBytes > 0) {
                    outputStream.write(buffer, 0, readBytes)
                }
                val now = System.currentTimeMillis()
                if (now - lastProgressEmit >= PROGRESS_EMIT_INTERVAL_MS) {
                    lastProgressEmit = now
                    val elapsed = (now - startTime).toFloat()
                    onProgress?.invoke((elapsed / durationMs).coerceIn(0f, 0.99f))
                }
            }
            onProgress?.invoke(1f)

            val pcmBytes = outputStream.toByteArray()
            if (pcmBytes.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No audio data recorded"))
            }

            val wavBytes = encodeWav(pcmBytes, SAMPLE_RATE, 1, 16)
            Result.success(wavBytes)
        } catch (e: Exception) {
            Log.e(TAG, "Audio recording failed", e)
            Result.failure(e)
        } finally {
            try {
                audioRecord?.stop()
                audioRecord?.release()
            } catch (_: Exception) {}
        }
    }

    /**
     * Records capturable media playback from another app. Android requires a one-time
     * MediaProjection consent result for every recognition session; protected players may still
     * return silence, in which case the caller must fall back to [recordAudioSnippet].
     */
    @SuppressLint("MissingPermission")
    suspend fun recordPlaybackSnippet(
        context: Context,
        projectionResultCode: Int,
        projectionData: Intent,
        durationMs: Long = 10000L,
        audioStartTimeoutMs: Long = 5000L,
        onProgress: ((Float) -> Unit)? = null
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext Result.failure(UnsupportedOperationException("Playback capture requires Android 10 or newer"))
        }

        var audioRecord: AudioRecord? = null
        var projection: android.media.projection.MediaProjection? = null
        try {
            val projectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = projectionManager.getMediaProjection(projectionResultCode, projectionData)
                ?: return@withContext Result.failure(IllegalStateException("Playback capture permission was not granted"))

            val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val channelMask = AudioFormat.CHANNEL_IN_STEREO
            val format = AudioFormat.Builder()
                .setEncoding(AUDIO_FORMAT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(channelMask)
                .build()
            val bufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, channelMask, AUDIO_FORMAT)
                .coerceAtLeast(8192)
            audioRecord = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferSize * 2)
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()
            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                return@withContext Result.failure(IllegalStateException("Internal audio capture could not be initialized"))
            }

            audioRecord.startRecording()
            val pcm = ByteArrayOutputStream()
            val buffer = ByteArray(bufferSize)
            val waitingStartedAt = System.currentTimeMillis()
            var captureStartedAt = 0L
            var audibleAudioStarted = false
            var lastProgressEmit = 0L

            // MediaProjection consent temporarily covers/pauses some video apps. Do not spend
            // the recognition window recording that transition. Wait until the Reel/Short has
            // actually resumed and only then collect the full fingerprint sample.
            while (true) {
                val count = audioRecord.read(buffer, 0, buffer.size)
                val now = System.currentTimeMillis()
                if (count > 0 && !audibleAudioStarted && hasAudibleChunk(buffer, count)) {
                    audibleAudioStarted = true
                    captureStartedAt = now
                    Log.d(TAG, "Foreground playback resumed; collecting recognition sample")
                }

                if (audibleAudioStarted && count > 0) {
                    pcm.write(buffer, 0, count)
                    val capturedMs = now - captureStartedAt
                    if (now - lastProgressEmit >= PROGRESS_EMIT_INTERVAL_MS || capturedMs >= durationMs) {
                        lastProgressEmit = now
                        onProgress?.invoke((capturedMs.toFloat() / durationMs).coerceIn(0f, 1f))
                    }
                    if (capturedMs >= durationMs) break
                } else {
                    val waitedMs = now - waitingStartedAt
                    if (now - lastProgressEmit >= PROGRESS_EMIT_INTERVAL_MS) {
                        lastProgressEmit = now
                        onProgress?.invoke((waitedMs.toFloat() / audioStartTimeoutMs * 0.08f).coerceIn(0f, 0.08f))
                    }
                    if (waitedMs >= audioStartTimeoutMs) {
                        return@withContext Result.failure(
                            IllegalStateException(
                                "No capturable audio was received. The playing app may allow system-only capture; keep its sound audible for microphone fallback."
                            )
                        )
                    }
                }
            }
            onProgress?.invoke(1f)

            val pcmBytes = pcm.toByteArray()
            if (!hasAudiblePcm(pcmBytes)) {
                return@withContext Result.failure(IllegalStateException("The foreground app blocked playback capture or returned silence"))
            }
            Result.success(encodeWav(pcmBytes, SAMPLE_RATE, 2, 16))
        } catch (e: Exception) {
            Log.w(TAG, "Playback capture failed", e)
            Result.failure(e)
        } finally {
            runCatching { audioRecord?.stop() }
            runCatching { audioRecord?.release() }
            runCatching { projection?.stop() }
        }
    }

    /**
     * Identifies a captured WAV snippet, automatically falling back through DSP speech-suppression
     * and groove-isolation passes if foreground speech (e.g. an Instagram Reel voiceover) masks
     * the underlying music on the first pass.
     */
    suspend fun recognizeAudioWithEnhancement(
        wavBytes: ByteArray,
        apiToken: String? = null,
        onStageChanged: ((attempt: Int, total: Int, stageLabel: String) -> Unit)? = null
    ): Result<RecognizedSong> = withContext(Dispatchers.IO) {
        configurationIssue(apiToken)?.let { issue ->
            return@withContext Result.failure(IllegalStateException(issue))
        }
        val candidates = SongRecognitionDsp.buildRecognitionCandidates(wavBytes)
        var lastError: Throwable? = null
        val total = candidates.size.coerceAtLeast(1)
        for ((index, candidate) in candidates.withIndex()) {
            onStageChanged?.invoke(index + 1, total, candidate.stageLabel)
            val result = recognizeAudio(candidate.wavBytes, apiToken)
            if (result.isSuccess) {
                if (index > 0) {
                    Log.d(TAG, "Song matched on DSP fallback pass '${candidate.stageId}' (${index + 1}/$total)")
                }
                return@withContext result
            }
            val err = result.exceptionOrNull()
            lastError = err
            if (err != null && err !is NoMatchException) {
                return@withContext result
            }
        }
        Result.failure(
            lastError ?: NoMatchException("No matching track found")
        )
    }

    /**
     * Submits recorded WAV audio bytes to the AudD music recognition engine.
     */
    suspend fun recognizeAudio(
        wavBytes: ByteArray,
        apiToken: String? = null
    ): Result<RecognizedSong> = withContext(Dispatchers.IO) {
        try {
            val endpoint = BuildConfig.VYBE_RECOGNITION_API_URL.trim()
                .ifBlank { DEFAULT_RECOGNITION_ENDPOINT }
            val token = apiToken?.takeIf { it.isNotBlank() }
                ?: BuildConfig.AUDD_API_TOKEN.takeIf { it.isNotBlank() }
            configurationIssue(apiToken)?.let { issue ->
                return@withContext Result.failure(IllegalStateException(issue))
            }
            val requestBodyBuilder = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("return", "timecode,apple_music,spotify")
                .addFormDataPart(
                    "file",
                    "sample.wav",
                    wavBytes.toRequestBody("audio/wav".toMediaTypeOrNull())
                )
            if (!token.isNullOrBlank()) requestBodyBuilder.addFormDataPart("api_token", token)
            val requestBody = requestBodyBuilder.build()

            val request = Request.Builder()
                .url(endpoint)
                .post(requestBody)
                .header("User-Agent", "VYBE-Music/1.0 (Android)")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Recognition server error: ${response.code}"))
                }

                val bodyStr = response.body?.string() ?: ""
                Log.d(TAG, "AudD response: $bodyStr")

                val json = JSONObject(bodyStr)
                val status = json.optString("status")
                if (status != "success") {
                    val errObj = json.optJSONObject("error")
                    val err = errObj?.optString("error_message")?.takeIf { it.isNotBlank() }
                    val errorCode = errObj?.optInt("error_code", 0) ?: 0
                    val exception = if (err == null || errorCode == 300 || err.contains("not recognized", ignoreCase = true)) {
                        NoMatchException(err ?: "Audio not recognized")
                    } else {
                        Exception(err)
                    }
                    return@withContext Result.failure(exception)
                }

                val resultObj = json.optJSONObject("result")
                    ?: return@withContext Result.failure(NoMatchException("No matching track found"))

                val title = resultObj.optString("title", "").trim()
                val artist = resultObj.optString("artist", "").trim()
                val album = resultObj.optString("album", "").trim()
                val releaseDate = resultObj.optString("release_date", "").trim()
                val timecode = resultObj.optString("timecode", "").trim()
                val songLink = resultObj.optString("song_link", "").trim()

                // Try to extract artwork from apple_music or spotify payload if present
                var artworkUrl = ""
                val appleMusic = resultObj.optJSONObject("apple_music")
                if (appleMusic != null) {
                    val artworkObj = appleMusic.optJSONObject("artwork")
                    val rawUrl = artworkObj?.optString("url") ?: ""
                    if (rawUrl.isNotBlank()) {
                        artworkUrl = rawUrl.replace("{w}", "600").replace("{h}", "600")
                    }
                }
                if (artworkUrl.isBlank()) {
                    val spotify = resultObj.optJSONObject("spotify")
                    val spotifyAlbum = spotify?.optJSONObject("album")
                    val images = spotifyAlbum?.optJSONArray("images")
                    if (images != null && images.length() > 0) {
                        artworkUrl = images.optJSONObject(0)?.optString("url") ?: ""
                    }
                }

                if (title.isBlank()) {
                    return@withContext Result.failure(NoMatchException("Unrecognized track"))
                }

                val timecodeMs = parseTimecode(timecode)

                Result.success(
                    RecognizedSong(
                        title = title,
                        artist = artist,
                        album = album,
                        releaseDate = releaseDate,
                        timecode = timecode,
                        timecodeMs = timecodeMs,
                        songLink = songLink,
                        artworkUrl = artworkUrl
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Recognition failed", e)
            Result.failure(e)
        }
    }

    private fun parseTimecode(timecode: String): Long {
        if (timecode.isBlank()) return 0L
        return try {
            val parts = timecode.split(":").map { it.trim().toLong() }
            when (parts.size) {
                2 -> (parts[0] * 60 + parts[1]) * 1000L
                3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
                else -> 0L
            }
        } catch (_: Exception) {
            0L
        }
    }

    private fun hasAudiblePcm(pcm: ByteArray): Boolean {
        if (pcm.size < SAMPLE_RATE) return false
        var peak = 0
        var activeSamples = 0
        var index = 0
        while (index + 1 < pcm.size) {
            val sample = ((pcm[index + 1].toInt() shl 8) or (pcm[index].toInt() and 0xff)).toShort().toInt()
            val amplitude = kotlin.math.abs(sample)
            if (amplitude > peak) peak = amplitude
            if (amplitude >= 96) activeSamples++
            index += 2
        }
        val sampleCount = pcm.size / 2
        return peak >= 256 && activeSamples >= sampleCount / 200
    }

    private fun hasAudibleChunk(pcm: ByteArray, length: Int): Boolean {
        if (length < 256) return false
        var peak = 0
        var activeSamples = 0
        var index = 0
        val safeLength = length.coerceAtMost(pcm.size)
        while (index + 1 < safeLength) {
            val sample = ((pcm[index + 1].toInt() shl 8) or (pcm[index].toInt() and 0xff)).toShort().toInt()
            val amplitude = kotlin.math.abs(sample)
            if (amplitude > peak) peak = amplitude
            if (amplitude >= 96) activeSamples++
            index += 2
        }
        val sampleCount = safeLength / 2
        return peak >= 256 && activeSamples >= (sampleCount / 200).coerceAtLeast(1)
    }

    private fun encodeWav(
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Short,
        bitsPerSample: Short
    ): ByteArray {
        val totalAudioLen = pcmData.size.toLong()
        val totalDataLen = totalAudioLen + 36
        val byteRate = (sampleRate * channels * bitsPerSample / 8).toLong()
        val header = ByteArray(44)

        // RIFF header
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

        // fmt chunk
        header[12] = 'f'.code.toByte()
        header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte()
        header[15] = ' '.code.toByte()
        header[16] = 16
        header[17] = 0
        header[18] = 0
        header[19] = 0
        header[20] = 1 // PCM
        header[21] = 0
        header[22] = channels.toByte()
        header[23] = 0
        header[24] = (sampleRate and 0xff).toByte()
        header[25] = ((sampleRate shr 8) and 0xff).toByte()
        header[26] = ((sampleRate shr 16) and 0xff).toByte()
        header[27] = ((sampleRate shr 24) and 0xff).toByte()
        header[28] = (byteRate and 0xff).toByte()
        header[29] = ((byteRate shr 8) and 0xff).toByte()
        header[30] = ((byteRate shr 16) and 0xff).toByte()
        header[31] = ((byteRate shr 24) and 0xff).toByte()
        header[32] = (channels * bitsPerSample / 8).toByte()
        header[33] = 0
        header[34] = bitsPerSample.toByte()
        header[35] = 0

        // data chunk
        header[36] = 'd'.code.toByte()
        header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte()
        header[39] = 'a'.code.toByte()
        header[40] = (totalAudioLen and 0xff).toByte()
        header[41] = ((totalAudioLen shr 8) and 0xff).toByte()
        header[42] = ((totalAudioLen shr 16) and 0xff).toByte()
        header[43] = ((totalAudioLen shr 24) and 0xff).toByte()

        val wav = ByteArray(44 + pcmData.size)
        System.arraycopy(header, 0, wav, 0, 44)
        System.arraycopy(pcmData, 0, wav, 44, pcmData.size)
        return wav
    }
}
