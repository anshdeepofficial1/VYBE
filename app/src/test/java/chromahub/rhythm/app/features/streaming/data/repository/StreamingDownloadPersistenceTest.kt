/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.data.repository

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import chromahub.rhythm.app.core.domain.model.SourceType
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import chromahub.rhythm.app.features.streaming.presentation.screens.buildStreamingMetadataIndex
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.StringReader
import java.io.StringWriter
import java.util.concurrent.ConcurrentHashMap

class StreamingDownloadPersistenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `writeDownloadedSongs and readDownloadedSongs round-trip without reflection`() {
        val original = listOf(
            StreamingSong(
                id = "YOUTUBE_MUSIC::k57_aujla",
                title = "57",
                artist = "Karan Aujla",
                album = "Making Memories",
                duration = 198_000L,
                artworkUri = "file:///data/user/0/app/files/streaming_downloads/YOUTUBE_MUSIC__k57_aujla_art.jpg",
                sourceType = SourceType.YOUTUBE_MUSIC,
                streamingUrl = "file:///data/user/0/app/files/streaming_downloads/YOUTUBE_MUSIC__k57_aujla.m4a",
                previewUrl = null,
                isExplicit = false,
                popularity = 95,
                releaseDate = "2026",
                isPlayable = true,
                externalId = "k57_aujla",
                albumId = "YOUTUBE_MUSIC::album_mm",
                albumArtist = "Karan Aujla",
                isrc = "IN1234567890",
                isFavorite = true,
                trackNumber = 3,
                year = 2026,
                genre = "Punjabi Pop",
                bitrate = 256,
                sampleRate = 44_100,
                channels = 2,
                codec = "M4A",
                artistNames = listOf("Karan Aujla", "Ikky")
            ),
            StreamingSong(
                id = "JIOSAAVN::52_bars",
                title = "52 Bars",
                artist = "Karan Aujla",
                album = "Four You",
                duration = 214_000L,
                artworkUri = "https://example.com/art.jpg",
                sourceType = SourceType.JIOSAAVN,
                streamingUrl = "file:///data/user/0/app/files/streaming_downloads/JIOSAAVN__52_bars.m4a",
                previewUrl = null,
                codec = "AAC",
                artistNames = listOf("Karan Aujla")
            )
        )

        val writer = StringWriter()
        CatalogCacheCodec.writeDownloadedSongs(writer, original)
        val decoded = CatalogCacheCodec.readDownloadedSongs(StringReader(writer.toString()))

        assertEquals(2, decoded.size)
        assertEquals(original[0].id, decoded[0].id)
        assertEquals("57", decoded[0].title)
        assertEquals("Karan Aujla", decoded[0].artist)
        assertEquals(SourceType.YOUTUBE_MUSIC, decoded[0].sourceType)
        assertEquals(original[0].streamingUrl, decoded[0].streamingUrl)
        assertEquals(listOf("Karan Aujla", "Ikky"), decoded[0].artistNames)
        assertEquals(256, decoded[0].bitrate)
        assertEquals("M4A", decoded[0].codec)

        assertEquals(original[1].id, decoded[1].id)
        assertEquals(SourceType.JIOSAAVN, decoded[1].sourceType)
        assertEquals("52 Bars", decoded[1].title)
    }

    @Test
    fun `readDownloadedSongs supports legacy full-key Gson format and malformed fields`() {
        val legacyJson = """
            [
              {
                "id": "YOUTUBE_MUSIC::diljit_01",
                "title": "Lover",
                "artist": "Diljit Dosanjh",
                "album": "MoonChild Era",
                "duration": 190000,
                "sourceType": "YOUTUBE_MUSIC",
                "streamingUrl": "file:///tmp/diljit.m4a",
                "popularity": "not_an_int",
                "artistNames": ["Diljit Dosanjh"]
              },
              null
            ]
        """.trimIndent()

        val decoded = CatalogCacheCodec.readDownloadedSongs(StringReader(legacyJson))

        assertEquals(1, decoded.size)
        val song = decoded.first()
        assertEquals("YOUTUBE_MUSIC::diljit_01", song.id)
        assertEquals("Lover", song.title)
        assertEquals("Diljit Dosanjh", song.artist)
        assertEquals(SourceType.YOUTUBE_MUSIC, song.sourceType)
        assertNull(song.popularity)
        assertEquals(listOf("Diljit Dosanjh"), song.artistNames)
    }

    @Test
    fun `writeCacheIndexEntries and readCacheIndexEntries round-trip safely`() {
        val song = StreamingSong(
            id = "YOUTUBE_MUSIC::cached_01",
            title = "G.O.A.T.",
            artist = "Diljit Dosanjh",
            album = "G.O.A.T.",
            duration = 223_000L,
            artworkUri = null,
            sourceType = SourceType.YOUTUBE_MUSIC,
            streamingUrl = null,
            previewUrl = null
        )
        val entries = listOf(StreamingCacheIndex.Entry(song = song, cachedAt = 1_765_000_000_000L))

        val writer = StringWriter()
        CatalogCacheCodec.writeCacheIndexEntries(writer, entries)
        val decoded = CatalogCacheCodec.readCacheIndexEntries(StringReader(writer.toString()))

        assertEquals(1, decoded.size)
        assertEquals(1_765_000_000_000L, decoded.first().cachedAt)
        assertEquals("YOUTUBE_MUSIC::cached_01", decoded.first().song.id)
        assertEquals("G.O.A.T.", decoded.first().song.title)
        assertTrue(decoded.first().song.artist == "Diljit Dosanjh")
    }

    @Test
    fun `ResolvedPlaybackFormat preserves requestUserAgent and clientName`() {
        val songId = "YOUTUBE_MUSIC::dl_test_01"
        chromahub.rhythm.app.features.streaming.data.provider.ResolvedPlaybackFormat.forget(songId)
        chromahub.rhythm.app.features.streaming.data.provider.ResolvedPlaybackFormat.record(
            songId = songId,
            bitrate = 160_000,
            sampleRate = 48_000,
            codec = "Opus",
            bitDepth = 16,
            provider = "YouTube Music",
            isLossless = false,
            requestUserAgent = "com.google.ios.youtube/1.02 (RealityDevice17,1; U; visionOS 2_3)",
            clientName = "VISIONOS_1.02"
        )
        val entry = chromahub.rhythm.app.features.streaming.data.provider.ResolvedPlaybackFormat.get(songId)
        assertEquals("YouTube Music", entry?.provider)
        assertEquals("com.google.ios.youtube/1.02 (RealityDevice17,1; U; visionOS 2_3)", entry?.requestUserAgent)
        assertEquals("VISIONOS_1.02", entry?.clientName)
        chromahub.rhythm.app.features.streaming.data.provider.ResolvedPlaybackFormat.forget(songId)
    }

    @Test
    fun `StreamingMusicRepositoryImpl reloads non-mp3 and orphaned downloads across restarts`() = runBlocking {
        val rootDir = tempFolder.newFolder("app_data")
        val fakeContext = TestRepositoryContext(rootDir)
        val downloadsDir = File(fakeContext.filesDir, "streaming_downloads").apply { mkdirs() }

        val m4aFile = File(downloadsDir, "YOUTUBE_MUSIC__track_57.m4a").apply {
            writeBytes(ByteArray(16_384) { 0x42 })
        }
        val flacFile = File(downloadsDir, "JIOSAAVN__track_flac.flac").apply {
            writeBytes(ByteArray(24_576) { 0x24 })
        }
        val orphanOpusFile = File(downloadsDir, "YOUTUBE_MUSIC__orphan_99.opus").apply {
            writeBytes(ByteArray(12_288) { 0x11 })
        }

        val initialSongs = listOf(
            StreamingSong(
                id = "YOUTUBE_MUSIC::track_57",
                title = "57",
                artist = "Karan Aujla",
                album = "Making Memories",
                duration = 198_000L,
                artworkUri = null,
                sourceType = SourceType.YOUTUBE_MUSIC,
                streamingUrl = m4aFile.toURI().toString(),
                previewUrl = null,
                codec = "M4A"
            ),
            StreamingSong(
                id = "JIOSAAVN::track_flac",
                title = "Softly",
                artist = "Karan Aujla",
                album = "Making Memories",
                duration = 171_000L,
                artworkUri = null,
                sourceType = SourceType.JIOSAAVN,
                streamingUrl = flacFile.toURI().toString(),
                previewUrl = null,
                codec = "FLAC"
            )
        )
        File(downloadsDir, "downloaded_songs.json").bufferedWriter(Charsets.UTF_8).use { writer ->
            CatalogCacheCodec.writeDownloadedSongs(writer, initialSongs)
        }

        val repoInstance1 = StreamingMusicRepositoryImpl(fakeContext)
        val loadedFirstRestart = repoInstance1.getDownloadedSongs().first()
        assertEquals(3, loadedFirstRestart.size)
        assertTrue(loadedFirstRestart.any { it.id == "YOUTUBE_MUSIC::track_57" && it.title == "57" })
        assertTrue(loadedFirstRestart.any { it.id == "JIOSAAVN::track_flac" && it.title == "Softly" })
        assertTrue(loadedFirstRestart.any { it.id == "YOUTUBE_MUSIC::orphan_99" })
        assertTrue(File(downloadsDir, ".nomedia").exists())

        val repoInstance2 = StreamingMusicRepositoryImpl(fakeContext)
        val loadedSecondRestart = repoInstance2.getDownloadedSongs().first()
        assertEquals(3, loadedSecondRestart.size)

        // Verify downloaded song index persists offline and survives catalog cache clearing/reloading
        val cachedBeforeDelete = repoInstance2.getSongById("YOUTUBE_MUSIC::track_57")
        assertTrue(cachedBeforeDelete != null)

        // Offline lyrics with special characters in ID load via safeDownloadId
        val specialId = "SUBSONIC::track?123"
        File(downloadsDir, "SUBSONIC__track_123.lrc").writeText("[00:01.00]Offline lyric line", Charsets.UTF_8)
        val offlineLyrics = repoInstance2.getLyrics(specialId, "Artist", "Title")
        assertTrue(offlineLyrics?.syncedLyrics?.contains("Offline lyric line") == true)

        assertTrue(repoInstance2.removeDownload("YOUTUBE_MUSIC::track_57"))
        assertFalse(m4aFile.exists())
        assertTrue(flacFile.exists())
        assertTrue(orphanOpusFile.exists())

        val repoInstance3 = StreamingMusicRepositoryImpl(fakeContext)
        val remainingAfterDelete = repoInstance3.getDownloadedSongs().first()
        assertEquals(2, remainingAfterDelete.size)
        assertFalse(remainingAfterDelete.any { it.id == "YOUTUBE_MUSIC::track_57" })
        assertTrue(remainingAfterDelete.any { it.id == "JIOSAAVN::track_flac" })
        assertTrue(remainingAfterDelete.any { it.id == "YOUTUBE_MUSIC::orphan_99" })
    }

    @Test
    fun `StreamingCacheIndex persists and reloads entries across fresh instances`() {
        val rootDir = tempFolder.newFolder("cache_idx_data")
        val fakeContext = TestRepositoryContext(rootDir)
        val song = StreamingSong(
            id = "YOUTUBE_MUSIC::persist_cache_01",
            title = "57",
            artist = "Karan Aujla",
            album = "Making Memories",
            duration = 198_000L,
            artworkUri = null,
            sourceType = SourceType.YOUTUBE_MUSIC,
            streamingUrl = null,
            previewUrl = null
        )

        val idx1 = StreamingCacheIndex(fakeContext)
        idx1.record(song)

        val idx2 = StreamingCacheIndex(fakeContext)
        val reloaded = idx2.song("YOUTUBE_MUSIC::persist_cache_01")
        assertTrue(reloaded != null)
        assertEquals("57", reloaded?.title)
        assertEquals("Karan Aujla", reloaded?.artist)
    }

    @Test
    fun `buildStreamingMetadataIndex prioritizes offline local downloaded track over remote entry`() {
        val remoteTrack = StreamingSong(
            id = "YOUTUBE_MUSIC::offline_pref",
            title = "57",
            artist = "Karan Aujla",
            album = "Making Memories",
            duration = 198_000L,
            artworkUri = "https://example.com/cover.jpg",
            sourceType = SourceType.YOUTUBE_MUSIC,
            streamingUrl = null,
            previewUrl = null,
            codec = "Opus"
        )
        val downloadedTrack = remoteTrack.copy(
            streamingUrl = "file:///data/user/0/app/files/streaming_downloads/YOUTUBE_MUSIC__offline_pref.m4a",
            artworkUri = "file:///data/user/0/app/files/streaming_downloads/art.jpg"
        )

        val index = buildStreamingMetadataIndex(
            songs = listOf(remoteTrack, downloadedTrack),
            albums = emptyList()
        )
        val resolved = index.songsById["YOUTUBE_MUSIC::offline_pref"]
        assertEquals(downloadedTrack.streamingUrl, resolved?.streamingUrl)
        assertEquals(downloadedTrack.artworkUri, resolved?.artworkUri)
    }

    private class TestRepositoryContext(private val rootDir: File) : ContextWrapper(null) {
        private val filesDirectory = File(rootDir, "files").apply { mkdirs() }
        private val cacheDirectory = File(rootDir, "cache").apply { mkdirs() }
        private val prefsByName = ConcurrentHashMap<String, InMemorySharedPreferences>()

        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = filesDirectory
        override fun getCacheDir(): File = cacheDirectory
        override fun getPackageName(): String = "com.vybe.musicplayer.test"
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            return prefsByName.computeIfAbsent(name ?: "default") { InMemorySharedPreferences() }
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val values = ConcurrentHashMap<String, Any?>()
        private val listeners = ConcurrentHashMap.newKeySet<SharedPreferences.OnSharedPreferenceChangeListener>()

        override fun getAll(): MutableMap<String, *> = HashMap(values)
        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = key != null && values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) pending[key] = values?.toSet()
            }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) values.clear()
                val changed = mutableListOf<String>()
                pending.forEach { (k, v) ->
                    if (v == null) values.remove(k) else values[k] = v
                    changed.add(k)
                }
                changed.forEach { key ->
                    listeners.forEach { it.onSharedPreferenceChanged(this@InMemorySharedPreferences, key) }
                }
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            if (listener != null) listeners.add(listener)
        }

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            if (listener != null) listeners.remove(listener)
        }
    }
}
