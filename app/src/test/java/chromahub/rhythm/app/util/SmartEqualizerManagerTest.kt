/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartEqualizerManagerTest {

    @Test
    fun resolveProfile_resolvesExpectedVariedGenresAndEditions() {
        val loveAgain = SmartEqualizerManager.resolveProfile(
            title = "Love Again",
            artist = "Dua Lipa",
            album = "Future Nostalgia"
        )
        assertEquals("Pop", loveAgain.presetName)
        assertEquals(SmartEqualizerManager.PRESET_POP, loveAgain.bands)

        val medusaSlowed = SmartEqualizerManager.resolveProfile(
            title = "MEDUSA (Super Slowed)",
            artist = "Unknown Artist"
        )
        assertEquals("Bass Boost", medusaSlowed.presetName)
        assertEquals(SmartEqualizerManager.PRESET_BASS_BOOST, medusaSlowed.bands)

        val alaBolelo = SmartEqualizerManager.resolveProfile(
            title = "Ala Bolelo",
            artist = "Anirudh Ravichander, Arunraja Kamaraj"
        )
        assertEquals("Punjabi & Bollywood", alaBolelo.presetName)
        assertEquals(SmartEqualizerManager.PRESET_DESI_PUNJABI, alaBolelo.bands)

        val sidhuTrack = SmartEqualizerManager.resolveProfile(
            title = "295",
            artist = "Sidhu Moose Wala"
        )
        assertEquals("Punjabi & Bollywood", sidhuTrack.presetName)
        assertEquals(SmartEqualizerManager.PRESET_DESI_PUNJABI, sidhuTrack.bands)

        val kesariyaLofi = SmartEqualizerManager.resolveProfile(
            title = "Kesariya (Lo-Fi)",
            artist = "Arijit Singh"
        )
        assertEquals("Vocal", kesariyaLofi.presetName)
        assertEquals(SmartEqualizerManager.PRESET_VOCAL, kesariyaLofi.bands)

        val arijitTrack = SmartEqualizerManager.resolveProfile(
            title = "Tum Hi Ho",
            artist = "Arijit Singh"
        )
        assertEquals("Vocal", arijitTrack.presetName)

        val drakeTrack = SmartEqualizerManager.resolveProfile(
            title = "God's Plan",
            artist = "Drake"
        )
        assertEquals("Hip Hop", drakeTrack.presetName)
        assertEquals(SmartEqualizerManager.PRESET_HIP_HOP, drakeTrack.bands)

        val alanWalkerTrack = SmartEqualizerManager.resolveProfile(
            title = "Faded",
            artist = "Alan Walker"
        )
        assertEquals("Electronic", alanWalkerTrack.presetName)
        assertEquals(SmartEqualizerManager.PRESET_ELECTRONIC, alanWalkerTrack.bands)

        val queenTrack = SmartEqualizerManager.resolveProfile(
            title = "Bohemian Rhapsody",
            artist = "Queen"
        )
        assertEquals("Rock", queenTrack.presetName)
        assertEquals(SmartEqualizerManager.PRESET_ROCK, queenTrack.bands)

        val explicitJazz = SmartEqualizerManager.resolveProfile(
            title = "Late Night Session",
            artist = "Unknown Ensemble",
            genre = "Jazz"
        )
        assertEquals("Jazz", explicitJazz.presetName)
        assertEquals(SmartEqualizerManager.PRESET_JAZZ, explicitJazz.bands)
    }

    @Test
    fun resolveProfile_fallsBackToHarmanForUnknownAndNullSong() {
        val unknown = SmartEqualizerManager.resolveProfile(
            title = "Untitled Track 01",
            artist = "Independent Session"
        )
        assertEquals("Harman", unknown.presetName)
        assertEquals(SmartEqualizerManager.PRESET_HARMAN, unknown.bands)

        val nullResult = SmartEqualizerManager.resolveProfile(null)
        assertEquals("Harman", nullResult.presetName)
        assertEquals(SmartEqualizerManager.PRESET_HARMAN, nullResult.bands)
        assertTrue(SmartEqualizerManager.PRESET_DESI_PUNJABI.size == 10)
    }
}
