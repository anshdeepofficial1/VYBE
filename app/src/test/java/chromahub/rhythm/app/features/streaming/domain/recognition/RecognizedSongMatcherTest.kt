/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.domain.recognition

import chromahub.rhythm.app.core.domain.model.SourceType
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecognizedSongMatcherTest {

    private fun song(id: String, title: String, artist: String) = StreamingSong(
        id = id,
        title = title,
        artist = artist,
        album = "Test",
        duration = 180_000L,
        artworkUri = null,
        sourceType = SourceType.YOUTUBE_MUSIC,
        streamingUrl = null,
        previewUrl = null
    )

    @Test
    fun prefersExactMatchOverRemixAppearingFirst() {
        val remix = song("1", "Love Again (Slowed + Reverb)", "Dua Lipa")
        val original = song("2", "Love Again", "Dua Lipa")

        val picked = RecognizedSongMatcher.selectBestMatch(
            results = listOf(remix, original),
            recognizedTitle = "Love Again",
            recognizedArtist = "Dua Lipa"
        )

        assertEquals("2", picked?.id)
    }

    @Test
    fun normalizesAmpersandAndPunctuationInArtistNames() {
        val other = song("1", "Funk Furia", "Someone Else")
        val target = song("2", "FUNK FURIA", "Zericxxn & VUTRA")

        val picked = RecognizedSongMatcher.selectBestMatch(
            results = listOf(other, target),
            recognizedTitle = "FUNK FURIA",
            recognizedArtist = "Zericxxn and VUTRA"
        )

        assertEquals("2", picked?.id)
    }

    @Test
    fun returnsNullForEmptyCatalog() {
        assertNull(RecognizedSongMatcher.selectBestMatch(emptyList(), "Title", "Artist"))
    }
}
