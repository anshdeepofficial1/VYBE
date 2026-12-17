package chromahub.rhythm.app.features.streaming.data.provider

import chromahub.rhythm.app.core.domain.model.SourceType
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ArcodHiFiClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `resolves CD FLAC fallback when Hi-Res quality returns 404 and verifies STREAMINFO`() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "success": true,
                      "data": {
                        "tracks": {
                          "items": [
                            {
                              "id": 36681010,
                              "title": "Starboy",
                              "duration": 230,
                              "streamable": true,
                              "performer": { "name": "The Weeknd" }
                            }
                          ]
                        }
                      }
                    }
                    """.trimIndent()
                )
                .build()
        )
        // quality=27 misses, falls back cleanly to quality=6
        server.enqueue(MockResponse.Builder().code(404).body("{}").build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"url":"$baseUrl/v2/stream/play?t=abc","mimeType":"audio/flac","quality":6}""")
                .build()
        )
        val flacBytes = LosslessStreamSupportTest.buildFlacHeader(
            sampleRateHz = 44_100,
            channels = 2,
            bitsPerSample = 16,
            totalSamples = 44_100L * 230L
        )
        server.enqueue(
            MockResponse.Builder()
                .code(206)
                .addHeader("Content-Type", "audio/flac")
                .addHeader("Content-Range", "bytes 0-63/23180832")
                .body(Buffer().write(flacBytes))
                .build()
        )

        val client = ArcodHiFiClient(
            apiBaseUrl = baseUrl,
            enforceStreamHost = false,
            client = OkHttpClient()
        )
        val result = client.resolve(sampleSong(), preferHiRes = true)

        assertNotNull(result)
        assertEquals("FLAC", result!!.codec)
        assertEquals(44_100, result.sampleRate)
        assertEquals(16, result.bitDepth)
        assertTrue(result.isLossless)
        assertTrue(result.url.endsWith("/v2/stream/play?t=abc"))

        assertEquals("qobuz", server.takeRequest().url.queryParameter("source"))
        assertEquals("27", server.takeRequest().url.queryParameter("quality"))
        assertEquals("6", server.takeRequest().url.queryParameter("quality"))
    }

    @Test
    fun `circuit breaker honors 429 Retry-After immediately and recovers after cooldown`() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "60").build())
        server.enqueue(MockResponse.Builder().code(200).body("""{"success":true,"data":{"tracks":{"items":[]}}}""").build())

        var now = 10_000L
        val client = ArcodHiFiClient(
            apiBaseUrl = baseUrl,
            enforceStreamHost = false,
            clock = { now },
            client = OkHttpClient()
        )

        assertNull(client.resolve(sampleSong()))
        assertTrue(client.isCoolingDown())
        // Call during cooldown is skipped without touching network
        assertNull(client.resolve(sampleSong()))
        assertEquals(1, server.requestCount)

        // After Retry-After elapses, requests resume normally
        now += 61_000L
        assertNull(client.resolve(sampleSong()))
        assertEquals(2, server.requestCount)
    }

    private fun sampleSong() = StreamingSong(
        id = "YOUTUBE_MUSIC::3_4_4",
        title = "Starboy",
        artist = "The Weeknd",
        album = "Starboy",
        duration = 230_000L,
        artworkUri = null,
        sourceType = SourceType.YOUTUBE_MUSIC,
        streamingUrl = null,
        previewUrl = null
    )
}
