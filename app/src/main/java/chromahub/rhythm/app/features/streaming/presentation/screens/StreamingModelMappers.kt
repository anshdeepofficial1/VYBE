/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.presentation.screens
import chromahub.rhythm.app.util.resize

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import chromahub.rhythm.app.R
import chromahub.rhythm.app.features.streaming.domain.model.StreamingAlbum
import chromahub.rhythm.app.features.streaming.domain.model.StreamingArtist
import chromahub.rhythm.app.features.streaming.domain.model.StreamingPlaylist
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import chromahub.rhythm.app.shared.data.model.Album
import chromahub.rhythm.app.shared.data.model.Artist
import chromahub.rhythm.app.shared.data.model.Playlist
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.features.streaming.presentation.viewmodel.StreamingMusicViewModel

/**
 * Streaming → shared local-model mappers.
 *
 * These let the local Home/Library screens render streaming (Go-mode) content
 * through the exact same UI used for local content: streaming data is converted
 * to local model types and fed into the existing screens.
 */

private fun safeParseArtworkUri(uriString: String?): Uri? {
    if (uriString.isNullOrBlank()) return null
    val resized = uriString.resize(600, 600) ?: uriString
    return if (resized.startsWith("/") && !resized.startsWith("file:")) {
        Uri.fromFile(java.io.File(resized))
    } else {
        Uri.parse(resized)
    }
}

private fun String?.isRealMetadata(): Boolean {
    val value = this?.trim().orEmpty()
    return value.isNotEmpty() && value.lowercase() !in setOf(
        "unknown",
        "unknown artist",
        "unknown album",
        "various",
        "various artists",
        "downloaded track",
        "song",
        "video",
        "ep",
        "single",
        "album",
        "playlist",
        "artist",
        "podcast",
        "episode",
        "n/a",
        "null"
    )
}

private fun metadataKey(value: String): String = value
    .lowercase()
    .replace("&", " and ")
    .replace(Regex("[^a-z0-9]+"), " ")
    .trim()

data class StreamingMetadataIndex(
    val songsById: Map<String, StreamingSong>,
    val songsByTitleArtist: Map<String, StreamingSong>,
    val uniqueSongsByTitle: Map<String, StreamingSong>,
    val albumsById: Map<String, StreamingAlbum>,
    val albumsByTitle: Map<String, StreamingAlbum>
)

fun buildStreamingMetadataIndex(
    songs: List<StreamingSong>,
    albums: List<StreamingAlbum>
): StreamingMetadataIndex {
    fun richness(song: StreamingSong): Int {
        val fieldCount = listOf(
            song.artist.takeIf { it.isRealMetadata() },
            song.album.takeIf { it.isRealMetadata() },
            song.albumId,
            song.artworkUri,
            song.albumArtist,
            song.genre,
            song.codec
        ).count { !it.isNullOrBlank() }
        val localFileBonus = if (song.streamingUrl?.startsWith("file:", ignoreCase = true) == true) 2 else 0
        val localArtworkBonus = if (song.artworkUri?.startsWith("file:", ignoreCase = true) == true) 1 else 0
        return fieldCount + localFileBonus + localArtworkBonus
    }

    val allSongs = (songs + albums.flatMap { it.tracks })
        .groupBy { it.id }
        .mapValues { (_, matches) -> matches.maxByOrNull(::richness)!! }
        .values
        .toList()
    val titleGroups = allSongs.groupBy { metadataKey(it.title) }
    return StreamingMetadataIndex(
        songsById = allSongs.associateBy { it.id },
        songsByTitleArtist = allSongs.associateBy {
            "${metadataKey(it.title)}|${metadataKey(it.artist)}"
        },
        uniqueSongsByTitle = titleGroups.mapNotNull { (title, matches) ->
            matches.singleOrNull()?.let { title to it }
        }.toMap(),
        albumsById = albums.filter { it.id.isNotBlank() }.associateBy { it.id },
        albumsByTitle = albums.filter { it.title.isRealMetadata() }
            .associateBy { metadataKey(it.title) }
    )
}

fun StreamingSong.enrichMetadata(index: StreamingMetadataIndex): StreamingSong {
    val exact = index.songsById[id]
    val named = index.songsByTitleArtist["${metadataKey(title)}|${metadataKey(artist)}"]
        ?: index.uniqueSongsByTitle[metadataKey(title)]
    val source = exact ?: named
    val resolvedAlbumId = albumId?.takeIf { it.isNotBlank() } ?: source?.albumId
    val resolvedAlbumName = album.takeIf { it.isRealMetadata() }
        ?: source?.album?.takeIf { it.isRealMetadata() }
    val albumMatch = resolvedAlbumId?.let(index.albumsById::get)
        ?: resolvedAlbumName?.let { index.albumsByTitle[metadataKey(it)] }

    return copy(
        artist = artist.takeIf { it.isRealMetadata() }
            ?: source?.artist?.takeIf { it.isRealMetadata() }
            ?: albumMatch?.artist.orEmpty(),
        album = resolvedAlbumName ?: albumMatch?.title.orEmpty(),
        albumId = resolvedAlbumId ?: albumMatch?.id,
        albumArtist = albumArtist?.takeIf { it.isRealMetadata() }
            ?: source?.albumArtist?.takeIf { it.isRealMetadata() }
            ?: albumMatch?.artist,
        artworkUri = artworkUri?.takeIf { it.isNotBlank() }
            ?: source?.artworkUri?.takeIf { it.isNotBlank() }
            ?: albumMatch?.artworkUri,
        trackNumber = trackNumber ?: source?.trackNumber,
        year = year ?: source?.year ?: albumMatch?.year,
        genre = genre?.takeIf { it.isNotBlank() } ?: source?.genre,
        bitrate = bitrate ?: source?.bitrate,
        sampleRate = sampleRate ?: source?.sampleRate,
        channels = channels ?: source?.channels,
        codec = codec?.takeIf { it.isNotBlank() } ?: source?.codec,
        artistNames = artistNames.ifEmpty { source?.artistNames.orEmpty() }
    )
}

fun Song.enrichMetadata(index: StreamingMetadataIndex): Song {
    val source = index.songsById[id]
        ?: index.songsByTitleArtist["${metadataKey(title)}|${metadataKey(artist)}"]
        ?: index.uniqueSongsByTitle[metadataKey(title)]
        ?: return copy(
            artist = artist.takeIf { it.isRealMetadata() }.orEmpty(),
            album = album.takeIf { it.isRealMetadata() }.orEmpty()
        )
    val enriched = source.enrichMetadata(index).toLibrarySong()
    return copy(
        artist = enriched.artist.ifBlank { artist.takeIf { it.isRealMetadata() }.orEmpty() },
        album = enriched.album.ifBlank { album.takeIf { it.isRealMetadata() }.orEmpty() },
        albumId = enriched.albumId.ifBlank { albumId },
        duration = duration.takeIf { it > 0L } ?: enriched.duration,
        artworkUri = enriched.artworkUri ?: artworkUri,
        albumArtist = enriched.albumArtist ?: albumArtist,
        trackNumber = enriched.trackNumber.takeIf { it > 0 } ?: trackNumber,
        year = enriched.year.takeIf { it > 0 } ?: year,
        genre = enriched.genre ?: genre,
        bitrate = enriched.bitrate ?: bitrate,
        sampleRate = enriched.sampleRate ?: sampleRate,
        channels = enriched.channels ?: channels,
        codec = enriched.codec ?: codec,
        artistNames = enriched.artistNames.ifEmpty { artistNames }
    )
}

fun StreamingSong.toLibrarySong(): Song {
    val playbackUri = when {
        streamingUrl?.startsWith("file:", ignoreCase = true) == true ||
            streamingUrl?.startsWith("content:", ignoreCase = true) == true -> streamingUrl.toUri()
        else -> ("streaming://track/$id").toUri()
    }

    return Song(
        id = id,
        title = title,
        artist = artist.takeIf { it.isRealMetadata() }.orEmpty(),
        album = album.takeIf { it.isRealMetadata() }.orEmpty(),
        albumId = albumId.orEmpty().takeIf { it.isNotBlank() }
            ?: album.takeIf { it.isRealMetadata() }?.let { "${sourceType.name}:${artist.lowercase()}:${it.lowercase()}" }.orEmpty(),
        duration = duration,
        uri = playbackUri,
        artworkUri = safeParseArtworkUri(artworkUri),
        albumArtist = albumArtist,
        trackNumber = trackNumber ?: 0,
        year = year ?: 0,
        genre = genre,
        bitrate = bitrate,
        sampleRate = sampleRate,
        channels = channels,
        codec = codec,
        artistNames = artistNames
    )
}

fun StreamingPlaylist.toLibraryPlaylist(
    context: Context,
    customArtworkUri: String? = null
): Playlist {
    val loadedTracks = getTracks()
    val displaySongs = if (loadedTracks.isNotEmpty()) {
        loadedTracks.map { it.toLibrarySong() }
    } else if (songCount > 0) {
        // Generate placeholder songs so the count displays correctly in the UI
        (1..songCount).map { i ->
            Song(
                id = "${id}_placeholder_$i",
                title = context.getString(R.string.streaming_placeholder_track_format, i),
                artist = "",
                album = name,
                duration = 0L,
                uri = ("streaming://playlist/$id/track/$i").toUri()
            )
        }
    } else {
        emptyList()
    }
    return Playlist(
        id = id,
        name = name,
        songs = displaySongs,
        dateCreated = externalId?.hashCode()?.toLong() ?: id.hashCode().toLong(),
        dateModified = snapshotId?.hashCode()?.toLong() ?: songCount.toLong(),
        artworkUri = safeParseArtworkUri(customArtworkUri?.takeIf { it.isNotBlank() } ?: artworkUri)
    )
}

fun StreamingAlbum.toLibraryAlbum(librarySongs: List<Song>): Album {
    val fromStreaming = tracks.map { it.toLibrarySong() }
    val fromLibrary = if (librarySongs.isNotEmpty()) {
        librarySongs.filter {
            (id.isNotBlank() && it.albumId == id) ||
            (title.isNotBlank() && it.album.equals(title, ignoreCase = true) &&
                (artist.isBlank() || it.artist.contains(artist, ignoreCase = true) || artist.contains(it.artist, ignoreCase = true)))
        }
    } else {
        emptyList()
    }
    val matchingSongs = (fromStreaming + fromLibrary).distinctBy { it.id }

    val cachedTrackCount = StreamingMusicViewModel.albumTrackCountCache[id]
        ?: if (title.isNotBlank()) StreamingMusicViewModel.albumTrackCountCache[title.lowercase().trim()] else null

    val displayedSongCount = maxOf(
        cachedTrackCount ?: 0,
        songCount,
        matchingSongs.size
    )

    return Album(
        id = id,
        title = title,
        artist = artist,
        artworkUri = safeParseArtworkUri(artworkUri)
            ?: matchingSongs.firstNotNullOfOrNull { it.artworkUri },
        year = year ?: 0,
        songs = matchingSongs,
        numberOfSongs = displayedSongCount
    )
}

fun StreamingArtist.toLibraryArtist(
    librarySongs: List<Song>,
    libraryAlbums: List<Album>,
    separatorEnabled: Boolean,
    separatorDelimiters: String
): Artist {
    val matchingSongs = if (librarySongs.isNotEmpty()) {
        librarySongs.filter { song ->
            song.artist.equals(name, ignoreCase = true) ||
                chromahub.rhythm.app.util.ArtistSeparator.splitArtistNames(
                    song.artist,
                    delimiters = separatorDelimiters,
                    enabled = separatorEnabled
                ).any { splitName -> splitName.equals(name, ignoreCase = true) }
        }
    } else {
        getTopTracks().map { it.toLibrarySong() }
    }

    val matchingAlbums = if (libraryAlbums.isNotEmpty()) {
        libraryAlbums.filter { it.artist.equals(name, ignoreCase = true) }
    } else {
        getAlbumsList().map { it.toLibraryAlbum(matchingSongs) }
    }

    return Artist(
        id = id,
        name = name,
        artworkUri = safeParseArtworkUri(artworkUri)
            ?: matchingSongs.firstNotNullOfOrNull { it.artworkUri }
            ?: matchingAlbums.firstNotNullOfOrNull { it.artworkUri },
        albums = matchingAlbums,
        songs = matchingSongs,
        numberOfAlbums = if (albumCount > 0) albumCount else matchingAlbums.size,
        numberOfTracks = if (songCount > 0) songCount else matchingSongs.size
    )
}
