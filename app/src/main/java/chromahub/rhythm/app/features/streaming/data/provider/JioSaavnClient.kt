/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.data.provider

import android.util.Log
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Public-catalogue client for JioSaavn.
 *
 * JioSaavn's own web player asks the same endpoint used here. To turn `encrypted_media_url`
 * into a playable CDN link without client-side DES decryption, VYBE uses JioSaavn's
 * `song.generateAuthToken` endpoint. Nothing in this file bypasses DRM or a paywall: the
 * 320 kbps object is only requested when JioSaavn itself reports the song as 320 kbps capable.
 *
 * The catalogue covers the languages JioSaavn licenses, primarily Hindi, Punjabi, Tamil, Telugu,
 * Kannada, Malayalam, Marathi, Bengali and Gujarati, plus a large English/international section.
 */
class JioSaavnClient(
    private val apiBaseUrl: String = API_BASE
) {

    data class ResolvedFormatMetadata(
        val bitrate: Int,
        val sampleRate: Int,
        val codec: String
    )

    /**
     * Provider-side song with the fields needed for both browsing and confident matching.
     */
    data class Track(
        val id: String,
        val title: String,
        val artist: String,
        val album: String,
        val albumId: String?,
        val durationMs: Long,
        val artworkUrl: String?,
        val year: Int?,
        val language: String?,
        val has320: Boolean
    ) {
        fun toProviderSong(): ProviderSong = ProviderSong(
            providerId = id,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUrl = artworkUrl,
            albumId = albumId,
            albumArtist = artist.substringBefore(",").trim().ifBlank { null },
            year = year,
            artistNames = artist.split(",").map { it.trim() }.filter { it.isNotBlank() },
            bitrate = if (has320) 320_000 else 96_000,
            sampleRate = 44_100,
            channels = 2,
            codec = "AAC"
        )
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    // ---------------------------------------------------------------------------------------
    // Search
    // ---------------------------------------------------------------------------------------

    suspend fun searchTracks(query: String, limit: Int = 30): List<Track> = withContext(Dispatchers.IO) {
        val json = getJson(
            apiUrl(
                "__call" to "search.getResults",
                "q" to query,
                "_format" to "json",
                "_marker" to "0",
                "api_version" to "4",
                "ctx" to "web6dot0",
                "n" to limit.toString()
            )
        ) ?: return@withContext emptyList()

        json.array("results")
            .mapNotNull { it.asObjectOrNull()?.toTrack() }
            .distinctBy { it.id }
    }

    suspend fun searchSongs(query: String, limit: Int = 30): Result<List<ProviderSong>> =
        runCatching { searchTracks(query, limit).map { it.toProviderSong() } }

    suspend fun searchAlbums(query: String, limit: Int = 30): Result<List<ProviderAlbum>> =
        runCatching {
            val json = getJson(
                apiUrl(
                    "__call" to "search.getAlbumResults",
                    "q" to query,
                    "_format" to "json",
                    "_marker" to "0",
                    "api_version" to "4",
                    "ctx" to "web6dot0",
                    "n" to limit.toString()
                )
            ) ?: return@runCatching emptyList()

            json.array("results").mapNotNull { element ->
                val item = element.asObjectOrNull() ?: return@mapNotNull null
                val id = item.str("id") ?: return@mapNotNull null
                ProviderAlbum(
                    providerId = id,
                    title = htmlDecode(item.str("title").orEmpty()),
                    artist = htmlDecode(item.str("subtitle").orEmpty()).substringBefore(" - ").trim()
                        .ifBlank { "Various Artists" },
                    artworkUrl = upgradeArtwork(item.str("image")),
                    songCount = item.str("more_info")?.toIntOrNull() ?: 0,
                    year = item.str("year")?.toIntOrNull()
                )
            }
        }

    suspend fun searchArtists(query: String, limit: Int = 20): Result<List<ProviderArtist>> =
        runCatching {
            val json = getJson(
                apiUrl(
                    "__call" to "search.getArtistResults",
                    "q" to query,
                    "_format" to "json",
                    "_marker" to "0",
                    "api_version" to "4",
                    "ctx" to "web6dot0",
                    "n" to limit.toString()
                )
            ) ?: return@runCatching emptyList()

            json.array("results").mapNotNull { element ->
                val item = element.asObjectOrNull() ?: return@mapNotNull null
                val id = item.str("id") ?: return@mapNotNull null
                ProviderArtist(
                    providerId = id,
                    name = htmlDecode(item.str("title").orEmpty()),
                    artworkUrl = upgradeArtwork(item.str("image")),
                    songCount = item.str("more_info")?.toIntOrNull() ?: 0,
                    albumCount = 0
                )
            }
        }

    suspend fun searchPlaylists(query: String, limit: Int = 20): Result<List<ProviderPlaylist>> =
        runCatching {
            val json = getJson(
                apiUrl(
                    "__call" to "search.getPlaylistResults",
                    "q" to query,
                    "_format" to "json",
                    "_marker" to "0",
                    "api_version" to "4",
                    "ctx" to "web6dot0",
                    "n" to limit.toString()
                )
            ) ?: return@runCatching emptyList()

            json.array("results").mapNotNull { element ->
                val item = element.asObjectOrNull() ?: return@mapNotNull null
                val id = item.str("id") ?: return@mapNotNull null
                ProviderPlaylist(
                    providerId = id,
                    name = htmlDecode(item.str("title").orEmpty()),
                    description = htmlDecode(item.str("subtitle").orEmpty()).ifBlank { null },
                    artworkUrl = upgradeArtwork(item.str("image")),
                    songCount = item.str("list_count")?.toIntOrNull() ?: 0
                )
            }
        }

    // ---------------------------------------------------------------------------------------
    // Catalogue detail
    // ---------------------------------------------------------------------------------------

    suspend fun getAlbumTracks(albumId: String): List<Track> = withContext(Dispatchers.IO) {
        val json = getJson(
            apiUrl(
                "__call" to "content.getAlbumDetails",
                "_format" to "json",
                "_marker" to "0",
                "albumid" to albumId,
                "ctx" to "web6dot0"
            )
        ) ?: return@withContext emptyList()

        val trackArray = json.array("songs").takeIf { it.size() > 0 } ?: json.array("list")
        trackArray.mapNotNull { element ->
            val item = element.asObjectOrNull() ?: return@mapNotNull null
            item.toTrack(defaultAlbum = json.str("title"), defaultAlbumId = albumId)
        }
    }

    suspend fun getPlaylistTracks(playlistId: String): List<Track> = withContext(Dispatchers.IO) {
        val json = getJson(
            apiUrl(
                "__call" to "playlist.getDetails",
                "_format" to "json",
                "_marker" to "0",
                "listid" to playlistId,
                "ctx" to "web6dot0"
            )
        ) ?: return@withContext emptyList()

        val trackArray = json.array("songs").takeIf { it.size() > 0 } ?: json.array("list")
        trackArray.mapNotNull { element ->
            element.asObjectOrNull()?.toTrack()
        }
    }

    suspend fun getArtistTopTracks(artistId: String, limit: Int = 30): List<Track> =
        withContext(Dispatchers.IO) {
            val json = getJson(
                apiUrl(
                    "__call" to "artist.getArtistPageDetails",
                    "_format" to "json",
                    "_marker" to "0",
                    "artistId" to artistId,
                    "ctx" to "web6dot0"
                )
            ) ?: return@withContext emptyList()

            json.array("topSongs")
                .mapNotNull { it.asObjectOrNull()?.toTrack() }
                .take(limit)
        }

    suspend fun getTrending(language: String, limit: Int = 30): List<Track> =
        withContext(Dispatchers.IO) {
            val json = getJson(
                apiUrl(
                    "__call" to "content.getTrending",
                    "_format" to "json",
                    "_marker" to "0",
                    "entity_type" to "song",
                    "entity_language" to language,
                    "ctx" to "web6dot0"
                )
            ) ?: return@withContext emptyList()

            // content.getTrending returns [{ type, details: { ... }, language }] rather than
            // the search shape, so unwrap the nested song object before mapping.
            json.asArray()
                .mapNotNull {
                    val element = it.asObjectOrNull() ?: return@mapNotNull null
                    (element.obj("details") ?: element).toTrack()
                }
                .take(limit)
        }

    // ---------------------------------------------------------------------------------------
    // Stream resolution
    // ---------------------------------------------------------------------------------------

    /**
     * Resolves a playable CDN URL for [songId].
     *
     * [quality] follows VYBE's existing vocabulary (LOW/NORMAL/HIGH/LOSSLESS). JioSaavn's
     * ceiling is 320 kbps AAC, so LOSSLESS is answered with the best honest stream instead of
     * being relabelled as lossless.
     */
    suspend fun resolveStreamUrl(songId: String, quality: String): String? =
        withContext(Dispatchers.IO) {
            try {
                val details = getJson(
                    apiUrl(
                        "__call" to "song.getDetails",
                        "cc" to "in",
                        "_marker" to "0",
                        "_format" to "json",
                        "pids" to songId
                    )
                )?.obj(songId) ?: return@withContext null

                val encrypted = details.str("encrypted_media_url")
                    ?: details.obj("more_info").str("encrypted_media_url")
                    ?: return@withContext null

                val has320 = details.str("320kbps").equals("true", ignoreCase = true) ||
                    details.obj("more_info").str("320kbps").equals("true", ignoreCase = true)

                val requested = when (quality.uppercase(Locale.ROOT)) {
                    "LOW" -> 96
                    "NORMAL" -> 160
                    else -> 320
                }

                // JioSaavn's song.generateAuthToken expects 96, 128, or 320 (160 maps to 96).
                val authBitrate = when {
                    requested >= 320 && has320 -> 320
                    requested >= 160 && has320 -> 128
                    else -> 96
                }

                // Some responses bundle several qualities comma-separated; the first is the
                // canonical one for this song.
                val authUrl = requestAuthMediaUrl(encrypted.substringBefore(","), authBitrate)
                    ?: return@withContext null

                // Never claim a bitrate the song does not have. Only escalate when JioSaavn
                // itself flags the track as 320-capable, then verify the object exists.
                val ladder = buildList {
                    if (requested >= 320 && has320) add(320)
                    if (requested >= 160 && has320) add(160)
                    add(96)
                }.distinct()

                val permanentUrl = toPermanentCdnUrl(authUrl)
                if (permanentUrl != null) {
                    for (kbps in ladder) {
                        val candidate = retargetBitrate(permanentUrl, kbps)
                        if (probe(candidate)) {
                            streamFormatCache[songId] = ResolvedFormatMetadata(
                                bitrate = kbps * 1000,
                                sampleRate = 44_100,
                                codec = "AAC"
                            )
                            Log.d(TAG, "Resolved $songId at $kbps kbps")
                            return@withContext candidate
                        }
                    }
                }

                // Fall back to the server-signed auth_url untouched so its signature stays valid.
                val resolvedKbps = inferBitrateKbps(
                    url = authUrl,
                    defaultKbps = when (authBitrate) {
                        320 -> 320
                        128 -> 160
                        else -> 96
                    }
                )
                streamFormatCache[songId] = ResolvedFormatMetadata(
                    bitrate = resolvedKbps * 1000,
                    sampleRate = 44_100,
                    codec = "AAC"
                )
                Log.d(TAG, "Resolved $songId via signed auth_url at $resolvedKbps kbps")
                authUrl
            } catch (e: Exception) {
                Log.w(TAG, "Failed to resolve JioSaavn stream for $songId", e)
                null
            }
        }

    /**
     * Finds the JioSaavn stream that corresponds to a song VYBE is about to play from another
     * provider. Matching is deliberately conservative: a wrong song is worse than a lower
     * bitrate, so title, artist and duration must all agree.
     */
    suspend fun findMatchingTrack(
        title: String,
        artist: String,
        durationMs: Long
    ): Track? = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext null
        val meaningfulArtist = LosslessTrackMatcher.isMeaningfulArtist(artist)
        if (!meaningfulArtist && durationMs <= 0L) return@withContext null
        val primaryArtist = artist.substringBefore(",").substringBefore("&").trim()
            .takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
            .orEmpty()
        val versionTags = extractVersionTags(title)
        val searchTitle = buildSearchTitle(title).ifBlank { normalizeForMatch(title).ifBlank { title } }
        val query = listOf(searchTitle, primaryArtist)
            .filter { it.isNotBlank() }
            .joinToString(" ")

        val candidates = searchTracks(query, limit = 10)
        if (candidates.isEmpty()) return@withContext null

        val wantedTitle = normalizeForMatch(title)
        // A blank normalization means the title uses a script the old ASCII-only filter could
        // not keep. Never let "" == "" score a match.
        if (wantedTitle.isBlank()) return@withContext null
        val wantedArtist = normalizeArtist(artist)

        candidates
            .map { candidate ->
                var score = 0.0
                val candidateTitle = normalizeForMatch(candidate.title)
                val exactTitleMatch = candidateTitle == wantedTitle

                score += when {
                    exactTitleMatch -> 4.0
                    candidateTitle.contains(wantedTitle) || wantedTitle.contains(candidateTitle) -> 2.0
                    tokenOverlap(wantedTitle, candidateTitle) >= 0.75 -> 1.2
                    else -> -3.0
                }

                val candidateArtists = normalizeArtist(candidate.artist)
                val meaningfulWantedArtist = LosslessTrackMatcher.isMeaningfulArtist(artist)
                val candCompact = candidateArtists.replace(" ", "")
                val wantedCompact = wantedArtist.replace(" ", "")
                val artistMatches = !meaningfulWantedArtist || (candidateArtists.isNotBlank() && (
                    candidateArtists == wantedArtist ||
                        candidateArtists.contains(wantedArtist) ||
                        wantedArtist.contains(candidateArtists) ||
                        (candCompact.isNotEmpty() && wantedCompact.isNotEmpty() &&
                            (candCompact.contains(wantedCompact) || wantedCompact.contains(candCompact))) ||
                        sharedArtistToken(artist, candidate.artist)
                    ))
                if (!artistMatches) {
                    return@map candidate to Double.NEGATIVE_INFINITY
                }

                val artistScore = when {
                    candidateArtists.isBlank() || wantedArtist.isBlank() -> 0.0
                    candidateArtists == wantedArtist -> 2.0
                    candidateArtists.contains(wantedArtist) || wantedArtist.contains(candidateArtists) -> 1.2
                    sharedArtistToken(artist, candidate.artist) -> 0.8
                    else -> 0.8
                }
                score += artistScore

                // Preserve version editions such as "(Super Slowed)", "(Slowed + Reverb)", "(Remix)"
                // instead of collapsing them all into the original track.
                val candidateVersions = extractVersionTags(candidate.title)
                if (versionTags.isNotEmpty()) {
                    score += if (versionTags == candidateVersions) {
                        2.5
                    } else if (candidateVersions.intersect(versionTags).isNotEmpty()) {
                        0.5
                    } else {
                        -3.5
                    }
                } else if (candidateVersions.any { it in DISTINCT_EDITION_TAGS }) {
                    score -= 3.0
                }

                if (durationMs > 0 && candidate.durationMs > 0) {
                    val deltaSeconds = kotlin.math.abs(candidate.durationMs - durationMs) / 1000.0
                    score += when {
                        deltaSeconds <= 2.0 -> 2.0
                        deltaSeconds <= 5.0 -> 1.0
                        deltaSeconds <= 10.0 -> 0.0
                        // YouTube Music uploads often include spoken intros/outros from music videos.
                        exactTitleMatch && artistScore >= 1.2 && deltaSeconds <= 65.0 -> -1.0
                        else -> -3.0
                    }
                }

                candidate to score
            }
            .filter { it.second >= 4.0 }
            .maxByOrNull { it.second }
            ?.first
    }

    // ---------------------------------------------------------------------------------------
    // URL / payload helpers
    // ---------------------------------------------------------------------------------------

    private fun apiUrl(vararg params: Pair<String, String>): String {
        val builder = apiBaseUrl.toHttpUrl().newBuilder()
        params.forEach { (name, value) -> builder.addQueryParameter(name, value) }
        return builder.build().toString()
    }

    private fun getJson(url: String): JsonElement? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json, text/plain, */*")
                .header("Accept-Language", "en-IN,en;q=0.9")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "HTTP ${response.code} for ${url.substringBefore('?')}")
                    return null
                }
                val body = response.body?.string()?.trim().orEmpty()
                if (body.isEmpty() || body.first() != '{' && body.first() != '[') {
                    Log.w(TAG, "Unexpected payload for ${url.substringBefore('?')}")
                    return null
                }
                JsonParser.parseString(body)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Request failed for ${url.substringBefore('?')}", e)
            null
        }
    }

    /** Cheap existence check so a non-existent higher bitrate never reaches the player. */
    private fun probe(url: String): Boolean = try {
        val request = Request.Builder()
            .url(url)
            .head()
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { it.isSuccessful }
    } catch (_: Exception) {
        false
    }

    private fun retargetBitrate(url: String, kbps: Int): String =
        url.replace(BITRATE_SUFFIX, "_$kbps.$1")

    private fun inferBitrateKbps(url: String, defaultKbps: Int): Int {
        val match = BITRATE_SUFFIX.find(url.substringBefore('?')) ?: return defaultKbps
        return match.groupValues[1].toIntOrNull() ?: defaultKbps
    }

    private fun requestAuthMediaUrl(encrypted: String, bitrate: Int): String? {
        val json = getJson(
            apiUrl(
                "__call" to "song.generateAuthToken",
                "url" to encrypted,
                "bitrate" to bitrate.toString(),
                "api_version" to "4",
                "_format" to "json",
                "ctx" to "web6dot0",
                "_marker" to "0"
            )
        )?.asObjectOrNull() ?: return null

        val status = json.str("status")
        if (status != null && !status.equals("success", ignoreCase = true)) {
            Log.w(TAG, "generateAuthToken returned status=$status")
            return null
        }

        val authUrl = json.str("auth_url")?.trim().orEmpty()
        if (authUrl.isBlank()) return null
        val parsed = authUrl.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "https" && parsed.scheme != "http") return null
        return parsed.toString()
    }

    private fun JsonObject.toTrack(
        defaultAlbum: String? = null,
        defaultAlbumId: String? = null
    ): Track? {
        val id = str("id") ?: return null
        val title = htmlDecode(str("title") ?: str("song") ?: str("name").orEmpty())
        if (title.isBlank()) return null

        val more = obj("more_info")
        val subtitle = htmlDecode(str("subtitle").orEmpty())
        // Search results carry no `singers` field at all; the names live in
        // more_info.artistMap.primary_artists. Album and playlist endpoints return a flat
        // object instead, where `singers` and `primary_artists` sit at the top level.
        val mappedArtists = more.obj("artistMap").array("primary_artists")
            .mapNotNull { element -> element.asObjectOrNull()?.str("name") }
            .map { htmlDecode(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(", ")
        val artist = mappedArtists
            .ifBlank { more.str("singers").orEmpty() }
            .ifBlank { str("singers").orEmpty() }
            .ifBlank { subtitle.substringBefore(" - ").trim() }
            .ifBlank { more.str("singer").orEmpty() }
            .ifBlank { str("primary_artists").orEmpty() }
            .ifBlank { "Unknown Artist" }

        val album = htmlDecode(more.str("album") ?: str("album").orEmpty())
            .ifBlank { defaultAlbum.orEmpty() }

        val durationSeconds =
            (more.str("duration") ?: str("duration"))?.toLongOrNull() ?: 0L

        return Track(
            id = id,
            title = title,
            artist = artist,
            album = album,
            albumId = more.str("album_id") ?: str("albumid") ?: defaultAlbumId,
            durationMs = durationSeconds * 1000L,
            artworkUrl = upgradeArtwork(str("image")),
            year = str("year")?.toIntOrNull(),
            language = str("language"),
            has320 = (more.str("320kbps") ?: str("320kbps")).equals("true", ignoreCase = true)
        )
    }

    private fun upgradeArtwork(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return url
            .replace("-150x150.", "-500x500.")
            .replace("-50x50.", "-500x500.")
    }

    private fun JsonElement?.obj(name: String): JsonObject? =
        this?.takeIf { it.isJsonObject }?.asJsonObject?.get(name)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonElement?.array(name: String): JsonArray =
        this?.asObjectOrNull()?.get(name).asArray()

    private fun JsonElement?.str(name: String): String? {
        val value = (this as? JsonObject)?.get(name) ?: return null
        if (value.isJsonNull || !value.isJsonPrimitive) return null
        return value.asString.takeIf { it.isNotBlank() }
    }

    private fun JsonElement?.asArray(): JsonArray =
        this?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()

    private fun JsonElement?.asObjectOrNull(): JsonObject? =
        this?.takeIf { it.isJsonObject }?.asJsonObject

    private fun htmlDecode(value: String): String {
        if (value.isBlank()) return value
        var result = value
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
        result = NUMERIC_ENTITY.replace(result) { match ->
            match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: match.value
        }
        return result
    }

    private fun buildSearchTitle(value: String): String {
        val base = normalizeForMatch(value)
        val versions = extractVersionTags(value)
        if (versions.isEmpty()) return base
        val extra = versions.filterNot { base.contains(it) }
        return if (extra.isEmpty()) base else "$base ${extra.joinToString(" ")}"
    }

    private fun extractVersionTags(value: String): Set<String> {
        val normalized = value
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace('&', ' ')
            .lowercase(Locale.ROOT)
        val matched = LinkedHashSet<String>()
        if ("super slowed" in normalized) {
            matched += "super slowed"
        } else if ("slowed" in normalized) {
            matched += "slowed"
        }
        if ("sped up" in normalized || "nightcore" in normalized) matched += "sped up"
        if ("reverb" in normalized) matched += "reverb"
        if ("remix" in normalized) matched += "remix"
        if ("acoustic" in normalized || "unplugged" in normalized) matched += "acoustic"
        if ("instrumental" in normalized) matched += "instrumental"
        if ("karaoke" in normalized) matched += "karaoke"
        if ("lofi" in normalized || "lo-fi" in normalized) matched += "lofi"
        if ("extended" in normalized) matched += "extended"
        if (Regex("""\blive\b""").containsMatchIn(normalized)) matched += "live"
        if (Regex("""\b8d\b""").containsMatchIn(normalized)) matched += "8d"
        return matched
    }

    private fun normalizeForMatch(value: String): String =
        value
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace("'", "")
            .lowercase(Locale.ROOT)
            .replace(BRACKETED, " ")
            .replace(NON_WORD, " ")
            .replace("\\s+".toRegex(), " ")
            .trim()

    private fun normalizeArtist(value: String): String =
        value
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace("'", "")
            .lowercase(Locale.ROOT)
            .replace(BRACKETED, " ")
            .replace(NON_WORD, " ")
            .replace("\\s+".toRegex(), " ")
            .trim()

    private fun tokenOverlap(left: String, right: String): Double {
        val leftTokens = left.split(" ").filter { it.isNotBlank() }.toSet()
        val rightTokens = right.split(" ").filter { it.isNotBlank() }.toSet()
        if (leftTokens.isEmpty() || rightTokens.isEmpty()) return 0.0
        val shared = leftTokens.intersect(rightTokens).size
        return shared.toDouble() / maxOf(leftTokens.size, rightTokens.size)
    }

    private fun sharedArtistToken(left: String, right: String): Boolean {
        val ignored = setOf("the", "and", "feat", "ft", "featuring", "with", "vs", "of")
        val rawLeft = normalizeArtist(left).split(" ").filter { it.isNotBlank() && it !in ignored }
        val rawRight = normalizeArtist(right).split(" ").filter { it.isNotBlank() && it !in ignored }
        val leftTokens = rawLeft.filter { it.length > 2 }.ifEmpty { rawLeft }.toSet()
        val rightTokens = rawRight.filter { it.length > 2 }.ifEmpty { rawRight }.toSet()
        return leftTokens.intersect(rightTokens).isNotEmpty()
    }

    companion object {
        private const val TAG = "JioSaavnClient"
        private const val API_BASE = "https://www.jiosaavn.com/api.php"
        private val BITRATE_SUFFIX = Regex("""_(\d+)\.(mp4|m4a|mp3)$""", RegexOption.IGNORE_CASE)

        /**
         * Converts a short-lived signed `web.saavncdn.com` link from `song.generateAuthToken`
         * into the permanent unsigned `aac.saavncdn.com` object URL so caching and HEAD probes
         * continue to work cleanly.
         */
        internal fun toPermanentCdnUrl(authUrl: String): String? {
            val parsed = authUrl.toHttpUrlOrNull() ?: return null
            val host = parsed.host.lowercase(Locale.ROOT)
            if (host != "web.saavncdn.com" && host != "aac.saavncdn.com") return null
            return parsed.newBuilder()
                .scheme("https")
                .host("aac.saavncdn.com")
                .query(null)
                .fragment(null)
                .build()
                .toString()
        }

        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

        private val NUMERIC_ENTITY = Regex("""&#(\d+);""")
        private val BRACKETED = Regex("""[\(\[\{].*?[\)\]\}]""")
        private val DISTINCT_EDITION_TAGS = setOf(
            "super slowed", "slowed", "sped up", "remix", "instrumental", "karaoke", "8d"
        )
        // Unicode-aware: Gurmukhi, Devanagari, Tamil, Telugu and the rest must survive
        // normalization, otherwise every non-Latin title collapses to an empty string.
        private val NON_WORD = Regex("""[^\p{L}\p{N} ]""")

        val streamFormatCache = ConcurrentHashMap<String, ResolvedFormatMetadata>()

        fun getCachedFormat(songId: String): ResolvedFormatMetadata? = streamFormatCache[songId]
    }
}
