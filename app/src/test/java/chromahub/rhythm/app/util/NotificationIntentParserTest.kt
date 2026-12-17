/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationIntentParserTest {

    @After
    fun tearDown() {
        NotificationDeepLinkCoordinator.clear()
    }

    @Test
    fun `parses new release notification into exact ReleaseAlbum target`() {
        val target = NotificationIntentParser.parseData(
            action = NotificationIntentExtras.ACTION_OPEN_NEW_RELEASE,
            navigateTo = NotificationIntentExtras.DEST_RELEASE_ALBUM,
            releaseAlbumId = "YOUTUBE_MUSIC::MPREb_test_123",
            releaseAlbumTitle = "Midnight Echo",
            releaseArtist = "Diljit Dosanjh",
            openSearchQuery = "Diljit Dosanjh Midnight Echo",
            autoPlayNewRelease = true,
            streamingServiceId = null,
            openPlayer = false,
            openQueue = false
        )

        val release = target as? NotificationDeepLinkTarget.ReleaseAlbum
        assertNotNull(release)
        assertEquals("YOUTUBE_MUSIC::MPREb_test_123", release?.albumId)
        assertEquals("Midnight Echo", release?.albumTitle)
        assertEquals("Diljit Dosanjh", release?.artist)
        assertEquals("Diljit Dosanjh Midnight Echo", release?.searchQuery)
        assertTrue(release?.autoPlay == true)
    }

    @Test
    fun `parses legacy search query new release extras into ReleaseAlbum fallback`() {
        val target = NotificationIntentParser.parseData(
            action = null,
            navigateTo = null,
            releaseAlbumId = null,
            releaseAlbumTitle = null,
            releaseArtist = null,
            openSearchQuery = "Karan Aujla Wavy",
            autoPlayNewRelease = true,
            streamingServiceId = null,
            openPlayer = false,
            openQueue = false
        )

        val release = target as? NotificationDeepLinkTarget.ReleaseAlbum
        assertNotNull(release)
        assertEquals("", release?.albumId)
        assertEquals("Karan Aujla Wavy", release?.searchQuery)
        assertTrue(release?.autoPlay == true)
    }

    @Test
    fun `parses library download notification to OpenLibraryDownloaded`() {
        val target = NotificationIntentParser.parseData(
            action = null,
            navigateTo = NotificationIntentExtras.DEST_LIBRARY,
            releaseAlbumId = null,
            releaseAlbumTitle = null,
            releaseArtist = null,
            openSearchQuery = null,
            autoPlayNewRelease = false,
            streamingServiceId = null,
            openPlayer = false,
            openQueue = false
        )
        assertEquals(NotificationDeepLinkTarget.OpenLibraryDownloaded, target)
    }

    @Test
    fun `parses updates streaming and setup notifications accurately`() {
        assertEquals(
            NotificationDeepLinkTarget.OpenUpdates,
            NotificationIntentParser.parseData(
                action = null,
                navigateTo = NotificationIntentExtras.DEST_UPDATES,
                releaseAlbumId = null,
                releaseAlbumTitle = null,
                releaseArtist = null,
                openSearchQuery = null,
                autoPlayNewRelease = false,
                streamingServiceId = null,
                openPlayer = false,
                openQueue = false
            )
        )
        assertEquals(
            NotificationDeepLinkTarget.OpenStreamingSettings,
            NotificationIntentParser.parseData(
                action = null,
                navigateTo = NotificationIntentExtras.DEST_STREAMING,
                releaseAlbumId = null,
                releaseAlbumTitle = null,
                releaseArtist = null,
                openSearchQuery = null,
                autoPlayNewRelease = false,
                streamingServiceId = null,
                openPlayer = false,
                openQueue = false
            )
        )
        val setup = NotificationIntentParser.parseData(
            action = null,
            navigateTo = NotificationIntentExtras.DEST_STREAMING_SETUP,
            releaseAlbumId = null,
            releaseAlbumTitle = null,
            releaseArtist = null,
            openSearchQuery = null,
            autoPlayNewRelease = false,
            streamingServiceId = "YOUTUBE_MUSIC",
            openPlayer = false,
            openQueue = false
        )
        assertEquals(NotificationDeepLinkTarget.OpenStreamingSetup("YOUTUBE_MUSIC"), setup)
    }

    @Test
    fun `coordinator delivers pending target once and drops duplicate consumption`() = runBlocking {
        NotificationDeepLinkCoordinator.emit(NotificationDeepLinkTarget.OpenUpdates)
        val pending = NotificationDeepLinkCoordinator.pending.value
        assertNotNull(pending)
        assertEquals(NotificationDeepLinkTarget.OpenUpdates, NotificationDeepLinkCoordinator.consume(pending!!.id))
        assertNull(NotificationDeepLinkCoordinator.consume(pending.id))
        assertNull(NotificationDeepLinkCoordinator.pending.value)
    }
}
