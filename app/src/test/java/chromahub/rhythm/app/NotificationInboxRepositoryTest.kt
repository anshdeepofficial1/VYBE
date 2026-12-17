/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app

import chromahub.rhythm.app.util.AppNotificationCategory
import chromahub.rhythm.app.util.AppNotificationEntry
import chromahub.rhythm.app.util.NotificationDeepLinkTarget
import chromahub.rhythm.app.util.NotificationInboxReducer
import chromahub.rhythm.app.util.NotificationIntentExtras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationInboxRepositoryTest {

    @Test
    fun addMarkReadDeleteAndSerializeRoundTripWorkCorrectly() {
        val first = AppNotificationEntry(
            id = "rel_1",
            title = "Karan Aujla released new music",
            message = "52 Bars",
            timestampMs = 1000L,
            isRead = false,
            category = AppNotificationCategory.RELEASE,
            deepLinkDestination = NotificationIntentExtras.DEST_RELEASE_ALBUM,
            releaseAlbumId = "alb_1",
            releaseAlbumTitle = "52 Bars",
            releaseArtist = "Karan Aujla",
            openSearchQuery = "Karan Aujla 52 Bars",
            autoPlay = true
        )
        val second = AppNotificationEntry(
            id = "dl_1",
            title = "Download complete",
            message = "Softly • Saved for offline listening",
            timestampMs = 2000L,
            isRead = false,
            category = AppNotificationCategory.DOWNLOAD,
            deepLinkDestination = NotificationIntentExtras.DEST_LIBRARY
        )

        var entries = NotificationInboxReducer.addOrUpdate(emptyList(), first)
        entries = NotificationInboxReducer.addOrUpdate(entries, second)

        assertEquals(2, entries.size)
        assertEquals("dl_1", entries.first().id)
        assertEquals(2, entries.count { !it.isRead })

        // Mark single notification read
        entries = NotificationInboxReducer.markAsRead(entries, "rel_1")
        assertTrue(entries.first { it.id == "rel_1" }.isRead)
        assertFalse(entries.first { it.id == "dl_1" }.isRead)

        // JSON persistence round-trip
        val serialized = NotificationInboxReducer.serialize(entries)
        val restored = NotificationInboxReducer.deserialize(serialized)
        assertEquals(2, restored.size)
        assertEquals(NotificationDeepLinkTarget.OpenLibraryDownloaded, restored.first().toDeepLinkTarget())
        assertTrue(restored.last().toDeepLinkTarget() is NotificationDeepLinkTarget.ReleaseAlbum)

        // Mark all read & delete
        val allRead = NotificationInboxReducer.markAllAsRead(restored)
        assertEquals(0, allRead.count { !it.isRead })

        val afterDelete = NotificationInboxReducer.delete(allRead, "rel_1")
        assertEquals(1, afterDelete.size)
        assertEquals("dl_1", afterDelete.single().id)
    }
}
