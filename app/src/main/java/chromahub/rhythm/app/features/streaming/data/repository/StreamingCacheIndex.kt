/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.data.repository

import android.content.Context
import android.util.Log
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap

/**
 * Persistent index of songs whose audio has already been fetched at least once.
 *
 * The audio bytes themselves live in ExoPlayer's [chromahub.rhythm.app.infrastructure.service.player.AudioCacheManager]
 * LRU. That cache is keyed by URL, so it cannot answer "which songs are cached?". This index keeps
 * the matching metadata so the UI can show a real Cached songs list and so a second play starts
 * from the local copy instead of the network.
 */
class StreamingCacheIndex(private val context: Context) {

    data class Entry(
        val song: StreamingSong,
        val cachedAt: Long
    )

    private val indexFile = File(context.filesDir, FILE_NAME)
    private val entries = ConcurrentHashMap<String, Entry>()
    private val mutex = Any()

    private val _songs = MutableStateFlow<List<StreamingSong>>(emptyList())
    val songs: StateFlow<List<StreamingSong>> = _songs.asStateFlow()

    init {
        load()
    }

    val size: Int
        get() = entries.size

    fun record(song: StreamingSong) {
        if (song.id.isBlank()) return
        val merged = mergeSongEntry(incoming = song, previous = entries[song.id]?.song)
        entries[song.id] = Entry(song = merged, cachedAt = System.currentTimeMillis())
        trim()
        publish()
        persist()
    }

    fun remove(songId: String) {
        if (entries.remove(songId) != null) {
            publish()
            persist()
        }
    }

    fun clear() {
        entries.clear()
        publish()
        persist()
    }

    fun isIndexed(songId: String): Boolean = entries.containsKey(songId)

    fun song(songId: String): StreamingSong? = entries[songId]?.song

    private fun trim() {
        if (entries.size <= MAX_ENTRIES) return
        entries.values
            .sortedByDescending { it.cachedAt }
            .drop(MAX_ENTRIES)
            .forEach { entries.remove(it.song.id) }
    }

    private fun publish() {
        _songs.value = entries.values
            .sortedByDescending { it.cachedAt }
            .map { it.song }
    }

    private fun load() {
        try {
            if (!indexFile.exists() || indexFile.length() == 0L) return
            val stored = indexFile.bufferedReader(Charsets.UTF_8).use { reader ->
                CatalogCacheCodec.readCacheIndexEntries(reader)
            }
            stored.forEach { entry -> entries[entry.song.id] = entry }
            publish()
        } catch (e: Exception) {
            Log.w(TAG, "Could not read cache index", e)
        }
    }

    private fun persist() {
        // Writing the whole index is cheap: it holds metadata only, never audio.
        synchronized(mutex) {
            try {
                val snapshot = entries.values.toList()
                val tmpFile = File(indexFile.parentFile, "$FILE_NAME.tmp")
                FileOutputStream(tmpFile).use { fos ->
                    val writer = OutputStreamWriter(fos, Charsets.UTF_8).buffered()
                    CatalogCacheCodec.writeCacheIndexEntries(writer, snapshot)
                    writer.flush()
                    fos.flush()
                    fos.fd.sync()
                }
                if (!tmpFile.renameTo(indexFile)) {
                    tmpFile.copyTo(indexFile, overwrite = true)
                    tmpFile.delete()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not write cache index", e)
            }
        }
    }

    companion object {
        private const val TAG = "StreamingCacheIndex"
        private const val FILE_NAME = "streaming_cache_index.json"
        private const val MAX_ENTRIES = 1000

        private fun fallbackYoutubeArtwork(songId: String): String? {
            if (!songId.startsWith("YOUTUBE_MUSIC::", ignoreCase = true)) return null
            val videoId = songId.substringAfter("::").trim()
            return videoId.takeIf { it.isNotBlank() }?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
        }

        internal fun mergeSongEntry(incoming: StreamingSong, previous: StreamingSong?): StreamingSong {
            val incomingArtist = incoming.artist.takeIf {
                chromahub.rhythm.app.features.streaming.data.provider.LosslessTrackMatcher.isMeaningfulArtist(it)
            }
            val prevArtist = previous?.artist?.takeIf {
                chromahub.rhythm.app.features.streaming.data.provider.LosslessTrackMatcher.isMeaningfulArtist(it)
            }
            val mergedArtistNames = incoming.artistNames
                .filter {
                    chromahub.rhythm.app.features.streaming.data.provider.LosslessTrackMatcher.isMeaningfulArtist(it)
                }
                .ifEmpty {
                    previous?.artistNames.orEmpty().filter {
                        chromahub.rhythm.app.features.streaming.data.provider.LosslessTrackMatcher.isMeaningfulArtist(it)
                    }
                }
            return incoming.copy(
                title = incoming.title.ifBlank { previous?.title.orEmpty() },
                artist = incomingArtist ?: prevArtist ?: "",
                album = incoming.album.ifBlank { previous?.album.orEmpty() },
                albumId = incoming.albumId?.takeIf { it.isNotBlank() } ?: previous?.albumId,
                albumArtist = incoming.albumArtist?.takeIf {
                    chromahub.rhythm.app.features.streaming.data.provider.LosslessTrackMatcher.isMeaningfulArtist(it)
                } ?: previous?.albumArtist?.takeIf {
                    chromahub.rhythm.app.features.streaming.data.provider.LosslessTrackMatcher.isMeaningfulArtist(it)
                },
                duration = incoming.duration.takeIf { it > 0L } ?: previous?.duration ?: 0L,
                artworkUri = incoming.artworkUri?.takeIf { it.isNotBlank() }
                    ?: previous?.artworkUri?.takeIf { it.isNotBlank() }
                    ?: fallbackYoutubeArtwork(incoming.id),
                trackNumber = incoming.trackNumber ?: previous?.trackNumber,
                year = incoming.year ?: previous?.year,
                genre = incoming.genre?.takeIf { it.isNotBlank() } ?: previous?.genre,
                bitrate = incoming.bitrate ?: previous?.bitrate,
                sampleRate = incoming.sampleRate ?: previous?.sampleRate,
                channels = incoming.channels ?: previous?.channels,
                codec = incoming.codec?.takeIf { it.isNotBlank() } ?: previous?.codec,
                artistNames = mergedArtistNames
            )
        }
    }
}
