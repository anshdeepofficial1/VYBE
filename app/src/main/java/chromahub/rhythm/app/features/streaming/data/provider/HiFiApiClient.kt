/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.data.provider

import android.util.Log
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Monochrome / `hifi-api` compatible lossless resolver with per-host circuit breaking and fast
 * failover.
 *
 * Accepts custom or community HTTPS `hifi-api` instance URLs (`GET /search/?s=...`,
 * `GET /track/?id=...&quality=...`), decodes unencrypted `application/vnd.tidal.bts` FLAC
 * manifests, skips DASH-only manifests safely when direct `LOSSLESS` URLs are available, and
 * probes the media bytes before handing anything to ExoPlayer.
 */
class HiFiApiClient(
    private val clock: () -> Long = System::currentTimeMillis,
    private val circuitBreaker: ProviderCircuitBreaker = ProviderCircuitBreaker(clock),
    private val client: OkHttpClient = defaultHttpClient(),
    private val requireHttps: Boolean = true
) {
    data class VerifiedStream(
        val url: String,
        val codec: String,
        val bitrate: Int,
        val sampleRate: Int,
        val bitDepth: Int,
        val instanceHost: String,
        val expiresAtMs: Long
    )

    internal data class SearchTrack(
        val id: String,
        val title: String,
        val artist: String,
        val durationSeconds: Long?
    )

    suspend fun resolveAcrossInstances(
        instanceUrls: List<String>,
        song: StreamingSong,
        preferHiRes: Boolean = true
    ): VerifiedStream? = withContext(Dispatchers.IO) {
        val validHosts = instanceUrls
            .mapNotNull { normalizeBaseUrl(it) }
            .distinctBy { it.toString() }
        if (validHosts.isEmpty()) return@withContext null

        val query = LosslessTrackMatcher.buildQuery(song.title, song.artist)
        if (query.isBlank()) return@withContext null

        for (baseUrl in validHosts) {
            val hostKey = baseUrl.host.lowercase(Locale.ROOT)
            if (circuitBreaker.isOpen(hostKey)) continue
            val resolved = resolveOnInstance(baseUrl, hostKey, song, query, preferHiRes)
            if (resolved != null) {
                circuitBreaker.recordSuccess(hostKey)
                return@withContext resolved
            }
        }
        null
    }

    fun resetAll(instanceUrls: List<String>) {
        instanceUrls.mapNotNull { normalizeBaseUrl(it)?.host?.lowercase(Locale.ROOT) }
            .forEach(circuitBreaker::reset)
    }

    private fun resolveOnInstance(
        baseUrl: okhttp3.HttpUrl,
        hostKey: String,
        song: StreamingSong,
        query: String,
        preferHiRes: Boolean
    ): VerifiedStream? {
        val searchUrl = baseUrl.newBuilder()
            .addPathSegment("search")
            .addPathSegment("")
            .addQueryParameter("s", query)
            .addQueryParameter("limit", "10")
            .build()

        val searchBody = executeGetJson(searchUrl.toString(), hostKey) ?: return null
        val candidates = parseSearchTracks(searchBody)
        if (candidates.isEmpty()) return null

        val bestMatch = candidates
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
            .maxByOrNull { (_, score) -> score }
            ?.first
            ?: return null

        val qualities = if (preferHiRes) {
            listOf("HI_RES_LOSSLESS", "LOSSLESS")
        } else {
            listOf("LOSSLESS")
        }

        for (quality in qualities) {
            val stream = resolveTrackManifest(baseUrl, hostKey, bestMatch.id, quality, song.duration)
            if (stream != null) return stream
            if (circuitBreaker.isOpen(hostKey)) return null
        }
        return null
    }

    private fun resolveTrackManifest(
        baseUrl: okhttp3.HttpUrl,
        hostKey: String,
        trackId: String,
        quality: String,
        expectedDurationMs: Long
    ): VerifiedStream? {
        val trackUrl = baseUrl.newBuilder()
            .addPathSegment("track")
            .addPathSegment("")
            .addQueryParameter("id", trackId)
            .addQueryParameter("quality", quality)
            .build()

        val body = executeGetJson(trackUrl.toString(), hostKey) ?: return null
        val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return null
        val data = root.objectOrNull("data") ?: root

        val manifestMime = data.stringOrEmpty("manifestMimeType").lowercase(Locale.ROOT)
        // ExoPlayer's standard progressive source cannot play MPEG-DASH XML manifests verbatim;
        // fallback cleanly to "LOSSLESS" which returns direct audio/flac URLs in BTS JSON.
        if (manifestMime.contains("dash+xml") || manifestMime.contains("mpegurl")) {
            return null
        }

        val manifestEncoded = data.stringOrEmpty("manifest")
        if (manifestEncoded.isBlank()) return null

        val decodedJson = decodeBase64Manifest(manifestEncoded) ?: return null
        val encryption = decodedJson.stringOrEmpty("encryptionType").uppercase(Locale.ROOT)
        if (encryption.isNotBlank() && encryption != "NONE") return null

        val urls = decodedJson.getAsJsonArray("urls") ?: return null
        val mediaUrlString = (0 until urls.size())
            .asSequence()
            .mapNotNull { idx -> urls.get(idx)?.takeIf { it.isJsonPrimitive }?.asString?.trim() }
            .firstOrNull { url ->
                val parsed = url.toHttpUrlOrNull()
                parsed != null && (!requireHttps || parsed.isHttps)
            }
            ?: return null

        val probe = runCatching {
            LosslessMediaProbe.probe(
                client = client,
                url = mediaUrlString,
                expectedDurationMs = expectedDurationMs,
                requireLossless = true
            )
        }.onFailure { err ->
            if (err is IOException) circuitBreaker.recordFailure(hostKey)
        }.getOrNull() ?: return null

        if (!probe.isLossless) return null

        val sampleRate = probe.sampleRateHz ?: data.intOrNull("sampleRate") ?: DEFAULT_SAMPLE_RATE_HZ
        val bitDepth = probe.bitDepth ?: data.intOrNull("bitDepth") ?: 16
        val bitrate = probe.estimatedBitrateBps
            ?: (sampleRate.toLong() * bitDepth * 2L * 65L / 100L).toInt().coerceAtLeast(700_000)

        return VerifiedStream(
            url = mediaUrlString,
            codec = probe.codec,
            bitrate = bitrate,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            instanceHost = hostKey,
            expiresAtMs = clock() + STREAM_URL_TTL_MS
        )
    }

    internal fun decodeBase64Manifest(encoded: String): JsonObject? {
        return runCatching {
            val bytes = Base64.getDecoder().decode(encoded.trim())
            val text = bytes.toString(Charsets.UTF_8)
            JsonParser.parseString(text).asJsonObject
        }.getOrNull()
    }

    internal fun parseSearchTracks(body: String): List<SearchTrack> {
        val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return emptyList()
        val dataObj = root.objectOrNull("data")
        val itemsArray: JsonArray? = dataObj?.arrayOrNull("items")
            ?: dataObj?.objectOrNull("tracks")?.arrayOrNull("items")
            ?: root.arrayOrNull("tracks")
            ?: root.arrayOrNull("items")
        if (itemsArray == null) return emptyList()

        return itemsArray.mapNotNull { element ->
            val row = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val track = row.objectOrNull("item") ?: row
            if (track.has("allowStreaming") && !track.get("allowStreaming").asBoolean) return@mapNotNull null
            if (track.has("streamReady") && !track.get("streamReady").asBoolean) return@mapNotNull null

            val id = track.stringOrEmpty("trackId").ifBlank { track.stringOrEmpty("id") }
                .takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val baseTitle = track.stringOrEmpty("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val version = track.stringOrEmpty("version")
            val fullTitle = if (version.isNotBlank() && !baseTitle.contains(version, ignoreCase = true)) {
                "$baseTitle ($version)"
            } else {
                baseTitle
            }
            val artist = extractArtistName(track) ?: return@mapNotNull null
            val rawDuration = track.longOrNull("duration")?.takeIf { it > 0L }
            val durationSeconds = rawDuration?.let { if (it > 10_000L) it / 1000L else it }
            SearchTrack(id = id, title = fullTitle, artist = artist, durationSeconds = durationSeconds)
        }
    }

    private fun extractArtistName(track: JsonObject): String? {
        track.arrayOrNull("artistNames")?.let { names ->
            val first = (0 until names.size())
                .mapNotNull { idx -> names.get(idx)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotBlank() } }
                .firstOrNull()
            if (first != null) return first
        }
        track.arrayOrNull("artists")?.let { credits ->
            val joined = (0 until credits.size())
                .mapNotNull { idx ->
                    credits.get(idx)?.takeIf { it.isJsonObject }?.asJsonObject?.let { credit ->
                        credit.stringOrEmpty("name").ifBlank { credit.stringOrEmpty("displayName") }
                    }?.takeIf { it.isNotBlank() }
                }
                .take(2)
                .joinToString(", ")
            if (joined.isNotBlank()) return joined
        }
        return track.objectOrNull("artist")?.stringOrEmpty("name")?.takeIf { it.isNotBlank() }
    }

    private fun executeGetJson(url: String, hostKey: String): String? {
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
                        circuitBreaker.recordFailure(hostKey, response.header("Retry-After"))
                        null
                    }
                    !response.isSuccessful -> null
                    else -> response.body.string().takeIf { it.isNotBlank() }
                }
            }
        } catch (e: IOException) {
            circuitBreaker.recordFailure(hostKey)
            Log.w(TAG, "HiFi-API ($hostKey) request failed: ${e.message}")
            null
        } catch (e: Exception) {
            Log.w(TAG, "HiFi-API ($hostKey) unexpected error: ${e.message}")
            null
        }
    }

    private fun normalizeBaseUrl(raw: String): okhttp3.HttpUrl? {
        val parsed = raw.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
        if (requireHttps && !parsed.isHttps) return null
        return parsed
    }

    private fun JsonObject.objectOrNull(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.arrayOrNull(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.stringOrEmpty(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()

    private fun JsonObject.longOrNull(key: String): Long? =
        runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asLong }.getOrNull()

    private fun JsonObject.intOrNull(key: String): Int? =
        runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asInt }.getOrNull()

    companion object {
        private const val TAG = "HiFiApiClient"
        private const val DEFAULT_SAMPLE_RATE_HZ = 44_100
        private const val STREAM_URL_TTL_MS = 10 * 60_000L

        fun parseConfiguredUrls(raw: String?): List<String> = raw
            .orEmpty()
            .split(',', '\n', ';', ' ')
            .map { it.trim().trimEnd('/') }
            .filter { it.isNotBlank() }
            .distinct()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3_500, TimeUnit.MILLISECONDS)
            .readTimeout(5_000, TimeUnit.MILLISECONDS)
            .callTimeout(8_000, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
