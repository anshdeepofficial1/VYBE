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
import org.junit.Before
import org.junit.Test
import java.util.Base64

class HiFiApiClientTest {
    private lateinit var failingServer: MockWebServer
    private lateinit var healthyServer: MockWebServer

    @Before
    fun setUp() {
        failingServer = MockWebServer().apply { start() }
        healthyServer = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        failingServer.close()
        healthyServer.close()
    }

    @Test
    fun `fails over to healthy instance and skips DASH manifest in favor of direct BTS FLAC`() = runBlocking {
        val deadUrl = failingServer.url("/").toString().trimEnd('/')
        val liveUrl = healthyServer.url("/").toString().trimEnd('/')

        failingServer.enqueue(MockResponse.Builder().code(503).body("upstream down").build())

        healthyServer.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "version": "2.6",
                      "data": {
                        "items": [
                          {
                            "id": 427520487,
                            "title": "Azizam",
                            "duration": 162,
                            "allowStreaming": true,
                            "streamReady": true,
                            "artist": { "name": "Ed Sheeran" }
                          }
                        ]
                      }
                    }
                    """.trimIndent()
                )
                .build()
        )
        // HI_RES_LOSSLESS returns DASH manifest -> skipped cleanly
        healthyServer.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "version": "2.0",
                      "data": {
                        "manifestMimeType": "application/dash+xml",
                        "manifest": "PD94bWw+PC9NUEQ+"
                      }
                    }
                    """.trimIndent()
                )
                .build()
        )
        val btsPayload = Base64.getEncoder().encodeToString(
            """{"mimeType":"audio/flac","encryptionType":"NONE","urls":["$liveUrl/media/track.flac"]}"""
                .toByteArray(Charsets.UTF_8)
        )
        healthyServer.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "version": "2.0",
                      "data": {
                        "manifestMimeType": "application/vnd.tidal.bts",
                        "manifest": "$btsPayload",
                        "bitDepth": 16,
                        "sampleRate": 44100
                      }
                    }
                    """.trimIndent()
                )
                .build()
        )
        val flacHeader = LosslessStreamSupportTest.buildFlacHeader(
            sampleRateHz = 44_100,
            channels = 2,
            bitsPerSample = 16,
            totalSamples = 44_100L * 162L
        )
        healthyServer.enqueue(
            MockResponse.Builder()
                .code(206)
                .addHeader("Content-Type", "audio/flac")
                .addHeader("Content-Range", "bytes 0-63/18200000")
                .body(Buffer().write(flacHeader))
                .build()
        )

        val client = HiFiApiClient(client = OkHttpClient(), requireHttps = false)
        val resolved = client.resolveAcrossInstances(
            instanceUrls = listOf(deadUrl, liveUrl),
            song = sampleSong(),
            preferHiRes = true
        )

        assertNotNull(resolved)
        assertEquals("FLAC", resolved!!.codec)
        assertEquals(44_100, resolved.sampleRate)
        assertEquals(16, resolved.bitDepth)
        assertEquals("$liveUrl/media/track.flac", resolved.url)
    }

    @Test
    fun `rejects encrypted manifests`() = runBlocking {
        val liveUrl = healthyServer.url("/").toString().trimEnd('/')
        healthyServer.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "data": {
                        "items": [
                          {
                            "id": 11,
                            "title": "Azizam",
                            "duration": 162,
                            "artist": { "name": "Ed Sheeran" }
                          }
                        ]
                      }
                    }
                    """.trimIndent()
                )
                .build()
        )
        val encryptedManifest = Base64.getEncoder().encodeToString(
            """{"mimeType":"audio/flac","encryptionType":"DRM_CTR","urls":["$liveUrl/media/track.flac"]}"""
                .toByteArray(Charsets.UTF_8)
        )
        healthyServer.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"data":{"manifestMimeType":"application/vnd.tidal.bts","manifest":"$encryptedManifest"}}""")
                .build()
        )

        val client = HiFiApiClient(client = OkHttpClient(), requireHttps = false)
        val resolved = client.resolveAcrossInstances(listOf(liveUrl), sampleSong(), preferHiRes = false)
        assertNull(resolved)
    }

    private fun sampleSong() = StreamingSong(
        id = "YOUTUBE_MUSIC::azizam",
        title = "Azizam",
        artist = "Ed Sheeran",
        album = "Azizam",
        duration = 162_000L,
        artworkUri = null,
        sourceType = SourceType.YOUTUBE_MUSIC,
        streamingUrl = null,
        previewUrl = null
    )
}
