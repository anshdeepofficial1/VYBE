/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistAndArtistUtilsTest {

    @Test
    fun `equivalent artist matching handles phonetic variants like Daljeet and Diljit`() {
        assertTrue(ArtistCollaborationUtils.isEquivalentArtistName("Daljeet", "Diljit Dosanjh"))
        assertTrue(ArtistCollaborationUtils.isEquivalentArtistName("Daljeet Dosanjh", "Diljit Dosanjh"))
        assertTrue(ArtistCollaborationUtils.isEquivalentArtistName("Diljit Dosanjh", "Daljeet Dosanjh"))
        assertTrue(ArtistCollaborationUtils.isEquivalentArtistName("Karan Aujla", "Karnausla"))
        assertFalse(ArtistCollaborationUtils.isEquivalentArtistName("Diljit Dosanjh", "Arijit Singh"))
    }

    @Test
    fun `canonicalArtistQueries expands Daljeet variants to Diljit Dosanjh`() {
        val queries = ArtistCollaborationUtils.canonicalArtistQueries("Daljeet")
        assertTrue(queries.any { it.equals("Daljeet", ignoreCase = true) })
        assertTrue(queries.any { it.equals("Diljit Dosanjh", ignoreCase = true) })
    }

    @Test
    fun `extractPlaylistId supports urls, intl urls, spotify uris, and raw ids`() {
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            SpotifyPlaylistImporter.extractPlaylistId(
                "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc123"
            )
        )
        assertEquals(
            "37i9dQZF1DX0XUsuxWHRQd",
            SpotifyPlaylistImporter.extractPlaylistId(
                "https://open.spotify.com/intl-en/playlist/37i9dQZF1DX0XUsuxWHRQd"
            )
        )
        assertEquals(
            "5ABHKGoOzxkaa28ttQV9sE",
            SpotifyPlaylistImporter.extractPlaylistId("spotify:playlist:5ABHKGoOzxkaa28ttQV9sE")
        )
        assertEquals(
            "37i9dQZF1DXcBWIGoYBM5M",
            SpotifyPlaylistImporter.extractPlaylistId("37i9dQZF1DXcBWIGoYBM5M")
        )
        assertNull(SpotifyPlaylistImporter.extractPlaylistId("https://example.com/not-a-playlist"))
        assertNull(SpotifyPlaylistImporter.extractPlaylistId("   "))
    }
}
