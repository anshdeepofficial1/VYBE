package chromahub.rhythm.app.features.streaming.data.provider

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QobuzClientTest {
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
    fun `blank credential triples disable qobuz immediately`() {
        val client = client(listOf(QobuzClient.Credentials("", "", "")))
        assertFalse(client.isConfigured())
    }

    @Test
    fun `file url signatures match verified qbdlx vectors`() {
        val client = client(emptyList())
        val secret = "abb21364945c0583309667d13ca3d93a"

        assertEquals(
            "013c10042c5e15ca5f1d85610bdd62ad",
            client.signGetFileUrl(1_782_781_652L, 2_841_459L, 27, secret)
        )
        assertEquals(
            "ff083dedd464374d86affbb22daeae01",
            client.signGetFileUrl(1_782_781_565L, 3_144_087L, 6, secret)
        )
    }

    @Test
    fun `search rotates from rejected credential in the same request`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).body("{\"message\":\"bad token\"}").build())
        server.enqueue(MockResponse.Builder().code(200).body(searchResponse()).build())

        val client = client(
            listOf(
                QobuzClient.Credentials("old-app", "old-secret", "dead-token"),
                QobuzClient.Credentials("live-app", "live-secret", "live-token")
            )
        )

        val tracks = client.searchTracks("Veezha Veera", limit = 5)

        assertEquals(1, tracks.size)
        assertEquals("Veezha Veera (From O.M: Operation Mole)", tracks.single().title)
        assertEquals("old-app", server.takeRequest().headers["X-App-Id"])
        assertEquals("live-app", server.takeRequest().headers["X-App-Id"])
    }

    @Test
    fun `stream resolution reuses credential that found the track`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body(searchResponse()).build())
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """
                {
                  "url":"https://media.example/veezha.flac?etsp=4102444800",
                  "format_id":27,
                  "bit_depth":24,
                  "sampling_rate":48.0,
                  "sample":false,
                  "restrictions":[]
                }
                """.trimIndent()
            ).build()
        )
        val credentials = QobuzClient.Credentials("paired-app", "paired-secret", "paired-token")
        val client = client(listOf(credentials))

        val track = client.searchTracks("Veezha Veera").single()
        val stream = client.resolveStreamUrl(track.id, QobuzClient.FORMAT_FLAC_HI_RES_192)

        assertNotNull(stream)
        assertEquals(24, stream?.bitDepth)
        assertEquals(48_000, stream?.sampleRateHz)
        assertTrue(stream?.url?.endsWith("veezha.flac?etsp=4102444800") == true)
        server.takeRequest()
        val streamRequest = server.takeRequest()
        assertEquals("paired-app", streamRequest.headers["X-App-Id"])
        assertEquals("paired-token", streamRequest.headers["X-User-Auth-Token"])
        assertEquals("paired-app", streamRequest.url.queryParameter("app_id"))
        assertTrue(streamRequest.url.queryParameter("request_sig").orEmpty().isNotBlank())
    }

    @Test
    fun `preview-only credential is rejected and next paired credential is used`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body(searchResponse()).build())
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"url":"https://media.example/preview.mp3","format_id":5,"sample":true,"restrictions":[]}"""
            ).build()
        )
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """
                {
                  "url":"https://media.example/full.flac?etsp=4102444800",
                  "format_id":27,
                  "bit_depth":24,
                  "sampling_rate":96.0,
                  "sample":false,
                  "restrictions":[]
                }
                """.trimIndent()
            ).build()
        )
        val client = client(
            listOf(
                QobuzClient.Credentials("preview-app", "preview-secret", "preview-token"),
                QobuzClient.Credentials("full-app", "full-secret", "full-token")
            )
        )

        val track = client.searchTracks("Veezha Veera").single()
        val stream = client.resolveStreamUrl(track.id, QobuzClient.FORMAT_FLAC_HI_RES_192)

        assertNotNull(stream)
        assertEquals(24, stream?.bitDepth)
        assertEquals(96_000, stream?.sampleRateHz)
        assertTrue(stream?.url?.contains("full.flac") == true)
        server.takeRequest() // search
        assertEquals("preview-app", server.takeRequest().headers["X-App-Id"])
        assertEquals("full-app", server.takeRequest().headers["X-App-Id"])
    }

    @Test
    fun `matching accepts exact song with soundtrack suffix and extra credited artist`() {
        val client = client(emptyList())
        val confidence = client.scoreCandidate(
            queryTitle = "Veezha Veera",
            queryArtist = "Sai Abhyankkar, Tippu",
            queryIsrc = null,
            queryDurationMs = 239_000,
            cand = QobuzClient.QobuzTrack(
                id = 42,
                title = "Veezha Veera (From O.M: Operation Mole)",
                artist = "Sai Abhyankkar, Tippu, Arun Srinivasan",
                album = "O.M: Operation Mole",
                isrc = null,
                durationSec = 236,
                streamable = true,
                maxBitDepth = 24,
                maxSampleRateKhz = 48f,
                artworkUrl = null
            )
        )
        assertTrue(confidence >= 0.9f)
    }

    @Test
    fun `testCredentials verifies FLAC stream resolution against MockWebServer`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body(searchResponse()).build())
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"url":"https://cdn.example/track.flac?etsp=1893456000","format_id":6,"bit_depth":16,"sampling_rate":44.1,"sample":false}"""
            ).build()
        )
        val result = client(emptyList()).testCredentials("123456", "secret123", "tok_ok")
        assertTrue(result.isSuccess)
    }

    private fun client(credentials: List<QobuzClient.Credentials>): QobuzClient = QobuzClient(
        credentialsProvider = { credentials },
        httpClient = OkHttpClient.Builder().build(),
        baseUrl = server.url("/").toString().removeSuffix("/"),
        warningLogger = {},
        infoLogger = {}
    )

    private fun searchResponse(): String =
        """
        {
          "tracks": {
            "items": [{
              "id": 42,
              "title": "Veezha Veera (From O.M: Operation Mole)",
              "performer": {"name": "Sai Abhyankkar, Tippu, Arun Srinivasan"},
              "album": {"title": "O.M: Operation Mole", "image": {"large": "https://img.example/cover.jpg"}},
              "duration": 236,
              "streamable": true,
              "maximum_bit_depth": 24,
              "maximum_sampling_rate": 48.0
            }]
          }
        }
        """.trimIndent()
}
