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
}
