/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

sealed interface ParsedMusicLink {
    data class Track(
        val songId: String,
        val title: String = "Shared Track",
        val artist: String = "Artist",
        val album: String = "",
        val durationMs: Long = 0L,
        val artworkUrl: String? = null
    ) : ParsedMusicLink

    data class Playlist(
        val playlistId: String
    ) : ParsedMusicLink

    data class SearchQuery(
        val query: String,
        val autoPlayFirst: Boolean = true
    ) : ParsedMusicLink
}

object ExternalMusicIntentParser {
    private val URL_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)

    fun parseUrl(rawUrl: String?): ParsedMusicLink? {
        if (rawUrl.isNullOrBlank()) return null
        val trimmed = rawUrl.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: ""
        val rawPath = uri.rawPath.orEmpty()
        val pathSegments = rawPath.split('/').filter { it.isNotBlank() }.map { decodeSegment(it) }
        val queryParams = parseQueryParams(uri.rawQuery)

        if (scheme == "vybe") {
            return when {
                host == "song" || host == "track" -> {
                    val songId = pathSegments.lastOrNull()?.takeIf { it.isNotBlank() } ?: return null
                    buildAppTrack(songId, queryParams)
                }
                host == "playlist" -> {
                    val playlistId = pathSegments.lastOrNull()?.takeIf { it.isNotBlank() } ?: return null
                    ParsedMusicLink.Playlist(playlistId)
                }
                rawPath.startsWith("/song/") || rawPath.startsWith("/track/") -> {
                    val songId = pathSegments.lastOrNull()?.takeIf { it.isNotBlank() } ?: return null
                    buildAppTrack(songId, queryParams)
                }
                rawPath.startsWith("/playlist/") -> {
                    val playlistId = pathSegments.lastOrNull()?.takeIf { it.isNotBlank() } ?: return null
                    ParsedMusicLink.Playlist(playlistId)
                }
                else -> null
            }
        }

        if (scheme != "http" && scheme != "https") return null

        val isVybeHost = host == "vybetune.vercel.app" || host == "vybe.app"
        if (isVybeHost) {
            return when {
                rawPath.startsWith("/song/") || rawPath.startsWith("/track/") -> {
                    val songId = pathSegments.lastOrNull()?.takeIf { it.isNotBlank() } ?: return null
                    buildAppTrack(songId, queryParams)
                }
                rawPath.startsWith("/playlist/") -> {
                    val playlistId = pathSegments.lastOrNull()?.takeIf { it.isNotBlank() } ?: return null
                    ParsedMusicLink.Playlist(playlistId)
                }
                else -> null
            }
        }

        val isSpotifyHost = host == "open.spotify.com" ||
            host == "spotify.link" ||
            host == "spoti.fi" ||
            host == "spotify.app.link"
        if (isSpotifyHost) {
            return ParsedMusicLink.SearchQuery(
                query = trimmed,
                autoPlayFirst = rawPath.contains("/track/")
            )
        }

        val isYouTubeHost = host == "music.youtube.com" ||
            host == "youtube.com" ||
            host == "m.youtube.com" ||
            host == "youtu.be"
        if (!isYouTubeHost) return null

        val videoId = when {
            host == "youtu.be" -> pathSegments.firstOrNull()?.takeIf { it.isNotBlank() }
            !queryParams["v"].isNullOrBlank() -> queryParams["v"]
            rawPath.startsWith("/shorts/") || rawPath.startsWith("/live/") || rawPath.startsWith("/embed/") -> {
                pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() }
            }
            else -> null
        }

        if (!videoId.isNullOrBlank()) {
            val encodedId = if (videoId.contains("::")) videoId else "youtube_music::$videoId"
            return ParsedMusicLink.Track(
                songId = encodedId,
                title = queryParams["title"]?.takeIf { it.isNotBlank() } ?: "",
                artist = queryParams["artist"]?.takeIf { it.isNotBlank() } ?: "",
                album = queryParams["album"].orEmpty(),
                durationMs = queryParams["duration"]?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                artworkUrl = queryParams["art"]?.takeIf { it.isNotBlank() }
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            )
        }

        val listId = queryParams["list"]?.takeIf { it.isNotBlank() }
        if (listId != null && (rawPath.startsWith("/playlist") || rawPath.startsWith("/watch") || host == "music.youtube.com")) {
            val encodedPlaylistId = if (listId.contains("::")) listId else "youtube_music::playlist::$listId"
            return ParsedMusicLink.Playlist(encodedPlaylistId)
        }

        return null
    }

    fun parseSharedText(sharedText: String?): ParsedMusicLink? {
        if (sharedText.isNullOrBlank()) return null
        val urlMatch = URL_REGEX.find(sharedText)?.value?.trimEnd('.', ',', ')', ']', '"', '\'')
        if (!urlMatch.isNullOrBlank()) {
            parseUrl(urlMatch)?.let { return it }
        }
        val cleaned = URL_REGEX.replace(sharedText, " ").replace(Regex("\\s+"), " ").trim()
        return cleaned.takeIf { it.length >= 2 }?.let {
            ParsedMusicLink.SearchQuery(query = it, autoPlayFirst = false)
        }
    }

    private fun buildAppTrack(songId: String, queryParams: Map<String, String>): ParsedMusicLink.Track {
        return ParsedMusicLink.Track(
            songId = songId,
            title = queryParams["title"]?.takeIf { it.isNotBlank() } ?: "Shared Track",
            artist = queryParams["artist"]?.takeIf { it.isNotBlank() } ?: "Artist",
            album = queryParams["album"].orEmpty(),
            durationMs = queryParams["duration"]?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
            artworkUrl = queryParams["art"]?.takeIf { it.isNotBlank() }
                ?: "https://i.ytimg.com/vi/${songId.substringAfter("::")}/hqdefault.jpg"
        )
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            val key = decodeSegment(if (idx >= 0) pair.substring(0, idx) else pair)
            val value = decodeSegment(if (idx >= 0) pair.substring(idx + 1) else "")
            if (key.isNotBlank()) map[key] = value
        }
        return map
    }

    private fun decodeSegment(raw: String): String {
        return runCatching {
            URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
        }.getOrDefault(raw)
    }
}
