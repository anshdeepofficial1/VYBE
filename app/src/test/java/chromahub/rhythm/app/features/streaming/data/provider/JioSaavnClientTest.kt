/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.data.provider

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class JioSaavnClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: JioSaavnClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = JioSaavnClient(apiBaseUrl = server.url("/api.php").toString())
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `findMatchingTrack tolerates intro-outro duration variance when exact title and primary artist match`() = runBlocking {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """
                {
                  "results": [
                    {
                      "id": "xsI1JaCR",
                      "title": "God\u2019s Favorite (feat. Sultaan)",
                      "subtitle": "Jordan Sandhu, Sultaan, Kaptaan",
                      "more_info": {
                        "duration": "174",
                        "album": "God's Favorite",
                        "320kbps": "true",
                        "artistMap": {
                          "primary_artists": [
                            {"name": "Jordan Sandhu"},
                            {"name": "Sultaan"}
                          ]
                        }
                      }
                    }
                  ]
                }
                """.trimIndent()
            ).build()
        )

        val match = client.findMatchingTrack(
            title = "God's Favorite (feat. Sultaan)",
            artist = "Jordan Sandhu",
            durationMs = 217_000L
        )
        assertNotNull(match)
        assertEquals("xsI1JaCR", match?.id)
    }

    @Test
    fun `findMatchingTrack preserves slowed edition instead of matching original version`() = runBlocking {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """
                {
                  "results": [
                    {
                      "id": "hG7yluYA",
                      "title": "MALEMO",
                      "subtitle": "Zericxxn",
                      "more_info": {
                        "duration": "90",
                        "320kbps": "true",
                        "artistMap": { "primary_artists": [{"name": "Zericxxn"}] }
                      }
                    },
                    {
                      "id": "C6oEyT0H",
                      "title": "MALEMO (Slowed)",
                      "subtitle": "Zericxxn",
                      "more_info": {
                        "duration": "101",
                        "320kbps": "true",
                        "artistMap": { "primary_artists": [{"name": "Zericxxn"}] }
                      }
                    },
                    {
                      "id": "JjLwInqn",
                      "title": "MALEMO (Super Slowed)",
                      "subtitle": "Zericxxn",
                      "more_info": {
                        "duration": "107",
                        "320kbps": "true",
                        "artistMap": { "primary_artists": [{"name": "Zericxxn"}] }
                      }
                    }
                  ]
                }
                """.trimIndent()
            ).build()
        )

        val match = client.findMatchingTrack(
            title = "MALEMO (Super Slowed)",
            artist = "Zericxxn",
            durationMs = 0L
        )
        assertNotNull(match)
        assertEquals("JjLwInqn", match?.id)
    }

    @Test
    fun `findMatchingTrack rejects wrong artist even when title and duration match`() = runBlocking {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """
                {
                  "results": [
                    {
                      "id": "wrong1",
                      "title": "Love Again",
                      "subtitle": "Meltt",
                      "more_info": {
                        "duration": "258",
                        "320kbps": "true",
                        "artistMap": { "primary_artists": [{"name": "Meltt"}] }
                      }
                    }
                  ]
                }
                """.trimIndent()
            ).build()
        )

        val match = client.findMatchingTrack(
            title = "Love Again",
            artist = "Dua Lipa",
            durationMs = 258_000L
        )
        assertNull(match)
    }

    @Test
    fun `resolveStreamUrl exchanges encrypted_media_url via generateAuthToken without local DES`() = runBlocking {
        val signedUrl = server.url("/871/track_320.mp4?Expires=1799999999&Signature=abc").toString()
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """
                {
                  "rjkrTnma": {
                    "song": "Kesariya",
                    "more_info": {
                      "320kbps": "true",
                      "encrypted_media_url": "abc+def/ghi=,other"
                    }
                  }
                }
                """.trimIndent()
            ).build()
        )
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """
                {
                  "status": "success",
                  "type": "mp4",
                  "auth_url": "$signedUrl"
                }
                """.trimIndent()
            ).build()
        )

        val resolved = client.resolveStreamUrl("rjkrTnma", "HIGH")
        assertEquals(signedUrl, resolved)
        assertEquals(320_000, JioSaavnClient.getCachedFormat("rjkrTnma")?.bitrate)

        val detailsRequest = server.takeRequest()
        assertEquals("song.getDetails", detailsRequest.url.queryParameter("__call"))
        assertEquals("rjkrTnma", detailsRequest.url.queryParameter("pids"))

        val authRequest = server.takeRequest()
        assertEquals("song.generateAuthToken", authRequest.url.queryParameter("__call"))
        assertEquals("abc+def/ghi=", authRequest.url.queryParameter("url"))
        assertEquals("320", authRequest.url.queryParameter("bitrate"))
    }

    @Test
    fun `resolveStreamUrl requests bitrate 128 for NORMAL on 320-capable tracks and fails on error status`() = runBlocking {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """
                {
                  "song128": {
                    "320kbps": "true",
                    "encrypted_media_url": "encValue=="
                  }
                }
                """.trimIndent()
            ).build()
        )
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """
                {
                  "status": "failure"
                }
                """.trimIndent()
            ).build()
        )

        assertNull(client.resolveStreamUrl("song128", "NORMAL"))
        server.takeRequest()
        val authRequest = server.takeRequest()
        assertEquals("128", authRequest.url.queryParameter("bitrate"))
    }

    @Test
    fun `toPermanentCdnUrl normalizes signed web saavncdn links and ignores unrelated hosts`() {
        assertEquals(
            "https://aac.saavncdn.com/871/c2febd353f3a076a406fa37510f31f9f_320.mp4",
            JioSaavnClient.toPermanentCdnUrl(
                "https://web.saavncdn.com/871/c2febd353f3a076a406fa37510f31f9f_320.mp4?Expires=123&Signature=xyz"
            )
        )
        assertNull(JioSaavnClient.toPermanentCdnUrl("https://example.com/audio_320.mp4"))
    }
}
