/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.domain.recognition

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class RecognitionHistoryEntry(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val releaseDate: String = "",
    val timecode: String = "",
    val timecodeMs: Long = 0L,
    val songLink: String = "",
    val artworkUrl: String = "",
    val recognizedAtMs: Long = System.currentTimeMillis()
) {
    fun toRecognizedSong(): RecognizedSong = RecognizedSong(
        title = title,
        artist = artist,
        album = album,
        releaseDate = releaseDate,
        timecode = timecode,
        timecodeMs = timecodeMs,
        songLink = songLink,
        artworkUrl = artworkUrl
    )
}

/**
 * Persistent newest-first history of songs identified via VYBE Radar (in-app mic, Reels overlay,
 * or Quick Settings tile).
 */
object RecognitionHistoryStore {
    private const val PREFS_NAME = "vybe_recognition_history"
    private const val KEY_ENTRIES_JSON = "entries_json"
    private const val MAX_ENTRIES = 100

    private val lock = Any()
    private val _entries = MutableStateFlow<List<RecognitionHistoryEntry>>(emptyList())
    val entries: StateFlow<List<RecognitionHistoryEntry>> = _entries.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context): List<RecognitionHistoryEntry> {
        if (loaded) return _entries.value
        synchronized(lock) {
            if (!loaded) {
                val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_ENTRIES_JSON, null)
                _entries.value = deserializeEntries(raw)
                loaded = true
            }
            return _entries.value
        }
    }

    fun add(context: Context, song: RecognizedSong, nowMs: Long = System.currentTimeMillis()) {
        if (song.title.isBlank()) return
        synchronized(lock) {
            val current = ensureLoaded(context)
            val updated = insertEntry(current, song, nowMs)
            _entries.value = updated
            persist(context, updated)
        }
    }

    fun remove(context: Context, entryId: String) {
        synchronized(lock) {
            val current = ensureLoaded(context)
            val updated = current.filterNot { it.id == entryId }
            _entries.value = updated
            persist(context, updated)
        }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            _entries.value = emptyList()
            loaded = true
            persist(context, emptyList())
        }
    }

    private fun persist(context: Context, list: List<RecognitionHistoryEntry>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_ENTRIES_JSON, serializeEntries(list)).apply()
    }

    internal fun entryKey(title: String, artist: String): String =
        "${title.trim().lowercase(Locale.ROOT)}|${artist.trim().lowercase(Locale.ROOT)}"

    internal fun insertEntry(
        existing: List<RecognitionHistoryEntry>,
        song: RecognizedSong,
        nowMs: Long
    ): List<RecognitionHistoryEntry> {
        val cleanTitle = song.title.trim()
        if (cleanTitle.isEmpty()) return existing
        val cleanArtist = song.artist.trim()
        val key = entryKey(cleanTitle, cleanArtist)
        val newEntry = RecognitionHistoryEntry(
            id = key,
            title = cleanTitle,
            artist = cleanArtist,
            album = song.album.trim(),
            releaseDate = song.releaseDate.trim(),
            timecode = song.timecode.trim(),
            timecodeMs = song.timecodeMs.coerceAtLeast(0L),
            songLink = song.songLink.trim(),
            artworkUrl = song.artworkUrl.trim(),
            recognizedAtMs = nowMs
        )
        return (listOf(newEntry) + existing.filterNot { it.id == key })
            .sortedByDescending { it.recognizedAtMs }
            .take(MAX_ENTRIES)
    }

    internal fun serializeEntries(list: List<RecognitionHistoryEntry>): String {
        val array = JSONArray()
        list.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("title", entry.title)
                    put("artist", entry.artist)
                    put("album", entry.album)
                    put("releaseDate", entry.releaseDate)
                    put("timecode", entry.timecode)
                    put("timecodeMs", entry.timecodeMs)
                    put("songLink", entry.songLink)
                    put("artworkUrl", entry.artworkUrl)
                    put("recognizedAtMs", entry.recognizedAtMs)
                }
            )
        }
        return array.toString()
    }

    internal fun deserializeEntries(raw: String?): List<RecognitionHistoryEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val title = obj.optString("title", "").trim()
                    if (title.isEmpty()) continue
                    val artist = obj.optString("artist", "").trim()
                    val id = obj.optString("id", "").ifBlank { entryKey(title, artist) }
                    add(
                        RecognitionHistoryEntry(
                            id = id,
                            title = title,
                            artist = artist,
                            album = obj.optString("album", ""),
                            releaseDate = obj.optString("releaseDate", ""),
                            timecode = obj.optString("timecode", ""),
                            timecodeMs = obj.optLong("timecodeMs", 0L).coerceAtLeast(0L),
                            songLink = obj.optString("songLink", ""),
                            artworkUrl = obj.optString("artworkUrl", ""),
                            recognizedAtMs = obj.optLong("recognizedAtMs", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.recognizedAtMs }.take(MAX_ENTRIES)
        }.getOrDefault(emptyList())
    }

    fun formatRelativeTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return ""
        val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
        val minutes = diffMs / 60_000L
        val hours = minutes / 60L
        val days = hours / 24L
        return when {
            minutes < 1L -> "Just now"
            minutes < 60L -> "${minutes}m ago"
            hours < 24L -> "${hours}h ago"
            days == 1L -> "Yesterday"
            days < 7L -> "${days}d ago"
            else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestampMs))
        }
    }
}
