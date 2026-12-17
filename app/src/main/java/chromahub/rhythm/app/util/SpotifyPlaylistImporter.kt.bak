/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.content.Context
import android.net.Uri
import android.util.Log
import chromahub.rhythm.app.core.domain.model.SourceType
import chromahub.rhythm.app.features.streaming.data.provider.StreamingPlaybackMetadata
import chromahub.rhythm.app.features.streaming.data.provider.YouTubeMusicClient
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import chromahub.rhythm.app.shared.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * High-performance anonymous Spotify playlist importer.
 * Supports open.spotify.com URLs, spotify:playlist: URIs, and shortened links (spotify.link / spoti.fi).
 * Fetches name, owner/username, cover artwork, and tracks via Spotify's public embed/oEmbed data
 * cleanly without requiring API developer keys or user login.
 */
object SpotifyPlaylistImporter {
    private const val TAG = "SpotifyImporter"
    private const val CHROME_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    data class SpotifyTrackInfo(
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val artworkUrl: String?,
        val isrc: String?
    )

    data class SpotifyPlaylistDetails(
        val id: String,
        val name: String,
        val description: String,
        val ownerName: String,
        val artworkUrl: String?,
        val tracks: List<SpotifyTrackInfo>
    )

    data class ResolvedImportResult(
        val songs: List<Song>,
        val streamingSongs: List<StreamingSong>
    )

    /**
     * Extracts Spotify playlist ID from URL, short link, or URI.
     */
    fun extractPlaylistId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return null

        val uriMatcher = Pattern.compile("spotify:playlist:([a-zA-Z0-9]+)").matcher(trimmed)
        if (uriMatcher.find()) return uriMatcher.group(1)

        val urlMatcher = Pattern.compile("open\\.spotify\\.com(?:/intl-[a-z-]+)?/playlist/([a-zA-Z0-9]+)").matcher(trimmed)
        if (urlMatcher.find()) return urlMatcher.group(1)

        if (trimmed.matches(Regex("^[a-zA-Z0-9]{15,30}$"))) {
            return trimmed
        }

        return null
    }

    /**
     * Resolves shortened Spotify links (spotify.link, spoti.fi, spotify.app.link) to a playlist ID.
     */
    suspend fun resolvePlaylistIdFromInput(input: String): String? = withContext(Dispatchers.IO) {
        extractPlaylistId(input)?.let { return@withContext it }
        val trimmed = input.trim()
        val urlMatch = Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(trimmed)?.value ?: return@withContext null
        extractPlaylistId(urlMatch)?.let { return@withContext it }

        if (urlMatch.contains("spotify.link", ignoreCase = true) ||
            urlMatch.contains("spoti.fi", ignoreCase = true) ||
            urlMatch.contains("spotify.app.link", ignoreCase = true)
        ) {
            runCatching {
                val request = Request.Builder()
                    .url(urlMatch)
                    .header("User-Agent", CHROME_USER_AGENT)
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    extractPlaylistId(finalUrl)
                }
            }.getOrNull()?.let { return@withContext it }
        }
        null
    }

    /**
     * Fetches Spotify playlist details (title, owner username, artwork, and tracks).
     * Combines Web API (when gateway token is allowed) with tokenless Embed JSON & oEmbed/OG scrape.
     */
    suspend fun fetchPlaylist(playlistId: String): Result<SpotifyPlaylistDetails> = withContext(Dispatchers.IO) {
        runCatching {
            val apiDetails = runCatching { fetchViaWebApi(playlistId) }.getOrNull()
            val embedDetails = if (apiDetails == null || apiDetails.tracks.isEmpty() || apiDetails.ownerName.isBlank()) {
                runCatching { fetchViaEmbedPage(playlistId) }.getOrNull()
            } else null

            val oEmbed = if ((apiDetails?.ownerName.isNullOrBlank() && embedDetails?.ownerName.isNullOrBlank()) ||
                (apiDetails?.artworkUrl.isNullOrBlank() && embedDetails?.artworkUrl.isNullOrBlank())
            ) {
                runCatching { fetchViaOEmbed(playlistId) }.getOrNull()
            } else null

            val tracks = when {
                apiDetails != null && apiDetails.tracks.isNotEmpty() -> apiDetails.tracks
                embedDetails != null && embedDetails.tracks.isNotEmpty() -> embedDetails.tracks
                else -> emptyList()
            }

            if (tracks.isEmpty()) {
                throw IllegalStateException("Could not load public Spotify playlist tracks. Make sure the playlist is Public.")
            }

            val finalName = apiDetails?.name?.takeIf { it.isNotBlank() && it != "Imported Spotify Playlist" }
                ?: embedDetails?.name?.takeIf { it.isNotBlank() }
                ?: oEmbed?.first?.takeIf { it.isNotBlank() }
                ?: "Spotify Playlist"

            val finalOwner = apiDetails?.ownerName?.takeIf { it.isNotBlank() }
                ?: embedDetails?.ownerName?.takeIf { it.isNotBlank() }
                ?: oEmbed?.second?.takeIf { it.isNotBlank() }
                ?: ""

            val finalArtwork = apiDetails?.artworkUrl?.takeIf { it.isNotBlank() }
                ?: embedDetails?.artworkUrl?.takeIf { it.isNotBlank() }
                ?: oEmbed?.third?.takeIf { it.isNotBlank() }
                ?: tracks.firstOrNull { !it.artworkUrl.isNullOrBlank() }?.artworkUrl

            val finalDescription = apiDetails?.description?.takeIf { it.isNotBlank() }
                ?: embedDetails?.description?.takeIf { it.isNotBlank() }
                ?: ""

            SpotifyPlaylistDetails(
                id = playlistId,
                name = finalName,
                description = finalDescription,
                ownerName = finalOwner,
                artworkUrl = finalArtwork,
                tracks = tracks
            )
        }
    }

    private fun fetchViaWebApi(playlistId: String): SpotifyPlaylistDetails {
        val tokenRequest = Request.Builder()
            .url("https://open.spotify.com/get_access_token?reason=transport&productType=web_player")
            .header("User-Agent", CHROME_USER_AGENT)
            .header("Accept", "application/json")
            .build()

        val accessToken = httpClient.newCall(tokenRequest).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful || body.isBlank()) {
                throw IllegalStateException("Gateway token unavailable")
            }
            JSONObject(body).optString("accessToken").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Empty gateway token")
        }

        var nextUrl: String? =
            "https://api.spotify.com/v1/playlists/$playlistId?fields=name,description,owner(display_name,id),images,tracks.items(track(name,artists(name),duration_ms,album(name,images),external_ids(isrc))),tracks.next"
        var playlistName = "Imported Spotify Playlist"
        var playlistDesc = ""
        var ownerName = ""
        var playlistArtwork: String? = null
        val tracks = mutableListOf<SpotifyTrackInfo>()

        while (!nextUrl.isNullOrBlank() && tracks.size < 500) {
            val apiRequest = Request.Builder()
                .url(nextUrl!!)
                .header("Authorization", "Bearer $accessToken")
                .header("User-Agent", CHROME_USER_AGENT)
                .build()

            httpClient.newCall(apiRequest).execute().use { apiResponse ->
                val apiBody = apiResponse.body?.string().orEmpty()
                if (!apiResponse.isSuccessful || apiBody.isBlank()) {
                    nextUrl = null
                    return@use
                }

                val playlistObj = JSONObject(apiBody)
                if (playlistObj.has("name")) {
                    playlistName = playlistObj.optString("name", playlistName)
                    playlistDesc = playlistObj.optString("description", "")
                    val ownerObj = playlistObj.optJSONObject("owner")
                    ownerName = ownerObj?.optString("display_name")?.takeIf { it.isNotBlank() }
                        ?: ownerObj?.optString("id").orEmpty()
                    val imagesArr = playlistObj.optJSONArray("images")
                    if (imagesArr != null && imagesArr.length() > 0) {
                        playlistArtwork = imagesArr.optJSONObject(0)?.optString("url")
                    }
                }

                val tracksContainer = playlistObj.optJSONObject("tracks") ?: playlistObj
                val itemsArr = tracksContainer.optJSONArray("items")
                if (itemsArr != null) {
                    for (i in 0 until itemsArr.length()) {
                        val item = itemsArr.optJSONObject(i) ?: continue
                        val track = item.optJSONObject("track") ?: item
                        val title = track.optString("name").trim()
                        if (title.isBlank()) continue

                        val artistsArr = track.optJSONArray("artists")
                        val artistList = mutableListOf<String>()
                        if (artistsArr != null) {
                            for (j in 0 until artistsArr.length()) {
                                val artName = artistsArr.optJSONObject(j)?.optString("name")
                                if (!artName.isNullOrBlank()) artistList.add(artName)
                            }
                        }
                        val artist = artistList.joinToString(", ").ifBlank { "Unknown Artist" }

                        val albumObj = track.optJSONObject("album")
                        val albumName = albumObj?.optString("name") ?: ""
                        val albumImages = albumObj?.optJSONArray("images")
                        val trackCover = if (albumImages != null && albumImages.length() > 0) {
                            albumImages.optJSONObject(0)?.optString("url")
                        } else null

                        tracks.add(
                            SpotifyTrackInfo(
                                title = title,
                                artist = artist,
                                album = albumName,
                                durationMs = track.optLong("duration_ms", 0L),
                                artworkUrl = trackCover ?: playlistArtwork,
                                isrc = track.optJSONObject("external_ids")?.optString("isrc")
                            )
                        )
                    }
                }

                nextUrl = tracksContainer.optString("next").takeIf { it.isNotBlank() && it != "null" }
            }
        }

        return SpotifyPlaylistDetails(
            id = playlistId,
            name = playlistName,
            description = playlistDesc,
            ownerName = ownerName,
            artworkUrl = playlistArtwork,
            tracks = tracks
        )
    }

    private fun fetchViaEmbedPage(playlistId: String): SpotifyPlaylistDetails {
        val request = Request.Builder()
            .url("https://open.spotify.com/embed/playlist/$playlistId")
            .header("User-Agent", CHROME_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()

        val html = httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Spotify returned HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }

        val nextDataMatch = Regex(
            "<script[^>]*id=[\"']__NEXT_DATA__[\"'][^>]*>(.*?)</script>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        ).find(html) ?: throw IllegalStateException("Playlist metadata not found on page")

        val root = JSONObject(nextDataMatch.groupValues[1])
        val entity = root.optJSONObject("props")
            ?.optJSONObject("pageProps")
            ?.optJSONObject("state")
            ?.optJSONObject("data")
            ?.optJSONObject("entity")
            ?: throw IllegalStateException("Missing Spotify playlist entity")

        val playlistName = entity.optString("name")
            .ifBlank { entity.optString("title", "Spotify Playlist") }
        val ownerName = entity.optString("subtitle")
            .trim()
            .takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            .orEmpty()
            .removePrefix("Playlist by ")
            .removePrefix("By ")
            .trim()

        val coverSources: JSONArray? = entity.optJSONObject("coverArt")?.optJSONArray("sources")
            ?: entity.optJSONObject("visualIdentity")
                ?.optJSONObject("image")
                ?.optJSONObject("data")
                ?.optJSONArray("sources")
        var artworkUrl: String? = null
        if (coverSources != null && coverSources.length() > 0) {
            var bestSize = -1
            for (i in 0 until coverSources.length()) {
                val src = coverSources.optJSONObject(i) ?: continue
                val url = src.optString("url").takeIf { it.isNotBlank() } ?: continue
                val w = src.optInt("width", src.optInt("maxWidth", 0))
                if (artworkUrl == null || w >= bestSize) {
                    bestSize = w
                    artworkUrl = url
                }
            }
        }

        val tracks = mutableListOf<SpotifyTrackInfo>()
        val trackList = entity.optJSONArray("trackList") ?: JSONArray()
        for (i in 0 until trackList.length()) {
            val t = trackList.optJSONObject(i) ?: continue
            val title = t.optString("title").trim()
            if (title.isBlank()) continue
            val artist = t.optString("subtitle")
                .replace('\u00A0', ' ')
                .trim()
                .ifBlank { "Unknown Artist" }
            val duration = t.optLong("duration", 0L)
            tracks.add(
                SpotifyTrackInfo(
                    title = title,
                    artist = artist,
                    album = "",
                    durationMs = duration,
                    artworkUrl = artworkUrl,
                    isrc = null
                )
            )
        }

        return SpotifyPlaylistDetails(
            id = playlistId,
            name = playlistName,
            description = "",
            ownerName = ownerName,
            artworkUrl = artworkUrl,
            tracks = tracks
        )
    }

    private fun fetchViaOEmbed(playlistId: String): Triple<String, String, String?>? {
        val request = Request.Builder()
            .url("https://open.spotify.com/oembed?url=https://open.spotify.com/playlist/$playlistId")
            .header("User-Agent", CHROME_USER_AGENT)
            .build()
        return httpClient.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful || body.isBlank()) return@use null
            val json = JSONObject(body)
            val title = json.optString("title", "")
            val author = json.optString("author_name", "")
            val thumb = json.optString("thumbnail_url", "").takeIf { it.isNotBlank() }
            Triple(title, author, thumb)
        }
    }

    /**
     * Resolves Spotify tracks to streamable Songs & StreamingSongs concurrently in batches.
     */
    suspend fun resolveTracks(
        spotifyTracks: List<SpotifyTrackInfo>,
        ytmClient: YouTubeMusicClient,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): ResolvedImportResult = withContext(Dispatchers.IO) {
        val total = spotifyTracks.size
        val semaphore = Semaphore(5)
        val completed = java.util.concurrent.atomic.AtomicInteger(0)

        val pairs = coroutineScope {
            spotifyTracks.mapIndexed { index, track ->
                async {
                    semaphore.withPermit {
                        val result = resolveSingleTrack(index, track, ytmClient)
                        val doneCount = completed.incrementAndGet()
                        onProgress(doneCount, total)
                        result
                    }
                }
            }.awaitAll()
        }

        ResolvedImportResult(
            songs = pairs.map { it.first },
            streamingSongs = pairs.map { it.second }
        )
    }

    private suspend fun resolveSingleTrack(
        index: Int,
        track: SpotifyTrackInfo,
        ytmClient: YouTubeMusicClient
    ): Pair<Song, StreamingSong> {
        val query = "${track.title} ${track.artist}".trim()
        val match = runCatching {
            ytmClient.searchSongs(query, limit = 3).getOrNull()?.firstOrNull()
        }.getOrNull()

        val songId = if (match != null) {
            "YOUTUBE_MUSIC::${match.providerId}"
        } else {
            "spotify_${index}_${track.title.hashCode()}"
        }
        val title = match?.title?.takeIf { it.isNotBlank() } ?: track.title
        val artist = track.artist.takeIf { it.isNotBlank() } ?: match?.artist.orEmpty()
        val album = track.album.takeIf { it.isNotBlank() } ?: match?.album.orEmpty()
        val duration = match?.durationMs?.takeIf { it > 0L } ?: track.durationMs
        val art = track.artworkUrl?.takeIf { it.isNotBlank() } ?: match?.artworkUrl

        StreamingPlaybackMetadata.remember(
            songId = songId,
            title = title,
            artist = artist,
            durationMs = duration
        )

        val localSong = Song(
            id = songId,
            title = title,
            artist = artist,
            album = album,
            duration = duration,
            uri = Uri.parse("streaming://track/$songId"),
            artworkUri = art?.let(Uri::parse),
            albumArtist = artist
        )
        val streamingSong = StreamingSong(
            id = songId,
            title = title,
            artist = artist,
            album = album,
            duration = duration,
            artworkUri = art,
            sourceType = SourceType.YOUTUBE_MUSIC,
            streamingUrl = null,
            previewUrl = null,
            isPlayable = match != null,
            externalId = match?.providerId,
            albumArtist = artist
        )
        return localSong to streamingSong
    }

    /**
     * Legacy compatibility helper returning resolved local Song objects.
     */
    suspend fun resolveToSongs(
        context: Context,
        spotifyTracks: List<SpotifyTrackInfo>,
        ytmClient: YouTubeMusicClient,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): List<Song> = resolveTracks(spotifyTracks, ytmClient, onProgress).songs
}
