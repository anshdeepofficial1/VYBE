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

class EchoAudioExtensionClientTest {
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
    fun `resolves verified FLAC stream and parses header telemetry`() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"tracks":[{"id":"t1","title":"Starboy","artist":"The Weeknd","duration":230}]}""")
                .build()
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"url":"$baseUrl/audio/starboy.flac","codec":"flac"}""")
                .build()
        )
        val flacHeader = LosslessStreamSupportTest.buildFlacHeader(
            sampleRateHz = 96_000,
            channels = 2,
            bitsPerSample = 24,
            totalSamples = 96_000L * 230L
        )
        server.enqueue(
            MockResponse.Builder()
                .code(206)
                .addHeader("Content-Type", "audio/flac")
                .addHeader("Content-Range", "bytes 0-63/46000000")
                .body(Buffer().write(flacHeader))
                .build()
        )

        val client = EchoAudioExtensionClient(client = OkHttpClient(), requireHttps = false)
        val verified = client.resolve(baseUrl, sampleSong(), "LOSSLESS")

        assertNotNull(verified)
        assertEquals("FLAC", verified!!.codec)
        assertEquals(96_000, verified.sampleRate)
        assertEquals(24, verified.bitDepth)
    }

    @Test
    fun `rejects HTML error payloads posing as lossless streams`() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"tracks":[{"id":"t1","title":"Starboy","artist":"The Weeknd","duration":230}]}""")
                .build()
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"url":"$baseUrl/audio/error.html"}""")
                .build()
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "text/html")
                .body("<html>not found</html>")
                .build()
        )

        val client = EchoAudioExtensionClient(client = OkHttpClient(), requireHttps = false)
        assertNull(client.resolve(baseUrl, sampleSong(), "LOSSLESS"))
    }

    private fun sampleSong() = StreamingSong(
        id = "YOUTUBE_MUSIC::starboy",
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
