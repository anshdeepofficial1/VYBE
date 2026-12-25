/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Qobuz lossless provider integration inspired by YumaPlayer's QBDLX architecture.
 * Directly interfaces with the Qobuz API using credentials belonging to the connected
 * Qobuz account. A token is always paired with the app id and secret that minted it.
 */

package chromahub.rhythm.app.features.streaming.data.provider

import android.util.Log
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Handles communication, candidate matching, and playback stream resolution
 * with the Qobuz catalogue for genuine lossless FLAC playback.
 */
class QobuzClient(
    private val credentialsProvider: () -> List<Credentials>,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val baseUrl: String = BASE_URL,
    private val warningLogger: (String) -> Unit = { message -> Log.w(TAG, message) },
    private val infoLogger: (String) -> Unit = { message -> Log.i(TAG, message) }
) {

    companion object {
        private const val TAG = "QobuzClient"
        private const val BASE_URL = "https://www.qobuz.com"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Mobile Safari/537.36"

        // Format IDs
        const val FORMAT_MP3_320 = 5
        const val FORMAT_FLAC_CD = 6        // 16-bit / 44.1 kHz
        const val FORMAT_FLAC_HI_RES_96 = 7 // 24-bit / up to 96 kHz
        const val FORMAT_FLAC_HI_RES_192 = 27 // 24-bit / up to 192 kHz

        private val cachedFormats = ConcurrentHashMap<Long, ResolvedFormatMetadata>()

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        fun getCachedFormat(trackId: Long): ResolvedFormatMetadata? = cachedFormats[trackId]

        fun recordFormat(trackId: Long, format: ResolvedFormatMetadata) {
            cachedFormats[trackId] = format
            if (cachedFormats.size > 2_000) {
                cachedFormats.keys.take(cachedFormats.size - 2_000).forEach(cachedFormats::remove)
            }
        }
    }

    /**
     * Qobuz binds a user auth token to the app id that created it. Keeping the complete
     * triple together prevents a valid account from being mistaken for a dead token and
     * prevents Qobuz from silently returning a short preview instead of the real FLAC.
     */
    data class Credentials(
        val appId: String,
        val appSecret: String,
        val userAuthToken: String,
        val country: String? = null
    ) {
        fun normalizedOrNull(): Credentials? {
            val id = appId.trim()
            val secret = appSecret.trim()
            val token = userAuthToken.trim()
            if (id.isEmpty() || secret.isEmpty() || token.isEmpty()) return null
            return copy(appId = id, appSecret = secret, userAuthToken = token, country = country?.trim())
        }

        internal fun healthKey(): String = "$appId:${userAuthToken.hashCode()}"
    }

    data class ResolvedFormatMetadata(
        val bitrate: Int,
        val sampleRate: Int,
        val bitDepth: Int,
        val codec: String = "FLAC",
        val isLossless: Boolean = true
    )

    data class QobuzTrack(
        val id: Long,
        val title: String,
        val artist: String,
        val album: String?,
        val isrc: String?,
        val durationSec: Int,
        val streamable: Boolean,
        val maxBitDepth: Int,
        val maxSampleRateKhz: Float,
        val artworkUrl: String?
    )

    data class QobuzStreamResult(
        val url: String,
        val codec: String = "FLAC",
        val bitDepth: Int,
        val sampleRateHz: Int,
        val expiresAtMs: Long,
        val formatId: Int,
        val isLossless: Boolean = true
    )

    // Dead credential cooldown tracker (60 seconds)
    private val deadUntil = ConcurrentHashMap<String, Long>()
    private val lastFailedAt = ConcurrentHashMap<String, Long>()
    private val trackCredentials = ConcurrentHashMap<Long, Credentials>()
    private val deadCooldownMs = 60_000L

    fun isConfigured(): Boolean = configuredCredentials().isNotEmpty()

    fun resetHealth() {
        deadUntil.clear()
        lastFailedAt.clear()
    }

    /** Stable, non-secret marker used to invalidate misses when account settings change. */
    fun configurationFingerprint(): Int = configuredCredentials()
        .map(Credentials::healthKey)
        .sorted()
        .hashCode()

    private fun configuredCredentials(): List<Credentials> = credentialsProvider()
        .mapNotNull(Credentials::normalizedOrNull)
        .distinctBy { it.healthKey() }

    private fun isDead(credentials: Credentials): Boolean {
        val key = credentials.healthKey()
        val until = deadUntil[key] ?: return false
        if (System.currentTimeMillis() < until) return true
        deadUntil.remove(key)
        return false
    }

    private fun markDead(credentials: Credentials, reason: String) {
        val now = System.currentTimeMillis()
        val key = credentials.healthKey()
        deadUntil[key] = now + deadCooldownMs
        lastFailedAt[key] = now
        warningLogger("Qobuz credential rejected ($reason); trying the next configured account")
    }

    private fun recordAlive(credentials: Credentials) {
        val key = credentials.healthKey()
        deadUntil.remove(key)
        lastFailedAt.remove(key)
    }

    private fun liveCredentials(preferred: Credentials? = null): List<Credentials> {
        val configured = configuredCredentials()
        val ordered = buildList {
            preferred?.normalizedOrNull()?.let(::add)
            addAll(configured)
        }.distinctBy { it.healthKey() }
        return ordered.filterNot(::isDead)
            .sortedBy { lastFailedAt[it.healthKey()] ?: 0L }
    }

    /**
     * Signs requests with md5("trackgetFileUrl" + "format_id$formatId" + "intentstream" + "track_id$trackId" + ts + appSecret)
     */
    fun signGetFileUrl(ts: Long, trackId: Long, formatId: Int, appSecret: String): String {
        val raw = "trackgetFileUrl" + "format_id$formatId" + "intentstream" + "track_id$trackId" + ts + appSecret
        return md5(raw)
    }

    private fun md5(s: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Searches Qobuz tracks.
     */
    suspend fun searchTracks(query: String, limit: Int = 10): List<QobuzTrack> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        for (credentials in liveCredentials()) {
            val tracks = searchWithCredentials(query, limit, credentials) ?: continue
            recordAlive(credentials)
            if (tracks.isNotEmpty()) {
                tracks.forEach { trackCredentials[it.id] = credentials }
                return@withContext tracks
            }
        }
        emptyList()
    }

    private fun searchWithCredentials(
        query: String,
        limit: Int,
        credentials: Credentials
    ): List<QobuzTrack>? {
        val url = "$baseUrl/api.json/0.2/catalog/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("type", "tracks")
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("app_id", credentials.appId)
            .build()
        val request = authorizedRequest(url.toString(), credentials)

        return try {
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (isRejected(response.code, body)) {
                    markDead(credentials, "HTTP ${response.code}")
                    return null
                }
                if (!response.isSuccessful) {
                    warningLogger("Qobuz search failed with HTTP ${response.code}")
                    return null
                }
                parseTracks(body)
            }
        } catch (error: Exception) {
            warningLogger("Qobuz search failed: ${error.javaClass.simpleName}")
            null
        }
    }

    private fun parseTracks(body: String): List<QobuzTrack> {
        val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return emptyList()
        val items = root.getAsJsonObject("tracks")?.getAsJsonArray("items") ?: return emptyList()
        return buildList(items.size()) {
            for (element in items) {
                val obj = element.asJsonObject
                val id = obj.get("id")?.asLong ?: continue
                val albumObj = obj.getAsJsonObject("album")
                add(
                    QobuzTrack(
                        id = id,
                        title = obj.get("title")?.asString.orEmpty(),
                        artist = obj.getAsJsonObject("performer")?.get("name")?.asString.orEmpty(),
                        album = albumObj?.get("title")?.asString,
                        isrc = obj.get("isrc")?.asString,
                        durationSec = obj.get("duration")?.asInt ?: 0,
                        streamable = obj.get("streamable")?.asBoolean ?: true,
                        maxBitDepth = obj.get("maximum_bit_depth")?.asInt ?: 16,
                        maxSampleRateKhz = obj.get("maximum_sampling_rate")?.asFloat ?: 44.1f,
                        artworkUrl = albumObj?.getAsJsonObject("image")?.get("large")?.asString
                    )
                )
            }
        }
    }

    /**
     * Resolves the best corresponding track candidate from Qobuz using YumaPlayer-style
     * confidence scoring with ISRC priority, title Jaccard similarity, distinctive artist matching,
     * and duration drift penalties.
     */
    suspend fun findMatchingTrack(
        title: String,
        artist: String,
        durationMs: Long?,
        isrc: String? = null
    ): QobuzTrack? = withContext(Dispatchers.IO) {
        val searchTerms = buildList {
            if (!isrc.isNullOrBlank()) add(isrc)
            add("$artist $title".trim())
            val primaryArtist = artist.substringBefore(",").trim()
            if (primaryArtist.isNotEmpty() && !primaryArtist.equals(artist.trim(), ignoreCase = true)) {
                add("$primaryArtist $title".trim())
            }
        }.distinct()

        for (term in searchTerms) {
            val candidates = searchTracks(term, limit = 8)
            if (candidates.isEmpty()) continue

            val scored = candidates.map { track ->
                track to scoreCandidate(
                    queryTitle = title,
                    queryArtist = artist,
                    queryIsrc = isrc,
                    queryDurationMs = durationMs,
                    cand = track
                )
            }.filter { it.second >= 0.5f }

            val best = scored.maxByOrNull { it.second }
            if (best != null) {
                Log.d(TAG, "Found Qobuz match for '$title' by '$artist' -> '${best.first.title}' by '${best.first.artist}' (confidence: ${best.second})")
                return@withContext best.first
            }
        }
        null
    }

    /**
     * Scores a Qobuz catalog candidate against the target track.
     */
    fun scoreCandidate(
        queryTitle: String,
        queryArtist: String,
        queryIsrc: String?,
        queryDurationMs: Long?,
        cand: QobuzTrack
    ): Float {
        if (!cand.streamable) return 0f

        // ISRC match short-circuits to 0.95
        if (!queryIsrc.isNullOrBlank() && !cand.isrc.isNullOrBlank() &&
            queryIsrc.equals(cand.isrc, ignoreCase = true)
        ) {
            return 0.95f
        }

        val titleSim = jaccard(normalize(queryTitle), normalize(cand.title))
        val artistSim = artistSimilarity(normalize(queryArtist), normalize(cand.artist))

        val durationFactor: Float = run {
            if (queryDurationMs == null || queryDurationMs <= 0 || cand.durationSec <= 0) return@run 1.0f
            val candMs = cand.durationSec * 1000L
            val drift = abs(queryDurationMs - candMs).toDouble() / queryDurationMs.toDouble()
            when {
                drift < 0.05 -> 1.0f      // <5% difference: identical cut
                drift < 0.10 -> 0.85f     // 5-10%: normal intro/outro variance
                drift < 0.20 -> 0.60f     // 10-20%: possible edit
                else -> 0.25f             // dramatic mismatch (live/extended/mismatch)
            }
        }

        return titleSim * artistSim * durationFactor
    }

    /**
     * Resolves a Qobuz track ID to an authenticated FLAC stream URL.
     * Tries the requested format first, with automatic downgrade through available FLAC formats
     * (27: 24/192 -> 7: 24/96 -> 6: 16/44.1 CD).
     */
    suspend fun resolveStreamUrl(
        trackId: Long,
        preferredFormatId: Int = FORMAT_FLAC_HI_RES_192
    ): QobuzStreamResult? = withContext(Dispatchers.IO) {
        val formatLadder = when (preferredFormatId) {
            FORMAT_FLAC_CD -> listOf(FORMAT_FLAC_CD, FORMAT_FLAC_HI_RES_96, FORMAT_FLAC_HI_RES_192)
            FORMAT_FLAC_HI_RES_96 -> listOf(FORMAT_FLAC_HI_RES_96, FORMAT_FLAC_HI_RES_192, FORMAT_FLAC_CD)
            else -> listOf(FORMAT_FLAC_HI_RES_192, FORMAT_FLAC_HI_RES_96, FORMAT_FLAC_CD)
        }

        for (credentials in liveCredentials(trackCredentials[trackId])) {
            var credentialRejected = false
            for (formatId in formatLadder) {
                val result = resolveOnce(trackId, formatId, credentials)
                when (result) {
                    ResolveAttempt.Rejected -> {
                        credentialRejected = true
                        break
                    }
                    ResolveAttempt.Unavailable -> Unit
                    is ResolveAttempt.Resolved -> {
                        recordAlive(credentials)
                        trackCredentials[trackId] = credentials
                        return@withContext result.stream
                    }
                }
            }
            if (credentialRejected) continue
        }
        null
    }

    private sealed interface ResolveAttempt {
        data class Resolved(val stream: QobuzStreamResult) : ResolveAttempt
        data object Rejected : ResolveAttempt
        data object Unavailable : ResolveAttempt
    }

    private fun resolveOnce(
        trackId: Long,
        formatId: Int,
        credentials: Credentials
    ): ResolveAttempt {
        val timestamp = System.currentTimeMillis() / 1000L
        val signature = signGetFileUrl(timestamp, trackId, formatId, credentials.appSecret)
        val url = "$baseUrl/api.json/0.2/track/getFileUrl".toHttpUrl().newBuilder()
            .addQueryParameter("track_id", trackId.toString())
            .addQueryParameter("format_id", formatId.toString())
            .addQueryParameter("app_id", credentials.appId)
            .addQueryParameter("request_ts", timestamp.toString())
            .addQueryParameter("request_sig", signature)
            .addQueryParameter("intent", "stream")
            .build()

        return try {
            httpClient.newCall(authorizedRequest(url.toString(), credentials)).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (isRejected(response.code, body)) {
                    markDead(credentials, "HTTP ${response.code}")
                    return ResolveAttempt.Rejected
                }
                if (!response.isSuccessful) return ResolveAttempt.Unavailable
                val json = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                    ?: return ResolveAttempt.Unavailable
                val returnedFormat = json.get("format_id")?.asInt ?: 0
                val restrictions = json.getAsJsonArray("restrictions")
                val unauthenticated = restrictions?.any {
                    it.asJsonObject.get("code")?.asString.equals("UserUnauthenticated", ignoreCase = true)
                } ?: false
                if ((json.get("sample")?.asBoolean ?: false) ||
                    returnedFormat == FORMAT_MP3_320 || unauthenticated
                ) {
                    markDead(credentials, "preview-only response")
                    return ResolveAttempt.Rejected
                }
                val fileUrl = json.get("url")?.asString.orEmpty()
                if (fileUrl.isBlank() || returnedFormat < FORMAT_FLAC_CD) return ResolveAttempt.Unavailable

                val bitDepth = json.get("bit_depth")?.asInt
                    ?: if (returnedFormat >= FORMAT_FLAC_HI_RES_96) 24 else 16
                val sampleRateHz = ((json.get("sampling_rate")?.asFloat ?: 44.1f) * 1000f).toInt()
                val expiresAtMs = parseEtspMs(fileUrl) ?: (System.currentTimeMillis() + 7_200_000L)
                val approximateBitrate = (bitDepth * sampleRateHz * 2 * 0.65f).toInt()
                recordFormat(
                    trackId,
                    ResolvedFormatMetadata(
                        bitrate = approximateBitrate,
                        sampleRate = sampleRateHz,
                        bitDepth = bitDepth
                    )
                )
                infoLogger("Resolved Qobuz FLAC: $bitDepth-bit/$sampleRateHz Hz")
                ResolveAttempt.Resolved(
                    QobuzStreamResult(
                        url = fileUrl,
                        bitDepth = bitDepth,
                        sampleRateHz = sampleRateHz,
                        expiresAtMs = expiresAtMs,
                        formatId = returnedFormat
                    )
                )
            }
        } catch (error: Exception) {
            warningLogger("Qobuz stream resolution failed: ${error.javaClass.simpleName}")
            ResolveAttempt.Unavailable
        }
    }

    private fun authorizedRequest(url: String, credentials: Credentials): Request = Request.Builder()
        .url(url)
        .header("X-App-Id", credentials.appId)
        .header("X-User-Auth-Token", credentials.userAuthToken)
        .header("Accept", "application/json")
        .header("User-Agent", USER_AGENT)
        .get()
        .build()

    /**
     * Validates a candidate credential triple against Qobuz track catalog/stream endpoints.
     */
    suspend fun testCredentials(
        appId: String,
        appSecret: String,
        userAuthToken: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val candidate = Credentials(appId, appSecret, userAuthToken).normalizedOrNull()
            ?: return@withContext Result.failure(IllegalArgumentException("App ID, App Secret, and User Auth Token are all required."))
        try {
            val searchTracks = searchWithCredentials(query = "Daft Punk Get Lucky", limit = 1, credentials = candidate)
                ?: return@withContext Result.failure(IllegalStateException("Qobuz rejected this App ID / User Token (HTTP 401/403)."))
            val firstTrack = searchTracks.firstOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Qobuz App ID returned 0 catalog tracks — credential set may be inactive."))
            when (val attempt = resolveOnce(firstTrack.id, FORMAT_FLAC_CD, candidate)) {
                is ResolveAttempt.Resolved ->
                    Result.success("Verified Qobuz ${attempt.stream.bitDepth}-bit/${attempt.stream.sampleRateHz} Hz FLAC")
                ResolveAttempt.Rejected ->
                    Result.failure(IllegalStateException("Qobuz rejected stream signing or returned preview-only (verify App Secret & User Token)."))
                ResolveAttempt.Unavailable ->
                    Result.failure(IllegalStateException("No FLAC URL returned for test track (subscription may lack Hi-Fi streaming)."))
            }
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    private fun isRejected(statusCode: Int, body: String): Boolean =
        statusCode == 401 || (statusCode == 403 && body.contains("USER_BLOCKED", ignoreCase = true))

    private fun parseEtspMs(url: String): Long? {
        val regex = Regex("""[?&]etsp=(\d+)""")
        val match = regex.find(url) ?: return null
        val secs = match.groupValues[1].toLongOrNull() ?: return null
        return secs * 1000L
    }

    private fun normalize(s: String): String =
        s.lowercase()
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("\\[[^]]*\\]"), " ")
            .replace(Regex("(?i)\\b(feat\\.?|ft\\.?|featuring)\\b.*"), " ")
            .replace(Regex("[''`]"), "")
            .replace(Regex("[^\\p{L}\\p{N}\\p{S}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun jaccard(a: String, b: String): Float {
        val setA = a.split(" ").filter { it.isNotEmpty() }.toSet()
        val setB = b.split(" ").filter { it.isNotEmpty() }.toSet()
        if (setA.isEmpty() || setB.isEmpty()) return 0f
        val intersection = setA.intersect(setB).size.toFloat()
        val union = setA.union(setB).size.toFloat()
        return intersection / union
    }

    private fun artistSimilarity(a: String, b: String): Float {
        val setA = a.split(" ").filter { it.isNotEmpty() }.toSet()
        val setB = b.split(" ").filter { it.isNotEmpty() }.toSet()
        if (setA.isEmpty() || setB.isEmpty()) return 0f

        val intersection = setA.intersect(setB)
        val union = setA.union(setB)
        val jaccardScore = intersection.size.toFloat() / union.size.toFloat()

        val smallerSize = minOf(setA.size, setB.size)
        val smallerFullyCovered = intersection.size == smallerSize
        val hasDistinctiveOverlap = intersection.any { token ->
            token.length > 3 || token.any { ch -> !ch.isLetterOrDigit() }
        }

        val coverageScore = if (smallerFullyCovered && hasDistinctiveOverlap) 1.0f else 0f
        return maxOf(jaccardScore, coverageScore)
    }
}
