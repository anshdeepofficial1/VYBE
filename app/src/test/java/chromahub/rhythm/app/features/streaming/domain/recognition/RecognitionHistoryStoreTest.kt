/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.domain.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognitionHistoryStoreTest {

    @Test
    fun insertEntry_ordersNewestFirstAndDeduplicates() {
        var list = emptyList<RecognitionHistoryEntry>()
        list = RecognitionHistoryStore.insertEntry(
            list,
            RecognizedSong(title = "Song A", artist = "Artist 1", timecode = "00:45", timecodeMs = 45_000L),
            nowMs = 1_000L
        )
        list = RecognitionHistoryStore.insertEntry(
            list,
            RecognizedSong(title = "Song B", artist = "Artist 2"),
            nowMs = 2_000L
        )
        assertEquals(listOf("Song B", "Song A"), list.map { it.title })

        // Re-recognizing Song A bumps it to top with updated timestamp
        list = RecognitionHistoryStore.insertEntry(
            list,
            RecognizedSong(title = "Song A", artist = "Artist 1", timecode = "01:12", timecodeMs = 72_000L),
            nowMs = 3_000L
        )
        assertEquals(listOf("Song A", "Song B"), list.map { it.title })
        assertEquals("01:12", list.first().timecode)
        assertEquals(3_000L, list.first().recognizedAtMs)
    }

    @Test
    fun serializeDeserialize_roundTripsAllFieldsNewestFirst() {
        val input = listOf(
            RecognitionHistoryEntry(
                id = "song b|artist 2",
                title = "Song B",
                artist = "Artist 2",
                album = "Album B",
                releaseDate = "2026",
                timecode = "01:20",
                timecodeMs = 80_000L,
                artworkUrl = "https://example.com/b.jpg",
                recognizedAtMs = 5_000L
            ),
            RecognitionHistoryEntry(
                id = "song a|artist 1",
                title = "Song A",
                artist = "Artist 1",
                recognizedAtMs = 2_000L
            )
        )
        val json = RecognitionHistoryStore.serializeEntries(input)
        val parsed = RecognitionHistoryStore.deserializeEntries(json)
        assertEquals(2, parsed.size)
        assertEquals("Song B", parsed[0].title)
        assertEquals(80_000L, parsed[0].timecodeMs)
        assertEquals("https://example.com/b.jpg", parsed[0].artworkUrl)
        assertEquals("Song A", parsed[1].title)
    }

    @Test
    fun formatRelativeTime_formatsRangesCleanly() {
        val now = 1_000_000_000L
        assertEquals("Just now", RecognitionHistoryStore.formatRelativeTime(now - 20_000L, now))
        assertEquals("5m ago", RecognitionHistoryStore.formatRelativeTime(now - 5 * 60_000L, now))
        assertEquals("3h ago", RecognitionHistoryStore.formatRelativeTime(now - 3 * 3_600_000L, now))
        assertEquals("Yesterday", RecognitionHistoryStore.formatRelativeTime(now - 26 * 3_600_000L, now))
        assertTrue(RecognitionHistoryStore.formatRelativeTime(now - 10L * 86_400_000L, now).isNotBlank())
    }
}
