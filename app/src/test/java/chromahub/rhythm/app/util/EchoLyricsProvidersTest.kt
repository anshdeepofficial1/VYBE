/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import chromahub.rhythm.app.infrastructure.network.EchoLyricsProviders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class EchoLyricsProvidersTest {

    @Test
    fun extractYouTubeVideoId_handlesPrefixedAndRawIds() {
        assertEquals("dQw4w9WgXcQ", EchoLyricsProviders.extractYouTubeVideoId("ytm::dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", EchoLyricsProviders.extractYouTubeVideoId("provider::dQw4w9WgXcQ?si=abc"))
        assertEquals("dQw4w9WgXcQ", EchoLyricsProviders.extractYouTubeVideoId("dQw4w9WgXcQ"))
        assertNull(EchoLyricsProviders.extractYouTubeVideoId("short"))
        assertNull(EchoLyricsProviders.extractYouTubeVideoId(null))
    }

    @Test
    fun parseSimpMusicResponseJson_picksSyncedDurationMatchedCandidate() {
        val json = """
            {
              "success": true,
              "data": [
                {
                  "plainLyric": "Unsynced only",
                  "durationSeconds": 180
                },
                {
                  "syncedLyric": "[00:05.00]Far duration line",
                  "durationSeconds": 240
                },
                {
                  "syncedLyric": "[00:02.50]Matched line one\n[00:06.00]Matched line two",
                  "durationSeconds": 181
                }
              ]
            }
        """.trimIndent()

        val parsed = EchoLyricsProviders.parseSimpMusicResponseJson(json, targetDurationSec = 180)
        assertNotNull(parsed)
        assertEquals("SimpMusic", parsed?.source)
        assertTrue(parsed?.syncedLyrics?.contains("Matched line one") == true)
        assertEquals("Matched line one\nMatched line two", parsed?.plainLyrics)
    }

    @Test
    fun parseKuGouSearchCandidateIdAndKey_andDecodeDownloadJson_roundTripsSyncedLrc() {
        val searchJson = """
            {
              "candidates": [
                {"id": "101", "accesskey": "key_far", "duration": 220000, "score": 70},
                {"id": "202", "accesskey": "key_best", "duration": 180400, "score": 68}
              ]
            }
        """.trimIndent()

        val best = EchoLyricsProviders.parseKuGouSearchCandidateIdAndKey(searchJson, targetDurationMs = 180000L)
        assertEquals("202" to "key_best", best)

        val lrc = "[00:01.20]First KuGou line\r\n[00:04.50]Second KuGou line"
        val encoded = Base64.getEncoder().encodeToString(lrc.toByteArray(StandardCharsets.UTF_8))
        val downloadJson = """{"content": "$encoded"}"""

        val decoded = EchoLyricsProviders.decodeKuGouDownloadJson(downloadJson)
        assertNotNull(decoded)
        assertEquals("KuGou", decoded?.source)
        assertEquals("[00:01.20]First KuGou line\n[00:04.50]Second KuGou line", decoded?.syncedLyrics)
        assertEquals("First KuGou line\nSecond KuGou line", decoded?.plainLyrics)
    }

    @Test
    fun parseLrc_toleratesOffsetWhitespaceAndUnitSuffix() {
        val lrcPositiveOffset = """
            [offset: +500 ms]
            [00:10.00]Synced line
        """.trimIndent()
        val parsedPos = parseLrc(lrcPositiveOffset, trimEnabled = true, multiLineEnabled = false)
            as? SemanticLyrics.SyncedLyrics
        assertNotNull(parsedPos)
        assertEquals(9500uL, parsedPos?.text?.firstOrNull()?.start)

        val lrcNegativeOffset = """
            [OFFSET: -250]
            [00:10.00]Synced line
        """.trimIndent()
        val parsedNeg = parseLrc(lrcNegativeOffset, trimEnabled = true, multiLineEnabled = false)
            as? SemanticLyrics.SyncedLyrics
        assertNotNull(parsedNeg)
        assertEquals(10250uL, parsedNeg?.text?.firstOrNull()?.start)
    }

    @Test
    fun parseKuGouSearchCandidateIdAndKey_rejectsFarDurationMismatches() {
        val searchJson = """
            {
              "candidates": [
                {"id": "999", "accesskey": "wrong_edit", "duration": 225000, "score": 99}
              ]
            }
        """.trimIndent()
        assertNull(EchoLyricsProviders.parseKuGouSearchCandidateIdAndKey(searchJson, targetDurationMs = 180000L))
    }

    @Test
    fun parseNetEaseSearchAndLyricJson_picksClosestDurationSyncedLrc() {
        val searchJson = """
            {
              "result": {
                "songs": [
                  {"id": 111, "duration": 210000},
                  {"id": 222, "duration": 180500},
                  {"id": 333, "duration": 184000}
                ]
              }
            }
        """.trimIndent()
        assertEquals(222L, EchoLyricsProviders.parseNetEaseSearchSongId(searchJson, targetDurationMs = 180000L))
        assertNull(EchoLyricsProviders.parseNetEaseSearchSongId(searchJson, targetDurationMs = 300000L))

        val lyricJson = """
            {
              "lrc": {
                "lyric": "[00:05.10]Line one\r\n[00:09.80]Line two"
              }
            }
        """.trimIndent()
        val parsed = EchoLyricsProviders.parseNetEaseLyricJson(lyricJson)
        assertNotNull(parsed)
        assertEquals("NetEase", parsed?.source)
        assertEquals("[00:05.10]Line one\n[00:09.80]Line two", parsed?.syncedLyrics)
        assertEquals("Line one\nLine two", parsed?.plainLyrics)
    }
}
