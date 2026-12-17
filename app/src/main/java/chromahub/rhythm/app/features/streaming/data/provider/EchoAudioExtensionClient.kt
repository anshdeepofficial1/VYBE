/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.data.provider

import android.util.Log
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Resolves audio using the open Echo addon HTTP contract.
 *
 * The addon response is treated only as a candidate. The resolved media URL is probed before it
 * is returned, and lossless is accepted only when the container bytes identify FLAC, WAV or ALAC.
 */
class EchoAudioExtensionClient(
    private val clock: () -> Long = System::currentTimeMillis,
    private val circuitBreaker: ProviderCircuitBreaker = ProviderCircuitBreaker(clock),
    private val client: OkHttpClient = defaultHttpClient(),
    private val requireHttps: Boolean = true
) {
    data class VerifiedStream(
        val url: String,
        val codec: String,
        val bitrate: Int?,
        val sampleRate: Int?,
        val bitDepth: Int?
    )

    private data class SearchResponse(val tracks: List<ExtensionTrack> = emptyList())

    private data class ExtensionTrack(
        val id: String = "",
        val title: String = "",
        val artist: String? = null,
        val duration: Long? = null
    )

    private data class StreamResponse(
        val url: String = "",
        val format: String? = null,
        val quality: String? = null,
        val streamQuality: String? = null,
        val codec: String? = null,
        val container: String? = null,
        val manifest: String? = null,
        val encrypted: Boolean? = null,
        val sampleRate: Int? = null,
        val bitDepth: Int? = null,
        val bitrate: Int? = null
    )

    private val gson = Gson()

    suspend fun resolve(
        serverUrl: String,
        song: StreamingSong,
        requestedQuality: String
    ): VerifiedStream? = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = serverUrl.trim().trimEnd('/').toHttpUrlOrNull()
                ?.takeIf { !requireHttps || it.isHttps }
                ?: return@runCatching null
            val hostKey = "echo:${baseUrl.host.lowercase(Locale.ROOT)}"
            if (circuitBreaker.isOpen(hostKey)) return@runCatching null

            val quality = requestedQuality.uppercase(Locale.ROOT)
            val query = LosslessTrackMatcher.buildQuery(song.title, song.artist)
            if (query.isBlank()) return@runCatching null

            val searchUrl = baseUrl.newBuilder()
                .addPathSegment("search")
                .addQueryParameter("q", query)
                .addQueryParameter("quality", quality)
                .build()
            val search = executeJson(searchUrl.toString(), hostKey, SearchResponse::class.java)
                ?: return@runCatching null
            val track = selectTrack(search.tracks, song) ?: return@runCatching null

            val streamUrl = baseUrl.newBuilder()
                .addPathSegment("stream")
                .addPathSegment(track.id)
                .addQueryParameter("quality", quality)
                .build()
            val stream = executeJson(streamUrl.toString(), hostKey, StreamResponse::class.java)
                ?: return@runCatching null
            if (stream.encrypted == true || stream.manifest?.lowercase(Locale.ROOT) !in setOf(null, "", "none")) {
                return@runCatching null
            }
            val mediaUrl = stream.url.toHttpUrlOrNull()
                ?.takeIf { !requireHttps || it.isHttps }
                ?: return@runCatching null

            val probe = LosslessMediaProbe.probe(
                client = client,
                url = mediaUrl.toString(),
                expectedDurationMs = song.duration,
                requireLossless = quality == "LOSSLESS",
                userAgent = ECHO_USER_AGENT
            ) ?: return@runCatching null
            if (quality == "LOSSLESS" && !probe.isLossless) return@runCatching null

            val declaredBitrate = stream.bitrate?.let { if (it in 1..9999) it * 1000 else it }
                ?: parseBitrate(stream.quality ?: stream.streamQuality)
                ?: probe.estimatedBitrateBps
            if (quality == "HIGH" && (declaredBitrate == null || declaredBitrate < 256_000)) {
                return@runCatching null
            }

            circuitBreaker.recordSuccess(hostKey)
            VerifiedStream(
                url = mediaUrl.toString(),
                codec = probe.codec,
                bitrate = declaredBitrate,
                sampleRate = stream.sampleRate ?: probe.sampleRateHz,
                bitDepth = stream.bitDepth ?: probe.bitDepth
            )
        }.onFailure { error ->
            Log.w(TAG, "Audio extension resolution failed: ${error.message}")
        }.getOrNull()
    }

    fun resetHealth(serverUrl: String) {
        val baseUrl = serverUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: return
        circuitBreaker.reset("echo:${baseUrl.host.lowercase(Locale.ROOT)}")
    }

    private fun <T> executeJson(url: String, hostKey: String, type: Class<T>): T? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", ECHO_USER_AGENT)
            .get()
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 429 || response.code >= 500 -> {
                        circuitBreaker.recordFailure(hostKey, response.header("Retry-After"))
                        null
                    }
                    !response.isSuccessful -> null
                    else -> response.body.string().takeIf { it.isNotBlank() }?.let { gson.fromJson(it, type) }
                }
            }
        } catch (e: IOException) {
            circuitBreaker.recordFailure(hostKey)
            throw e
        }
    }

    private fun selectTrack(candidates: List<ExtensionTrack>, song: StreamingSong): ExtensionTrack? {
        return candidates
            .asSequence()
            .filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .map { candidate ->
                candidate to LosslessTrackMatcher.score(
                    candidate = LosslessTrackMatcher.Candidate(
                        title = candidate.title,
                        artist = candidate.artist.orEmpty(),
                        durationSeconds = candidate.duration
                    ),
                    wantedTitleRaw = song.title,
                    wantedArtistRaw = song.artist,
                    wantedDurationMs = song.duration
                )
            }
            .filter { (_, score) -> score >= MIN_MATCH_SCORE }
            .maxByOrNull { (_, score) -> score }
            ?.first
    }

    private fun parseBitrate(value: String?): Int? {
        val kbps = Regex("(\\d{2,4})\\s*k?bps", RegexOption.IGNORE_CASE)
            .find(value.orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull()
        return kbps?.times(1000)
    }

    companion object {
        private const val TAG = "EchoAudioExtension"
        const val ECHO_USER_AGENT = "VYBE/1.0 (Echo addon compatible)"
        private const val MIN_MATCH_SCORE = 105

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
