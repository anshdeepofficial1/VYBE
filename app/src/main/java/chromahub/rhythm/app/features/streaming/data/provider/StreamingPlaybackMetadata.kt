/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.data.provider

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers the display metadata of every streaming song the UI has shown.
 *
 * [chromahub.rhythm.app.features.streaming.data.repository.StreamingMusicRepositoryImpl] needs a
 * title, artist and duration to look the same song up in another catalogue before playback. The
 * repository's own cache only holds songs fetched during the current session, while playlists and
 * listening history survive restarts. This store bridges that gap without touching the database.
 */
object StreamingPlaybackMetadata {
    data class Entry(
        val title: String,
        val artist: String,
        val durationMs: Long
    )

    private val entries = ConcurrentHashMap<String, Entry>()

    fun remember(songId: String, title: String, artist: String, durationMs: Long) {
        if (songId.isBlank() || title.isBlank()) return
        entries[songId] = Entry(title = title, artist = artist, durationMs = durationMs)
        // Keep the map bounded; a few thousand entries is a few hundred KB at most.
        if (entries.size > MAX_ENTRIES) {
            entries.keys.take(entries.size - MAX_ENTRIES).forEach(entries::remove)
        }
    }

    fun get(songId: String): Entry? = entries[songId]

    private const val MAX_ENTRIES = 4_000
}

/**
 * Holds the format the player actually received for one media id.
 *
 * When a YouTube Music song is served by another catalogue, the ExoPlayer media id still points at
 * YouTube. The quality sheet must show the format that is really playing (for example 320 kbps AAC),
 * not the bitrate that YouTube would have offered, so the resolver records it here.
 */
object ResolvedPlaybackFormat {
    data class Entry(
        val bitrate: Int,
        val sampleRate: Int,
        val codec: String,
        val bitDepth: Int = 16,
        val provider: String = "Unknown",
        val isLossless: Boolean = false,
        val requestUserAgent: String? = null,
        val clientName: String? = null
    )

    private val entries = ConcurrentHashMap<String, Entry>()
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    fun record(
        songId: String,
        bitrate: Int,
        sampleRate: Int,
        codec: String,
        bitDepth: Int = 16,
        provider: String = "Unknown",
        isLossless: Boolean = false,
        requestUserAgent: String? = null,
        clientName: String? = null
    ) {
        if (songId.isBlank()) return
        entries[songId] = Entry(
            bitrate = bitrate,
            sampleRate = sampleRate,
            codec = codec,
            bitDepth = bitDepth,
            provider = provider,
            isLossless = isLossless,
            requestUserAgent = requestUserAgent,
            clientName = clientName
        )
        if (entries.size > MAX_ENTRIES) {
            entries.keys.take(entries.size - MAX_ENTRIES).forEach(entries::remove)
        }
        _version.value = _version.value + 1L
    }

    fun get(songId: String): Entry? = entries[songId]

    fun forget(songId: String) {
        if (entries.remove(songId) != null) {
            _version.value = _version.value + 1L
        }
    }

    private const val MAX_ENTRIES = 2_000
}

/**
 * Records the provider resolution path attempted for each streaming track so the player quality
 * sheet can explain which providers were tried (for example Qobuz -> JioSaavn -> YouTube Music)
 * and why a lower tier was selected.
 */
object PlaybackResolutionTrace {
    data class Attempt(
        val provider: String,
        val outcome: String,
        val succeeded: Boolean
    )

    data class Trace(
        val requestedQuality: String,
        val activeProvider: String,
        val attempts: List<Attempt>,
        val timestampMs: Long = System.currentTimeMillis()
    )

    private val traces = ConcurrentHashMap<String, Trace>()

    fun record(
        songId: String,
        requestedQuality: String,
        activeProvider: String,
        attempts: List<Attempt>
    ) {
        if (songId.isBlank()) return
        traces[songId] = Trace(
            requestedQuality = requestedQuality,
            activeProvider = activeProvider,
            attempts = attempts
        )
        if (traces.size > MAX_TRACES) {
            traces.keys.take(traces.size - MAX_TRACES).forEach(traces::remove)
        }
    }

    fun get(songId: String): Trace? = traces[songId]

    fun forget(songId: String) {
        traces.remove(songId)
    }

    private const val MAX_TRACES = 2_000
}
