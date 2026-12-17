/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.service.player

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class PlaybackStartSeekStoreTest {

    @Before
    fun setUp() {
        PlaybackStartSeekStore.clear()
    }

    @After
    fun tearDown() {
        PlaybackStartSeekStore.clear()
    }

    @Test
    fun consumeIfMatches_returnsAndConsumesOffsetOnce() {
        PlaybackStartSeekStore.set("track_123", 83_000L, nowMs = 1_000L)

        // Different mediaId must not consume the target seek
        assertNull(PlaybackStartSeekStore.consumeIfMatches("other_track", nowMs = 1_500L))

        val consumed = PlaybackStartSeekStore.consumeIfMatches("track_123", nowMs = 2_000L)
        assertEquals(83_000L, consumed)

        // Already consumed once playback reaches STATE_READY
        assertNull(PlaybackStartSeekStore.consumeIfMatches("track_123", nowMs = 2_100L))
    }

    @Test
    fun consumeIfMatches_expiresAfterTtl() {
        PlaybackStartSeekStore.set("track_123", 45_000L, nowMs = 10_000L)
        assertNull(PlaybackStartSeekStore.consumeIfMatches("track_123", nowMs = 40_000L))
    }

    @Test
    fun clearIfNot_preservesTargetAndDropsDifferentTrack() {
        PlaybackStartSeekStore.set("track_123", 60_000L, nowMs = 1_000L)
        PlaybackStartSeekStore.clearIfNot("track_123")
        assertEquals(60_000L, PlaybackStartSeekStore.consumeIfMatches("track_123", nowMs = 1_500L))

        PlaybackStartSeekStore.set("track_123", 60_000L, nowMs = 2_000L)
        PlaybackStartSeekStore.clearIfNot("track_999")
        assertNull(PlaybackStartSeekStore.consumeIfMatches("track_123", nowMs = 2_500L))
    }

    @Test
    fun nonPositivePosition_clearsPendingSeek() {
        PlaybackStartSeekStore.set("track_123", 30_000L, nowMs = 1_000L)
        PlaybackStartSeekStore.set("track_123", 0L, nowMs = 1_100L)
        assertNull(PlaybackStartSeekStore.consumeIfMatches("track_123", nowMs = 1_200L))
    }
}
