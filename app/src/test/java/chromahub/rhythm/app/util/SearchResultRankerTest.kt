/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchResultRankerTest {

    private data class Candidate(val title: String, val artist: String)

    @Test
    fun `cleanQuery removes noise suffixes`() {
        assertEquals("5-7 Karan Aujla", SearchResultRanker.cleanQuery("5-7 Karan Aujla Official Music Video"))
        assertEquals("Softly", SearchResultRanker.cleanQuery("Softly lyrics video HD"))
    }

    @Test
    fun `exact title match ranks above remix and partial matches`() {
        val results = listOf(
            Candidate("Softly (Slowed + Reverb Remix)", "Various"),
            Candidate("Something Softly Related", "Other Artist"),
            Candidate("Softly", "Karan Aujla")
        )
        val ranked = SearchResultRanker.rankSongs(
            rawQuery = "Softly",
            candidates = results,
            titleSelector = { it.title },
            artistSelector = { it.artist }
        )
        assertEquals("Softly", ranked.first().title)
        assertEquals("Karan Aujla", ranked.first().artist)
    }

    @Test
    fun `title and artist match beats unrelated title match`() {
        val results = listOf(
            Candidate("Lover", "Taylor Swift"),
            Candidate("Lover", "Diljit Dosanjh")
        )
        val ranked = SearchResultRanker.rankSongs(
            rawQuery = "Lover Diljit Dosanjh",
            candidates = results,
            titleSelector = { it.title },
            artistSelector = { it.artist }
        )
        assertEquals("Diljit Dosanjh", ranked.first().artist)
    }
}
