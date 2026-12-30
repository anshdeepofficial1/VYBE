/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import chromahub.rhythm.app.core.domain.model.SourceType
import chromahub.rhythm.app.features.streaming.domain.model.StreamingAlbum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class ArtistReleaseNotificationFilterTest {

    private val zone: ZoneId = ZoneId.of("UTC")
    private val nowMs: Long = LocalDate.of(2026, 12, 30)
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()

    private fun album(
        id: String,
        title: String,
        artist: String,
        year: Int? = 2026,
        releaseDate: String? = "2026-12-28"
    ) = StreamingAlbum(
        id = id,
        title = title,
        artist = artist,
        artworkUri = null,
        songCount = 1,
        year = year,
        releaseDate = releaseDate,
        sourceType = SourceType.YOUTUBE_MUSIC
    )

    @Test
    fun firstRunSeedsBaselineWithoutNotifying() {
        val releases = listOf(
            album("a1", "Fresh Single", "Karan Aujla"),
            album("a2", "Old Album", "Diljit Dosanjh", year = 2023, releaseDate = "2023-05-01")
        )

        val decision = ReleaseNotificationFilter.evaluate(
            newReleases = releases,
            followedArtistNames = setOf("Karan Aujla", "Diljit Dosanjh"),
            listenedArtistNames = emptySet(),
            notifiedIds = emptySet(),
            notifiedCanonicalKeys = emptySet(),
            baselineSeeded = false,
            lastNotifiedMs = 0L,
            dailyDay = "",
            dailyCount = 0,
            nowMs = nowMs,
            zoneId = zone
        )

        assertTrue(decision.toNotify.isEmpty())
        assertTrue(decision.updatedBaselineSeeded)
        assertTrue("a1" in decision.updatedNotifiedIds)
        assertTrue("a2" in decision.updatedNotifiedIds)
        assertTrue("karan aujla|fresh single" in decision.updatedCanonicalKeys)
    }

    @Test
    fun emptyFollowedAndListenedArtistsNeverNotify() {
        val decision = ReleaseNotificationFilter.evaluate(
            newReleases = listOf(album("r1", "Trending Hit", "Random Artist")),
            followedArtistNames = emptySet(),
            listenedArtistNames = emptySet(),
            notifiedIds = emptySet(),
            notifiedCanonicalKeys = emptySet(),
            baselineSeeded = true,
            lastNotifiedMs = 0L,
            dailyDay = "",
            dailyCount = 0,
            nowMs = nowMs,
            zoneId = zone
        )

        assertTrue(decision.toNotify.isEmpty())
    }

    @Test
    fun strictArtistMatchingBlocksShortSubstringFalsePositives() {
        assertTrue(ReleaseNotificationFilter.matchesUserArtist("Karan Aujla, Ikky", setOf("Karan Aujla")))
        assertTrue(ReleaseNotificationFilter.matchesUserArtist("Diljit Dosanjh x Sia", setOf("Diljit Dosanjh")))
        assertTrue(ReleaseNotificationFilter.matchesUserArtist("Sidhu Moosewala", setOf("Sidhu Moose Wala")))
        assertFalse(ReleaseNotificationFilter.matchesUserArtist("Sidhu Moose Wala", setOf("Sid")))
        assertFalse(ReleaseNotificationFilter.matchesUserArtist("DJ Snake", setOf("DJ")))
        assertFalse(ReleaseNotificationFilter.matchesUserArtist("Various Artists", setOf("Various Artists")))
        assertFalse(ReleaseNotificationFilter.matchesUserArtist("Unknown Artist", setOf("Unknown Artist")))
    }

    @Test
    fun oldReleasesAreRejectedByDateAndYear() {
        assertTrue(ReleaseNotificationFilter.isRecentRelease(2026, "2026-12-20", nowMs, zone))
        assertFalse(ReleaseNotificationFilter.isRecentRelease(2026, "2026-10-01", nowMs, zone))
        assertFalse(ReleaseNotificationFilter.isRecentRelease(2025, null, nowMs, zone))
        assertFalse(ReleaseNotificationFilter.isRecentRelease(2024, "2024-12-30", nowMs, zone))

        val janMs = LocalDate.of(2027, 1, 10).atStartOfDay(zone).toInstant().toEpochMilli()
        assertTrue(ReleaseNotificationFilter.isRecentRelease(2026, null, janMs, zone))
        assertFalse(ReleaseNotificationFilter.isRecentRelease(2025, null, janMs, zone))
    }

    @Test
    fun canonicalDuplicateDifferentIdIsSuppressed() {
        val duplicate = album("different_endpoint_id", "5-7", "Karan Aujla")
        val decision = ReleaseNotificationFilter.evaluate(
            newReleases = listOf(duplicate),
            followedArtistNames = setOf("Karan Aujla"),
            listenedArtistNames = emptySet(),
            notifiedIds = setOf("original_id"),
            notifiedCanonicalKeys = setOf("karan aujla|5 7"),
            baselineSeeded = true,
            lastNotifiedMs = 0L,
            dailyDay = "",
            dailyCount = 0,
            nowMs = nowMs,
            zoneId = zone
        )

        assertTrue(decision.toNotify.isEmpty())
    }

    @Test
    fun followedArtistPrioritizedAndCooldownAndDailyCapEnforced() {
        val listenedDrop = album("l1", "Listened Drop", "AP Dhillon")
        val followedDrop = album("f1", "Followed Drop", "Karan Aujla")

        val first = ReleaseNotificationFilter.evaluate(
            newReleases = listOf(listenedDrop, followedDrop),
            followedArtistNames = setOf("Karan Aujla"),
            listenedArtistNames = setOf("AP Dhillon"),
            notifiedIds = emptySet(),
            notifiedCanonicalKeys = emptySet(),
            baselineSeeded = true,
            lastNotifiedMs = 0L,
            dailyDay = "2026-12-30",
            dailyCount = 0,
            nowMs = nowMs,
            zoneId = zone
        )
        assertEquals(listOf("f1"), first.toNotify.map { it.id })
        assertEquals(1, first.updatedDailyCount)
        assertFalse("l1" in first.updatedNotifiedIds)

        // Within 6h cooldown: deferred release must NOT fire yet.
        val tooSoon = ReleaseNotificationFilter.evaluate(
            newReleases = listOf(listenedDrop),
            followedArtistNames = setOf("Karan Aujla"),
            listenedArtistNames = setOf("AP Dhillon"),
            notifiedIds = first.updatedNotifiedIds,
            notifiedCanonicalKeys = first.updatedCanonicalKeys,
            baselineSeeded = true,
            lastNotifiedMs = first.updatedLastNotifiedMs,
            dailyDay = first.updatedDailyDay,
            dailyCount = first.updatedDailyCount,
            nowMs = nowMs + TimeUnit.HOURS.toMillis(2),
            zoneId = zone
        )
        assertTrue(tooSoon.toNotify.isEmpty())

        // After 6h cooldown: fires 2nd alert of the day.
        val later = ReleaseNotificationFilter.evaluate(
            newReleases = listOf(listenedDrop),
            followedArtistNames = setOf("Karan Aujla"),
            listenedArtistNames = setOf("AP Dhillon"),
            notifiedIds = first.updatedNotifiedIds,
            notifiedCanonicalKeys = first.updatedCanonicalKeys,
            baselineSeeded = true,
            lastNotifiedMs = first.updatedLastNotifiedMs,
            dailyDay = first.updatedDailyDay,
            dailyCount = first.updatedDailyCount,
            nowMs = nowMs + TimeUnit.HOURS.toMillis(7),
            zoneId = zone
        )
        assertEquals(listOf("l1"), later.toNotify.map { it.id })
        assertEquals(2, later.updatedDailyCount)

        // Third drop same day: blocked by daily cap of 2 even after cooldown.
        val capped = ReleaseNotificationFilter.evaluate(
            newReleases = listOf(album("f2", "Third Drop", "Karan Aujla")),
            followedArtistNames = setOf("Karan Aujla"),
            listenedArtistNames = emptySet(),
            notifiedIds = later.updatedNotifiedIds,
            notifiedCanonicalKeys = later.updatedCanonicalKeys,
            baselineSeeded = true,
            lastNotifiedMs = later.updatedLastNotifiedMs,
            dailyDay = later.updatedDailyDay,
            dailyCount = later.updatedDailyCount,
            nowMs = nowMs + TimeUnit.HOURS.toMillis(14),
            zoneId = zone
        )
        assertTrue(capped.toNotify.isEmpty())
    }
}
