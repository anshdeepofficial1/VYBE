/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalMusicIntentParserTest {

    @Test
    fun parseVybeTrackAndPlaylistSchemes() {
        val track = ExternalMusicIntentParser.parseUrl(
            "vybe://song/youtube_music::abc123?title=Starboy&artist=The%20Weeknd&duration=230000"
        )
        assertTrue(track is ParsedMusicLink.Track)
        track as ParsedMusicLink.Track
        assertEquals("youtube_music::abc123", track.songId)
        assertEquals("Starboy", track.title)
        assertEquals("The Weeknd", track.artist)
        assertEquals(230000L, track.durationMs)

        val playlist = ExternalMusicIntentParser.parseUrl("vybe://playlist/youtube_music::playlist::PL123")
        assertEquals(ParsedMusicLink.Playlist("youtube_music::playlist::PL123"), playlist)
    }

    @Test
    fun parseWebVybeLinks() {
        val track = ExternalMusicIntentParser.parseUrl("https://vybetune.vercel.app/track/jiosaavn::xyz789")
        assertTrue(track is ParsedMusicLink.Track)
        assertEquals("jiosaavn::xyz789", (track as ParsedMusicLink.Track).songId)

        val playlist = ExternalMusicIntentParser.parseUrl("https://vybe.app/playlist/youtube_music::playlist::PL456")
        assertEquals(ParsedMusicLink.Playlist("youtube_music::playlist::PL456"), playlist)
    }

    @Test
    fun parseYouTubeAndYouTubeMusicUrls() {
        val ytmWatch = ExternalMusicIntentParser.parseUrl("https://music.youtube.com/watch?v=dQw4w9WgXcQ")
        assertTrue(ytmWatch is ParsedMusicLink.Track)
        assertEquals("youtube_music::dQw4w9WgXcQ", (ytmWatch as ParsedMusicLink.Track).songId)

        val shortUrl = ExternalMusicIntentParser.parseUrl("https://youtu.be/kJQP7kiw5Fk?si=123")
        assertTrue(shortUrl is ParsedMusicLink.Track)
        assertEquals("youtube_music::kJQP7kiw5Fk", (shortUrl as ParsedMusicLink.Track).songId)

        val shorts = ExternalMusicIntentParser.parseUrl("https://www.youtube.com/shorts/9bZkp7q19f0")
        assertTrue(shorts is ParsedMusicLink.Track)
        assertEquals("youtube_music::9bZkp7q19f0", (shorts as ParsedMusicLink.Track).songId)

        val live = ExternalMusicIntentParser.parseUrl("https://m.youtube.com/live/LiveId_12")
        assertTrue(live is ParsedMusicLink.Track)
        assertEquals("youtube_music::LiveId_12", (live as ParsedMusicLink.Track).songId)

        val playlist = ExternalMusicIntentParser.parseUrl("https://music.youtube.com/playlist?list=RDCLAK5uy_abc")
        assertEquals(ParsedMusicLink.Playlist("youtube_music::playlist::RDCLAK5uy_abc"), playlist)
    }

    @Test
    fun parseSharedTextExtractsUrlOrFallsBackToQuery() {
        val fromProse = ExternalMusicIntentParser.parseSharedText(
            "Check out this track! https://youtu.be/5qap5aO4i9A)."
        )
        assertTrue(fromProse is ParsedMusicLink.Track)
        assertEquals("youtube_music::5qap5aO4i9A", (fromProse as ParsedMusicLink.Track).songId)

        val fallbackQuery = ExternalMusicIntentParser.parseSharedText("MEDUSA Super Slowed")
        assertEquals(
            ParsedMusicLink.SearchQuery(query = "MEDUSA Super Slowed", autoPlayFirst = false),
            fallbackQuery
        )

        assertNull(ExternalMusicIntentParser.parseUrl("https://example.com/random"))
        assertNull(ExternalMusicIntentParser.parseSharedText("   "))
    }
}
