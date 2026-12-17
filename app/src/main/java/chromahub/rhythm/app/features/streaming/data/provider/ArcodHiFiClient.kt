/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.data.provider

import android.util.Log
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Zero-credential lossless FLAC client backed by Arcod's public Qobuz-catalog resolver.
 *
 * Every resolved URL is probed for genuine FLAC `STREAMINFO` bytes before returning to ExoPlayer,
 * and transient server or rate-limit failures open a temporary circuit breaker so playback falls
 * back without stalling.
 */
class ArcodHiFiClient(
    private val apiBaseUrl: String = DEFAULT_BASE_URL,
    private val enforceStreamHost: Boolean = true,
    private val clock: () -> Long = System::currentTimeMillis,
    private val circuitBreaker: ProviderCircuitBreaker = ProviderCircuitBreaker(clock),
    private val client: OkHttpClient = defaultHttpClient()
) {
    data class VerifiedStream(
        val url: String,
        val codec: String,
        val bitrate: Int,
        val sampleRate: Int,
        val bitDepth: Int,
        val expiresAtMs: Long,
        val isLossless: Boolean
    )

    internal data class SearchTrack(
        val id: String,
        val title: String,
        val artist: String,
        val durationSeconds: Long?
    )

    fun isCoolingDown(): Boolean = circuitBreaker.isOpen(CIRCUIT_KEY)

    fun resetHealth() = circuitBreaker.reset(CIRCUIT_KEY)

    suspend fun resolve(
        song: StreamingSong,
        preferHiRes: Boolean = true
    ): VerifiedStream? = withContext(Dispatchers.IO) {
        if (circuitBreaker.isOpen(CIRCUIT_KEY)) return@withContext null
        val baseUrl = apiBaseUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: return@withContext null

        val query = LosslessTrackMatcher.buildQuery(song.title, song.artist)
        if (query.isBlank()) return@withContext null

        val searchUrl = baseUrl.newBuilder()
            .addPathSegments("api/get-music")
            .addQueryParameter("q", query)
            .addQueryParameter("offset", "0")
            .addQueryParameter("source", "qobuz")
            .build()

        val searchBody = executeGetJson(searchUrl.toString()) ?: return@withContext null
        val candidates = parseSearchTracks(searchBody)
        if (candidates.isEmpty()) return@withContext null

        val ranked = candidates
            .asSequence()
            .map { cand ->
                cand to LosslessTrackMatcher.score(
                    candidate = LosslessTrackMatcher.Candidate(cand.title, cand.artist, cand.durationSeconds),
                    wantedTitleRaw = song.title,
                    wantedArtistRaw = song.artist,
                    wantedDurationMs = song.duration
                )
            }
            .filter { (_, score) -> score >= LosslessTrackMatcher.MIN_ACCEPT_SCORE }
            .sortedByDescending { (_, score) -> score }
            .take(MAX_CANDIDATES_TO_TRY)
            .map { (cand, _) -> cand }
            .toList()

        if (ranked.isEmpty()) return@withContext null

        val qualityChain = if (preferHiRes) {
            listOf(FORMAT_HI_RES_FLAC, FORMAT_CD_FLAC)
        } else {
            listOf(FORMAT_CD_FLAC)
        }

        for (candidate in ranked) {
            for (formatId in qualityChain) {
                val resolved = resolveTrackFormat(baseUrl, candidate, formatId, song.duration)
                if (resolved != null) {
                    circuitBreaker.recordSuccess(CIRCUIT_KEY)
                    return@withContext resolved
                }
                if (circuitBreaker.isOpen(CIRCUIT_KEY)) return@withContext null
            }
        }
        null
    }

    private fun resolveTrackFormat(
        baseUrl: okhttp3.HttpUrl,
        candidate: SearchTrack,
        formatId: Int,
        expectedDurationMs: Long
    ): VerifiedStream? {
        val streamEndpoint = baseUrl.newBuilder()
            .addPathSegments("api/player/stream")
            .addPathSegment(candidate.id)
            .addQueryParameter("quality", formatId.toString())
            .build()

        val body = executeGetJson(streamEndpoint.toString()) ?: return null
        val json = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return null
        val rawStreamUrl = json.stringOrEmpty("url")
        val mediaUrl = rawStreamUrl.toHttpUrlOrNull() ?: return null
        if (enforceStreamHost) {
            val host = mediaUrl.host.lowercase()
            val validHost = host == "api.arcod.xyz" &&
                mediaUrl.isHttps &&
                mediaUrl.encodedPath == "/v2/stream/play"
            if (!validHost) return null
        }

        val probe = runCatching {
            LosslessMediaProbe.probe(
                client = client,
                url = mediaUrl.toString(),
                expectedDurationMs = expectedDurationMs,
                requireLossless = true
            )
        }.onFailure { err ->
            if (err is IOException) circuitBreaker.recordFailure(CIRCUIT_KEY)
        }.getOrNull() ?: return null

        if (!probe.isLossless) return null

        val sampleRate = probe.sampleRateHz ?: DEFAULT_SAMPLE_RATE_HZ
        val bitDepth = probe.bitDepth ?: if (formatId == FORMAT_HI_RES_FLAC) 24 else 16
        val bitrate = probe.estimatedBitrateBps
            ?: (sampleRate.toLong() * bitDepth * 2L * 65L / 100L).toInt().coerceAtLeast(700_000)

        return VerifiedStream(
            url = mediaUrl.toString(),
            codec = probe.codec,
            bitrate = bitrate,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            expiresAtMs = clock() + STREAM_URL_TTL_MS,
            isLossless = true
        )
    }

    private fun executeGetJson(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", LosslessMediaProbe.DEFAULT_USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 429 || response.code >= 500 -> {
                        circuitBreaker.recordFailure(CIRCUIT_KEY, response.header("Retry-After"))
                        null
                    }
                    !response.isSuccessful -> null
                    else -> response.body.string().takeIf { it.isNotBlank() }
                }
            }
        } catch (e: IOException) {
            circuitBreaker.recordFailure(CIRCUIT_KEY)
            Log.w(TAG, "Arcod request failed: ${e.message}")
            null
        } catch (e: Exception) {
            Log.w(TAG, "Arcod unexpected error: ${e.message}")
            null
        }
    }

    internal fun parseSearchTracks(body: String): List<SearchTrack> {
        val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return emptyList()
        if (root.has("success") && !root.get("success").asBoolean) return emptyList()
        val items = root.objectOrNull("data")
            ?.objectOrNull("tracks")
            ?.getAsJsonArray("items")
            ?: return emptyList()

        return items.mapNotNull { element ->
            val row = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val track = row.objectOrNull("item") ?: row
            if (track.has("streamable") && !track.get("streamable").asBoolean) return@mapNotNull null
            val id = track.idOrEmpty("id").takeIf { TRACK_ID_REGEX.matches(it) } ?: return@mapNotNull null
            val baseTitle = track.stringOrEmpty("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val version = track.stringOrEmpty("version")
            val fullTitle = if (version.isNotBlank() && !baseTitle.contains(version, ignoreCase = true)) {
                "$baseTitle ($version)"
            } else {
                baseTitle
            }
            val artist = track.objectOrNull("performer")?.stringOrEmpty("name")
                ?.takeIf { it.isNotBlank() }
                ?: track.objectOrNull("album")?.objectOrNull("artist")?.stringOrEmpty("name")
                    ?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val duration = track.longOrNull("duration")?.takeIf { it in 1L..86_400L }
            SearchTrack(id = id, title = fullTitle, artist = artist, durationSeconds = duration)
        }
    }

    private fun JsonObject.objectOrNull(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.stringOrEmpty(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()

    private fun JsonObject.idOrEmpty(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()

    private fun JsonObject.longOrNull(key: String): Long? =
        runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asLong }.getOrNull()

    companion object {
        private const val TAG = "ArcodHiFiClient"
        const val DEFAULT_BASE_URL = "https://arcod.xyz"
        const val FORMAT_CD_FLAC = 6
        const val FORMAT_HI_RES_FLAC = 27
        private const val CIRCUIT_KEY = "arcod-qobuz"
        private const val MAX_CANDIDATES_TO_TRY = 2
        private const val DEFAULT_SAMPLE_RATE_HZ = 44_100
        private const val STREAM_URL_TTL_MS = 4 * 60_000L
        private val TRACK_ID_REGEX = Regex("^\\d{1,24}$")

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(4_500, TimeUnit.MILLISECONDS)
            .readTimeout(6_000, TimeUnit.MILLISECONDS)
            .callTimeout(10_000, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
