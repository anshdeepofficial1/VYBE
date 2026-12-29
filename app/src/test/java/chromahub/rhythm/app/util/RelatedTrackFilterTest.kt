/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelatedTrackFilterTest {

    @Test
    fun `normalizeBaseTitle collapses video audio slowed and movie tag variants`() {
        assertEquals("medusa", RelatedTrackFilter.normalizeBaseTitle("MEDUSA (Super Slowed)"))
        assertEquals("medusa", RelatedTrackFilter.normalizeBaseTitle("MEDUSA (Ultra Slowed)"))
        assertEquals("medusa", RelatedTrackFilter.normalizeBaseTitle("MEDUSA - Official Video"))
        assertEquals("kesariya", RelatedTrackFilter.normalizeBaseTitle("Kesariya (From \"Brahmastra\")"))
        assertEquals("kesariya", RelatedTrackFilter.normalizeBaseTitle("Kesariya - Lyric Video | Arijit Singh"))
        assertEquals("dil diyan gallan", RelatedTrackFilter.normalizeBaseTitle("Dil Diyan Gallan Unplugged"))
        assertEquals("5 7", RelatedTrackFilter.normalizeBaseTitle("5-7 (Official Audio)"))
    }

    @Test
    fun `isDuplicateTitle matches variants of same track and keeps distinct tracks`() {
        assertTrue(RelatedTrackFilter.isDuplicateTitle("MEDUSA", "MEDUSA (Super Slowed)"))
        assertTrue(RelatedTrackFilter.isDuplicateTitle("Kesariya (Audio)", "Kesariya (From \"Brahmastra\")"))
        assertTrue(RelatedTrackFilter.isDuplicateTitle("Excuses", "Excuses Slowed Reverb"))
        assertFalse(RelatedTrackFilter.isDuplicateTitle("Excuses", "Brown Munde"))
        assertFalse(RelatedTrackFilter.isDuplicateTitle("5-7", "295"))
    }

    @Test
    fun `filterDistinctRelated removes seed variants and duplicate uploads while preserving order`() {
        data class Item(val id: String, val title: String)
        val input = listOf(
            Item("2", "MEDUSA (Super Slowed)"),
            Item("3", "Shadow Step"),
            Item("4", "Shadow Step (Official Video)"),
            Item("5", "Night Drive"),
            Item("6", "Night Drive Slowed"),
            Item("7", "MEDUSA - Lyric Video"),
            Item("8", "Midnight Echo")
        )

        val result = RelatedTrackFilter.filterDistinctRelated(
            seedTitle = "MEDUSA",
            candidates = input,
            titleSelector = { it.title },
            idSelector = { it.id }
        )

        assertEquals(listOf("3", "5", "8"), result.map { it.id })
    }

    @Test
    fun `blank seed title safely falls back to id deduplication`() {
        data class Item(val id: String, val title: String)
        val input = listOf(
            Item("1", "Track A"),
            Item("1", "Track A Duplicate ID"),
            Item("2", "Track B")
        )
        val result = RelatedTrackFilter.filterDistinctRelated(
            seedTitle = "",
            candidates = input,
            titleSelector = { it.title },
            idSelector = { it.id }
        )
        assertEquals(listOf("1", "2"), result.map { it.id })
    }
}
