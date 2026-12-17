/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.service.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class StreamingCacheKeyTest {
    @Test
    fun `same resolved file keeps the same key`() {
        val url = "https://cdn.example/song_320.mp4"
        assertEquals(
            StreamingCacheKey.forResolvedUrl("YOUTUBE_MUSIC::abc", url),
            StreamingCacheKey.forResolvedUrl("YOUTUBE_MUSIC::abc", url)
        )
    }

    @Test
    fun `different provider files never share cached byte ranges`() {
        val trackId = "YOUTUBE_MUSIC::abc"
        val flac = StreamingCacheKey.forResolvedFormat(trackId, "Qobuz", "FLAC", 1_411_200, 44_100, 16)
        val aac = StreamingCacheKey.forResolvedFormat(trackId, "JioSaavn", "AAC", 320_000, 44_100, 16)
        val opus = StreamingCacheKey.forResolvedFormat(trackId, "YouTube Music", "Opus", 160_000, 48_000, 16)
        assertNotEquals(flac, aac)
        assertNotEquals(aac, opus)
        assertNotEquals(flac, opus)
    }

    @Test
    fun `renewed signed url keeps stable key for the same provider format`() {
        val first = StreamingCacheKey.forResolvedFormat(
            "YOUTUBE_MUSIC::abc", "JioSaavn", "AAC", 320_000, 44_100, 16
        )
        val renewed = StreamingCacheKey.forResolvedFormat(
            "YOUTUBE_MUSIC::abc", "JioSaavn", "AAC", 320_000, 44_100, 16
        )
        assertEquals(first, renewed)
    }
}
