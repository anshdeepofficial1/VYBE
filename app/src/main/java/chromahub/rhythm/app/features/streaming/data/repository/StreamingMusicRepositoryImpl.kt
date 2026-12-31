/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.data.repository

import android.net.ConnectivityManager
import android.net.NetworkCapabilities

import android.content.Context
import android.util.Log
import chromahub.rhythm.app.BuildConfig
import java.util.concurrent.ConcurrentHashMap
import java.util.Locale
import kotlinx.coroutines.withTimeoutOrNull
import chromahub.rhythm.app.core.domain.model.AlbumItem
import chromahub.rhythm.app.core.domain.model.ArtistItem
import chromahub.rhythm.app.core.domain.model.PlayableItem
import chromahub.rhythm.app.core.domain.model.PlaylistItem
import chromahub.rhythm.app.core.domain.model.SourceType
import chromahub.rhythm.app.core.utils.NetworkUtils
import chromahub.rhythm.app.features.streaming.data.provider.JellyfinApiClient
import chromahub.rhythm.app.features.streaming.data.provider.ArcodHiFiClient
import chromahub.rhythm.app.features.streaming.data.provider.EchoAudioExtensionClient
import chromahub.rhythm.app.features.streaming.data.provider.HiFiApiClient
import com.zionhuang.innertube.models.YouTubeClient
import chromahub.rhythm.app.features.streaming.data.provider.JioSaavnClient
import chromahub.rhythm.app.features.streaming.data.provider.LosslessMediaProbe
import chromahub.rhythm.app.features.streaming.data.provider.LosslessTrackMatcher
import chromahub.rhythm.app.features.streaming.data.provider.PlaybackResolutionTrace
import chromahub.rhythm.app.features.streaming.data.provider.QobuzClient
import chromahub.rhythm.app.features.streaming.data.provider.ResolvedPlaybackFormat
import chromahub.rhythm.app.features.streaming.data.provider.StreamingPlaybackMetadata
import chromahub.rhythm.app.features.streaming.data.provider.ProviderConnectionResult
import chromahub.rhythm.app.features.streaming.data.provider.ProviderAlbum
import chromahub.rhythm.app.features.streaming.data.provider.ProviderArtist
import chromahub.rhythm.app.features.streaming.data.provider.ProviderPlaylist
import chromahub.rhythm.app.features.streaming.data.provider.ProviderSong
import chromahub.rhythm.app.features.streaming.data.provider.SubsonicApiClient
import chromahub.rhythm.app.features.streaming.data.provider.UserTrustManager
import chromahub.rhythm.app.features.streaming.data.provider.YouTubeMusicAccount
import chromahub.rhythm.app.features.streaming.data.provider.YouTubeMusicClient
import chromahub.rhythm.app.features.streaming.domain.model.BrowseCategory
import chromahub.rhythm.app.features.streaming.domain.model.StreamingAlbum
import chromahub.rhythm.app.features.streaming.domain.model.StreamingArtist
import chromahub.rhythm.app.features.streaming.domain.model.StreamingHomeSection
import chromahub.rhythm.app.features.streaming.domain.model.StreamingExploreBundle
import chromahub.rhythm.app.features.streaming.domain.model.StreamingPlaylist
import chromahub.rhythm.app.features.streaming.domain.model.StreamingServiceId
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import chromahub.rhythm.app.features.streaming.domain.repository.StreamingMusicRepository
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.LyricsData
import chromahub.rhythm.app.network.NetworkClient
import chromahub.rhythm.app.network.DeezerApiService
import android.net.Uri
import chromahub.rhythm.app.features.streaming.infrastructure.notification.StreamingNotificationManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import chromahub.rhythm.app.util.ArtistSeparator
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.drop

/**
 * Data model for persisting the streaming catalog to disk.
 */
data class StreamingCatalogCache(
    val serviceId: String,
    val songs: List<StreamingSong> = emptyList(),
    val albums: List<StreamingAlbum> = emptyList(),
    val artists: List<StreamingArtist> = emptyList(),
    val playlists: List<StreamingPlaylist> = emptyList(),
    val homeSections: List<StreamingHomeSection> = emptyList(),
    val likedSongIds: List<String> = emptyList(),
    val followedArtistIds: List<String> = emptyList(),
    val lastSyncTimestamp: Long = 0L,
    /** Server library marker the songs were fetched under, or null if not known to be current. */
    val libraryMarker: String? = null
)

/**
 * Provider-backed implementation used by Rhythm GO mode.
 */
class StreamingMusicRepositoryImpl(
    private val context: Context
) : StreamingMusicRepository {

    data class ServiceConnectionInfo(
        val displayName: String,
        val serverUrl: String
    )

    private val appSettings = AppSettings.getInstance(context)

    private val subsonicClient = SubsonicApiClient(context)
    private val jellyfinClient = JellyfinApiClient(context)
    private val youtubeMusicClient = YouTubeMusicClient(context)
    private val jioSaavnClient = JioSaavnClient()
    private val qobuzClient = QobuzClient(credentialsProvider = {
        buildList {
            add(
                QobuzClient.Credentials(
                    appId = appSettings.qobuzAppId.value,
                    appSecret = appSettings.qobuzAppSecret.value,
                    userAuthToken = appSettings.qobuzUserAuthToken.value
                )
            )
            add(
                QobuzClient.Credentials(
                    appId = BuildConfig.QOBUZ_APP_ID,
                    appSecret = BuildConfig.QOBUZ_APP_SECRET,
                    userAuthToken = BuildConfig.QOBUZ_USER_AUTH_TOKEN
                )
            )
        }
    })
    private val echoAudioExtensionClient = EchoAudioExtensionClient()
    private val arcodHiFiClient = ArcodHiFiClient()
    private val hiFiApiClient = HiFiApiClient()
    private val streamingCacheIndex = StreamingCacheIndex(context)

    private data class ResolvedProviderAudio(
        val url: String,
        val bitrate: Int,
        val sampleRate: Int,
        val codec: String,
        val requestUserAgent: String = JioSaavnClient.USER_AGENT
    )

    private data class ProviderFailure(val provider: String, val expiresAtMs: Long)

    private data class CachedQobuzStream(
        val url: String,
        val expiresAtMs: Long,
        val bitrate: Int,
        val sampleRate: Int,
        val bitDepth: Int,
        val codec: String,
        val isLossless: Boolean,
        val requestUserAgent: String = QobuzClient.USER_AGENT
    )

    private data class CachedExternalStream(
        val url: String,
        val expiresAtMs: Long,
        val bitrate: Int,
        val sampleRate: Int,
        val bitDepth: Int,
        val codec: String,
        val provider: String,
        val isLossless: Boolean,
        val requestUserAgent: String
    )

    private val qobuzMisses = ConcurrentHashMap<String, Long>()
    @Volatile private var qobuzCredentialFingerprint = qobuzClient.configurationFingerprint()
    // Qobuz format 6 and 27 are different files. Keeping only a song-level cache could make a
    // later quality change reuse the previous FLAC variant.
    private val qobuzUrlCache = ConcurrentHashMap<String, CachedQobuzStream>()
    private val externalLosslessUrlCache = ConcurrentHashMap<String, CachedExternalStream>()
    private val arcodMisses = ConcurrentHashMap<String, Long>()
    private val hifiApiMisses = ConcurrentHashMap<String, Long>()
    private val echoMisses = ConcurrentHashMap<String, Long>()
    private val jioSaavnUrlCache = ConcurrentHashMap<String, ResolvedProviderAudio>()
    private val providerFailures = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()
    // A Qobuz miss can also be a temporary mobile-network or token-pool failure. Keeping it for
    // 30 minutes made a recovered connection look permanently broken, so retry after two minutes.
    private val QOBUZ_MISS_TTL_MS = 2 * 60 * 1000L
    private val streamingNotificationManager by lazy { StreamingNotificationManager(context) }

    private val songsFlow = MutableStateFlow<List<PlayableItem>>(emptyList())
    private val albumsFlow = MutableStateFlow<List<AlbumItem>>(emptyList())
    private val providerAlbumsFlow = MutableStateFlow<List<StreamingAlbum>>(emptyList())  // Keep provider albums separate
    private val artistsFlow = MutableStateFlow<List<ArtistItem>>(emptyList())
    private val playlistsFlow = MutableStateFlow<List<PlaylistItem>>(emptyList())

    private val likedSongsFlow = MutableStateFlow<List<StreamingSong>>(emptyList())
    private val followedArtistsFlow = MutableStateFlow<List<StreamingArtist>>(emptyList())
    private val savedAlbumsFlow = MutableStateFlow<List<StreamingAlbum>>(emptyList())
    private val downloadedSongsFlow = MutableStateFlow<List<StreamingSong>>(emptyList())
    private val _songMetadataUpdates = MutableSharedFlow<StreamingSong>(extraBufferCapacity = 32)
    val songMetadataUpdates: SharedFlow<StreamingSong> = _songMetadataUpdates.asSharedFlow()
    private val _homeSectionsUpdates = MutableSharedFlow<List<StreamingHomeSection>>(extraBufferCapacity = 8)
    val homeSectionsUpdates: SharedFlow<List<StreamingHomeSection>> = _homeSectionsUpdates.asSharedFlow()
    private val cacheHydrationMutex = Mutex()
    @Volatile
    private var lastCacheHydrationAtMs = 0L

    private val likedSongIds = linkedSetOf<String>()
    private val followedArtistIds = linkedSetOf<String>()
    private val savedAlbumIds = linkedSetOf<String>()
    private val followedPlaylistIds = linkedSetOf<String>()

    private val songCache = ConcurrentHashMap<String, StreamingSong>()
    // Starred songs from the provider (Subsonic getStarred2), so liked songs outside the synced
    // catalog still show and play.
    private val starredSongCache = ConcurrentHashMap<String, StreamingSong>()
    // Read from Default/IO dispatchers (catalog grouping, Deezer enrichment) and written from
    // several coroutines, so it must be thread-safe.
    private val artistArtworkCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    // Song ids JioSaavn could not match. Without this every replay of a non-JioSaavn song would
    // pay for a fresh search before playback starts. Entries expire so a later catalogue update
    // can still be picked up.
    private val jioSaavnMisses = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val providerAlbumCache = ConcurrentHashMap<String, StreamingAlbum>()
    @Volatile
    private var cachedHomeSections: List<StreamingHomeSection> = emptyList()

    private val downloadDirectory by lazy {
        java.io.File(context.filesDir, "streaming_downloads").apply {
            if (!exists()) {
                mkdirs()
            }
            java.io.File(this, ".nomedia").runCatching {
                if (!exists()) createNewFile()
            }
        }
    }

    // Deezer artist-image lookups: cached (memory + disk, with TTL) so each artist is looked up
    // once rather than on every catalog replace/merge; one enrichment pass runs at a time.
    private val deezerArtistImageCache by lazy {
        DeezerArtistImageCache(
            java.io.File(context.filesDir, "streaming_metadata/deezer_artist_images.json")
        )
    }
    private val deezerEnrichmentMutex = Mutex()
    @Volatile
    private var artistEnrichmentJob: Job? = null

    private val downloadedSongsMap = LinkedHashMap<String, StreamingSong>()
    private val downloadIndexLock = Any()
    private val inFlightDownloads = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<Boolean>>()
    private val activeDownloadProgressMap = ConcurrentHashMap<String, Float>()
    private val lastDownloadErrors = ConcurrentHashMap<String, String>()
    private val downloadProgressFlow = MutableStateFlow<Map<String, Float>>(emptyMap())

    override fun getLastDownloadError(songId: String): String? = lastDownloadErrors[songId]

    private fun publishDownloadProgress(songId: String, progress: Float?) {
        if (progress == null) {
            activeDownloadProgressMap.remove(songId)
        } else {
            activeDownloadProgressMap[songId] = progress
        }
        downloadProgressFlow.value = activeDownloadProgressMap.toMap()
    }
    private val downloadHttpClient by lazy {
        UserTrustManager.buildUserTrustingHttpClientBuilder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(35, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(240, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .connectionPool(okhttp3.ConnectionPool(8, 2, java.util.concurrent.TimeUnit.MINUTES))
            .build()
    }
    private val artworkDownloadHttpClient by lazy {
        UserTrustManager.buildUserTrustingHttpClientBuilder()
            .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }
    private val gson = com.google.gson.Gson()
    private val repositoryScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val catalogCacheWriter = CatalogCacheWriter()

    /**
     * A sync or start-up requests several saves within seconds (catalog, liked songs, playlists,
     * artist images); each rewrites the whole cache, tens of MB for a large library. Merge them.
     */
    private val catalogSaveCoalescer = SaveCoalescer(repositoryScope, delayMs = 3_000L)

    /** The catalog cache is loaded on IO, never where the repository is created (main thread). */
    private val initialCatalogLoad: BackgroundLoad

    /**
     * One catalog sync at a time: several triggers (start-up, network changes, screens) can
     * request one together, and a request that arrives during a sync joins it.
     */
    private val catalogSync = SingleFlight<List<StreamingSong>>()

    /** The cold-start library change check ([isCatalogOutdated]) runs once per process. */
    private val coldStartCatalogCheck = OnceGate()

    /** Skips rewriting the catalog cache when its content did not change. */
    private val catalogSaveFilter = CatalogSaveFilter()

    /**
     * Server library marker ([SubsonicApiClient.getLibraryMarker]) of the catalog in memory, or
     * null if that catalog is not known to match the server (partial fetch, scan running, etc.).
     */
    @Volatile
    private var catalogLibraryMarker: String? = null

    init {
        loadDownloadedSongsIndex()
        // Started here, once the fields the load uses are initialized.
        initialCatalogLoad = BackgroundLoad(repositoryScope) { loadCatalogCacheForActiveService() }
        repositoryScope.launch {
            initialCatalogLoad.await()
            repairCachedSongsImmediately()
            if (NetworkUtils.isNetworkAvailable(context) && !appSettings.offlineMode.value) {
                scheduleMissingCacheHydration()
            }
            // The current service was just loaded; reload only when it changes.
            appSettings.streamingService.drop(1).collect { serviceId ->
                loadCatalogCacheForActiveService(normalizeServiceId(serviceId))
            }
        }
    }

    override suspend fun awaitCatalogCacheLoaded() = initialCatalogLoad.await()

    private fun safeDownloadId(songId: String): String =
        songId.replace(":", "_")
            .replace("/", "_")
            .replace("\\", "_")
            .replace("?", "_")
            .replace("*", "_")
            .replace("|", "_")
            .replace("<", "_")
            .replace(">", "_")
            .replace("\"", "_")

    private fun legacySafeDownloadId(songId: String): String =
        songId.replace(":", "_").replace("/", "_").replace("\\", "_")

    private fun decodeSafeDownloadId(safeName: String): String? {
        streamingCacheIndex.songs.value.firstOrNull { cached ->
            safeDownloadId(cached.id) == safeName || legacySafeDownloadId(cached.id) == safeName
        }?.let { return it.id }
        for (prefix in listOf(
            StreamingServiceId.YOUTUBE_MUSIC,
            StreamingServiceId.JIOSAAVN,
            StreamingServiceId.SUBSONIC,
            StreamingServiceId.JELLYFIN
        )) {
            val token = "${prefix}__"
            if (safeName.startsWith(token, ignoreCase = true)) {
                return "${prefix}::" + safeName.substring(token.length)
            }
        }
        val splitIdx = safeName.indexOf("__")
        if (splitIdx > 0 && splitIdx + 2 < safeName.length) {
            return safeName.substring(0, splitIdx) + "::" + safeName.substring(splitIdx + 2)
        }
        return null
    }

    private fun fileUriString(file: java.io.File): String =
        Uri.fromFile(file)?.toString() ?: file.toURI().toString()

    private fun resolveLocalFileFromUri(uriString: String?): java.io.File? {
        val raw = uriString?.trim().orEmpty()
        if (!raw.startsWith("file:", ignoreCase = true)) return null
        val path = runCatching { java.net.URI(raw).path }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: runCatching { Uri.parse(raw).path }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: raw.removePrefix("file://").removePrefix("file:")
        return path.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
    }

    private fun loadDownloadedSongsIndex() {
        synchronized(downloadIndexLock) {
            val reconciledList = mutableListOf<StreamingSong>()
            var hadUnexpectedError = false
            try {
                // Clean up abandoned .partial / .tmp files from crashed downloads
                downloadDirectory.listFiles()?.forEach { f ->
                    if (f.name.endsWith(".partial") || f.name.endsWith(".json.tmp")) {
                        f.delete()
                    }
                }

                val indexFile = java.io.File(downloadDirectory, "downloaded_songs.json")
                val backupFile = java.io.File(downloadDirectory, "downloaded_songs.json.bak")

                fun parseIndex(file: java.io.File): List<StreamingSong>? {
                    if (!file.exists() || file.length() == 0L) return null
                    return runCatching {
                        file.bufferedReader(Charsets.UTF_8).use { reader ->
                            CatalogCacheCodec.readDownloadedSongs(reader)
                        }
                    }.getOrNull()
                }

                val parsedPrimary = parseIndex(indexFile)
                val parsedBackup = if (parsedPrimary.isNullOrEmpty()) parseIndex(backupFile) else null
                val list = parsedPrimary?.takeIf { it.isNotEmpty() } ?: parsedBackup ?: emptyList()

                downloadedSongsMap.clear()
                list.forEach { song ->
                    runCatching {
                        @Suppress("USELESS_ELVIS")
                        val rawId = (song.id as String?).orEmpty()
                        if (rawId.isBlank()) return@runCatching
                        val directFile = getDownloadFile(rawId)
                        val file = if (directFile.exists() && directFile.length() > 0L) {
                            directFile
                        } else {
                            resolveLocalFileFromUri(song.streamingUrl)
                                ?.takeIf { it.exists() && it.length() > 0L }
                                ?: directFile
                        }
                        if (file.exists() && file.length() > 0L) {
                            val safeSongId = safeDownloadId(rawId)
                            val legacySongId = legacySafeDownloadId(rawId)
                            val songArtFile = java.io.File(downloadDirectory, "${safeSongId}_art.jpg")
                                .takeIf { it.exists() && it.length() > 0L }
                                ?: java.io.File(downloadDirectory, "${legacySongId}_art.jpg")
                            val safeAlbumKey = (song.albumId ?: "${song.artist}_${song.album}")
                                .replace(":", "_").replace("/", "_").replace("\\", "_").replace(" ", "_").lowercase()
                            val albumArtFile = java.io.File(downloadDirectory, "${safeAlbumKey}_album_art.jpg")
                            val cachedRich = streamingCacheIndex.song(rawId)

                            val resolvedArtworkUri = when {
                                albumArtFile.exists() && albumArtFile.length() > 0L -> fileUriString(albumArtFile)
                                songArtFile.exists() && songArtFile.length() > 0L -> fileUriString(songArtFile)
                                song.artworkUri?.startsWith("file:") == true -> song.artworkUri
                                !song.artworkUri.isNullOrBlank() -> song.artworkUri
                                !cachedRich?.artworkUri.isNullOrBlank() -> cachedRich?.artworkUri
                                else -> defaultArtworkFallback(rawId)
                            }

                            @Suppress("USELESS_ELVIS")
                            val rawSourceType: SourceType? = song.sourceType
                            val safeSourceType = rawSourceType ?: serviceToSourceType(
                                decodeSongId(rawId)?.first ?: StreamingServiceId.YOUTUBE_MUSIC
                            )
                            @Suppress("USELESS_ELVIS")
                            val rawTitle = (song.title as String?).orEmpty()
                            val safeTitle = rawTitle.takeIf { it.isNotBlank() }
                                ?: cachedRich?.title?.takeIf { it.isNotBlank() }
                                ?: rawId.substringAfter("::")
                            @Suppress("USELESS_ELVIS")
                            val rawArtist = (song.artist as String?).orEmpty()
                            val safeArtist = rawArtist.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                                ?: cachedRich?.artist?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                                ?: ""
                            @Suppress("USELESS_ELVIS")
                            val rawAlbum = (song.album as String?).orEmpty()
                            val safeAlbum = rawAlbum.ifBlank { cachedRich?.album.orEmpty() }
                            @Suppress("USELESS_ELVIS")
                            val safeArtistNames = (song.artistNames as List<String>?).orEmpty()
                                .filter { LosslessTrackMatcher.isMeaningfulArtist(it) }
                                .ifEmpty {
                                    cachedRich?.artistNames.orEmpty()
                                        .filter { LosslessTrackMatcher.isMeaningfulArtist(it) }
                                }
                            val localFileExt = file.extension.uppercase(Locale.ROOT)
                            val inferredSampleRate = if (localFileExt == "FLAC") {
                                readFlacStreamInfo(file)?.first ?: song.sampleRate?.takeIf { it > 0 } ?: 44_100
                            } else {
                                song.sampleRate?.takeIf { it > 0 } ?: 44_100
                            }
                            val inferredBitrate = song.bitrate?.takeIf { it > 0 }
                                ?: if (song.duration > 0L) ((file.length() * 8L * 1000L) / song.duration).toInt() else 0
                            val localSong = song.copy(
                                id = rawId,
                                title = safeTitle,
                                artist = safeArtist,
                                album = safeAlbum,
                                albumId = song.albumId ?: cachedRich?.albumId,
                                artistNames = safeArtistNames,
                                sourceType = safeSourceType,
                                streamingUrl = fileUriString(file),
                                artworkUri = resolvedArtworkUri,
                                bitrate = inferredBitrate,
                                sampleRate = inferredSampleRate,
                                codec = song.codec?.takeIf { it.isNotBlank() } ?: localFileExt
                            )
                            downloadedSongsMap[rawId] = localSong
                            songCache[rawId] = localSong
                            StreamingPlaybackMetadata.remember(
                                songId = rawId,
                                title = localSong.title,
                                artist = localSong.artist,
                                durationMs = localSong.duration
                            )
                            ensureLocalPlaybackFormat(rawId, file)
                            reconciledList.add(localSong)
                        }
                    }.onFailure { err ->
                        hadUnexpectedError = true
                        Log.w("StreamingMusicRepo", "Failed reconciling downloaded song ${song.id}", err)
                    }
                }

                // Recover valid orphaned audio files if the JSON index was lost, corrupt, or incomplete
                downloadDirectory.listFiles()?.forEach { candidate ->
                    runCatching {
                        if (!candidate.isFile || candidate.length() <= 0L) return@runCatching
                        val matchingExt = AUDIO_EXTENSIONS.firstOrNull { candidate.name.endsWith(it, ignoreCase = true) }
                            ?: return@runCatching
                        val safeName = candidate.name.substring(0, candidate.name.length - matchingExt.length)
                        val recoveredId = decodeSafeDownloadId(safeName) ?: return@runCatching
                        if (!downloadedSongsMap.containsKey(recoveredId)) {
                            val cachedRich = streamingCacheIndex.song(recoveredId)
                            val meta = StreamingPlaybackMetadata.get(recoveredId)
                            val embedded = readEmbeddedAudioMetadata(candidate)
                            val songArtFile = java.io.File(downloadDirectory, "${safeName}_art.jpg")
                            val recoveredArtist = cachedRich?.artist?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                                ?: meta?.artist?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                                ?: embedded?.artist?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                                ?: ""
                            val recovered = StreamingSong(
                                id = recoveredId,
                                title = cachedRich?.title?.takeIf { it.isNotBlank() }
                                    ?: meta?.title?.takeIf { it.isNotBlank() }
                                    ?: embedded?.title?.takeIf { it.isNotBlank() }
                                    ?: safeName.substringAfter("__"),
                                artist = recoveredArtist,
                                album = cachedRich?.album?.takeIf { it.isNotBlank() }
                                    ?: embedded?.album
                                    ?: "",
                                albumId = cachedRich?.albumId,
                                duration = cachedRich?.duration?.takeIf { it > 0L }
                                    ?: meta?.durationMs?.takeIf { it > 0L }
                                    ?: embedded?.durationMs
                                    ?: 0L,
                                artworkUri = songArtFile
                                    .takeIf { it.exists() && it.length() > 0L }?.let { fileUriString(it) }
                                    ?: cachedRich?.artworkUri?.takeIf { it.isNotBlank() }
                                    ?: defaultArtworkFallback(recoveredId),
                                sourceType = serviceToSourceType(decodeSongId(recoveredId)?.first ?: StreamingServiceId.YOUTUBE_MUSIC),
                                streamingUrl = fileUriString(candidate),
                                previewUrl = null,
                                codec = matchingExt.removePrefix(".").uppercase(Locale.ROOT)
                            )
                            downloadedSongsMap[recoveredId] = recovered
                            songCache[recoveredId] = recovered
                            StreamingPlaybackMetadata.remember(
                                songId = recoveredId,
                                title = recovered.title,
                                artist = recovered.artist,
                                durationMs = recovered.duration
                            )
                            ensureLocalPlaybackFormat(recoveredId, candidate)
                            reconciledList.add(recovered)
                        }
                    }.onFailure { err ->
                        hadUnexpectedError = true
                        Log.w("StreamingMusicRepo", "Failed recovering orphan download ${candidate.name}", err)
                    }
                }

                downloadedSongsFlow.value = reconciledList.toList()
                val safeToRewrite = !hadUnexpectedError &&
                    !(reconciledList.isEmpty() && list.isNotEmpty())
                val needsIndexRewrite = safeToRewrite && (
                    reconciledList.size != list.size ||
                        ((parsedPrimary.isNullOrEmpty() || !indexFile.exists() || indexFile.length() == 0L) && reconciledList.isNotEmpty())
                    )
                if (needsIndexRewrite) {
                    saveDownloadedSongsIndex()
                }
            } catch (e: Exception) {
                Log.e("StreamingMusicRepo", "Error loading downloaded songs index", e)
                if (reconciledList.isNotEmpty()) {
                    downloadedSongsFlow.value = reconciledList.toList()
                }
            }
        }
    }

    private fun writeDownloadedSongsIndexFile(file: java.io.File, list: List<StreamingSong>) {
        java.io.FileOutputStream(file).use { fos ->
            val writer = java.io.OutputStreamWriter(fos, Charsets.UTF_8).buffered()
            CatalogCacheCodec.writeDownloadedSongs(writer, list)
            writer.flush()
            fos.flush()
            fos.fd.sync()
        }
    }

    private fun saveDownloadedSongsIndex() {
        synchronized(downloadIndexLock) {
            val list = downloadedSongsMap.values.toList()
            downloadedSongsFlow.value = list
            try {
                if (!downloadDirectory.exists()) {
                    downloadDirectory.mkdirs()
                }
                val indexFile = java.io.File(downloadDirectory, "downloaded_songs.json")
                val tmpFile = java.io.File(downloadDirectory, "downloaded_songs.json.tmp")
                val backupFile = java.io.File(downloadDirectory, "downloaded_songs.json.bak")
                writeDownloadedSongsIndexFile(tmpFile, list)
                if (indexFile.exists() && indexFile.length() > 0L) {
                    runCatching { indexFile.copyTo(backupFile, overwrite = true) }
                }
                if (!tmpFile.renameTo(indexFile)) {
                    writeDownloadedSongsIndexFile(indexFile, list)
                    tmpFile.delete()
                }
            } catch (e: Exception) {
                Log.e("StreamingMusicRepo", "Error saving downloaded songs index", e)
            }
        }
    }

    private data class EmbeddedAudioMetadata(
        val title: String?,
        val artist: String?,
        val album: String?,
        val durationMs: Long
    )

    private fun readEmbeddedAudioMetadata(file: java.io.File): EmbeddedAudioMetadata? {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val title = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()?.takeIf { it.isNotEmpty() }
            val artist = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()?.takeIf { it.isNotEmpty() }
            val album = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()?.takeIf { it.isNotEmpty() }
            val durationMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            EmbeddedAudioMetadata(title = title, artist = artist, album = album, durationMs = durationMs)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun defaultArtworkFallback(songId: String): String? {
        val decoded = decodeSongId(songId) ?: return null
        if (decoded.first == StreamingServiceId.YOUTUBE_MUSIC && decoded.second.isNotBlank()) {
            return "https://i.ytimg.com/vi/${decoded.second}/hqdefault.jpg"
        }
        return null
    }

    fun getDownloadFile(songId: String, extension: String = ".mp3"): java.io.File {
        val safeNames = listOf(safeDownloadId(songId), legacySafeDownloadId(songId)).distinct()
        val ext = if (extension.startsWith(".")) extension else ".$extension"
        val exactFile = java.io.File(downloadDirectory, "${safeNames.first()}$ext")
        if (exactFile.exists() && exactFile.length() > 0L) return exactFile

        for (candidateName in safeNames) {
            for (candidateExt in AUDIO_EXTENSIONS) {
                val candidate = java.io.File(downloadDirectory, "$candidateName$candidateExt")
                if (candidate.exists() && candidate.length() > 0L) {
                    return candidate
                }
            }
        }
        return exactFile
    }

    private fun extractExtension(contentDisposition: String?, contentType: String?): String {
        if (!contentDisposition.isNullOrBlank()) {
            val filenameMatch = Regex("""filename\*?=['"]?(?:UTF-\d['"]*)?([^'";\n]+)['"]?""", RegexOption.IGNORE_CASE)
                .find(contentDisposition)
            val filename = filenameMatch?.groupValues?.get(1)?.trim()
            if (!filename.isNullOrBlank() && filename.contains(".")) {
                val ext = "." + filename.substringAfterLast(".").lowercase()
                if (ext in AUDIO_EXTENSIONS) return ext
            }
        }
        if (!contentType.isNullOrBlank()) {
            val mime = contentType.substringBefore(";").trim().lowercase()
            return when (mime) {
                "audio/flac", "audio/x-flac" -> ".flac"
                "audio/mp4", "audio/x-m4a", "audio/m4a", "audio/aac", "audio/x-aac" -> ".m4a"
                "audio/ogg", "audio/vorbis", "application/ogg" -> ".ogg"
                "audio/opus" -> ".opus"
                "audio/wav", "audio/x-wav", "audio/wave" -> ".wav"
                "audio/webm" -> ".webm"
                "audio/mpeg", "audio/mp3" -> ".mp3"
                else -> ".mp3"
            }
        }
        return ".mp3"
    }

    /**
     * The catalog cache stores Subsonic stream and cover URLs as unsigned references and signs
     * them again with the current credentials when loading (see [CatalogCacheCodec]).
     */
    private fun catalogCacheCodec(serviceId: String): CatalogCacheCodec {
        if (serviceId != StreamingServiceId.SUBSONIC) return CatalogCacheCodec()
        return CatalogCacheCodec(object : CatalogUrlRefs {
            override fun toRef(url: String): String? = subsonicClient.toUrlRef(url)
            override fun resolver(): (String) -> String? = subsonicClient.urlRefResolver()
        })
    }

    fun getCatalogCacheFile(serviceId: String): java.io.File {
        return java.io.File(context.filesDir, "streaming_catalog_${serviceId}.json")
    }

    /** Progress of an interrupted full library fetch (see [ResumableLibraryFetch]). */
    private fun getLibraryFetchCheckpointDir(serviceId: String): java.io.File {
        return java.io.File(context.filesDir, "streaming_catalog_${serviceId}.partial")
    }

    private fun loadCatalogCacheForActiveService(targetServiceId: String? = null) {
        try {
            val serviceId = targetServiceId ?: activeServiceId()
            catalogLibraryMarker = null
            val cacheFile = getCatalogCacheFile(serviceId)
            if (!cacheFile.exists()) return

            val cache = catalogCacheCodec(serviceId).readFile(cacheFile) ?: return
            if (cache.serviceId != serviceId) return

            if (cache.songs.isNotEmpty()) {
                songCache.clear()
                cache.songs.forEach { song ->
                    songCache[song.id] = song
                }
                restoreDownloadedSongsIntoSongCache()
                songsFlow.value = cache.songs
                catalogLibraryMarker = cache.libraryMarker
                catalogSaveFilter.remember(cache)

                if (cache.albums.isNotEmpty()) {
                    providerAlbumCache.clear()
                    cache.albums.forEach { album ->
                        providerAlbumCache[album.id] = album
                    }
                    providerAlbumsFlow.value = cache.albums
                    albumsFlow.value = cache.albums
                } else {
                    albumsFlow.value = buildAlbumItems(serviceId, cache.songs)
                }

                if (cache.artists.isNotEmpty()) {
                    artistsFlow.value = cache.artists
                } else {
                    artistsFlow.value = buildArtistItems(serviceId, cache.songs)
                }

                if (cache.playlists.isNotEmpty()) {
                    playlistsFlow.value = mergeCustomPlaylists(cache.playlists)
                } else {
                    val customOnly = loadCustomStreamingPlaylists()
                    if (customOnly.isNotEmpty()) {
                        playlistsFlow.value = customOnly
                    }
                }
                cachedHomeSections = cache.homeSections

                if (cache.likedSongIds.isNotEmpty()) {
                    likedSongIds.clear()
                    likedSongIds.addAll(cache.likedSongIds)
                }
                followedArtistIds.clear()
                followedArtistIds.addAll(cache.followedArtistIds)

                updateLikedSongsFlow()
                updateSavedAlbumsFlow()
                updateFollowedArtistsFlow()
                Log.d("StreamingMusicRepo", "Loaded cached catalog for $serviceId with ${cache.songs.size} songs")
            }
        } catch (e: Exception) {
            Log.e("StreamingMusicRepo", "Error loading streaming catalog cache", e)
        }
    }

    private fun saveCatalogCache(serviceId: String = activeServiceId()) {
        if (appSettings.offlineMode.value) return
        catalogSaveCoalescer.request(serviceId) {
            try {
                var songCount = 0
                // Saves run one at a time and snapshot the catalog inside the writer's lock,
                // so overlapping saves cannot corrupt the file and the last one wins.
                val saved = catalogCacheWriter.write(getCatalogCacheFile(serviceId), snapshot = {
                    val currentSongs = songsFlow.value.filterIsInstance<StreamingSong>()
                    if (currentSongs.isEmpty()) return@write null

                    val currentAlbums = (providerAlbumsFlow.value.ifEmpty { albumsFlow.value })
                        .filterIsInstance<StreamingAlbum>()
                    val currentArtists = artistsFlow.value.filterIsInstance<StreamingArtist>()
                    val currentPlaylists = playlistsFlow.value.filterIsInstance<StreamingPlaylist>()
                    val currentLikedIds = likedSongIds.toList()
                    val currentFollowedArtistIds = followedArtistIds.toList()

                    val cache = StreamingCatalogCache(
                        serviceId = serviceId,
                        songs = currentSongs,
                        albums = currentAlbums,
                        artists = currentArtists,
                        playlists = currentPlaylists,
                        homeSections = cachedHomeSections,
                        likedSongIds = currentLikedIds,
                        followedArtistIds = currentFollowedArtistIds,
                        lastSyncTimestamp = System.currentTimeMillis(),
                        libraryMarker = catalogLibraryMarker
                    )
                    // Syncs that change nothing (library unchanged, same playlists and artists)
                    // would otherwise rewrite the whole multi-megabyte cache several times each.
                    if (!catalogSaveFilter.hasChanged(cache)) return@write null
                    songCount = currentSongs.size
                    cache
                }) { cache, out ->
                    catalogCacheCodec(serviceId).write(out, cache)
                    catalogSaveFilter.remember(cache)
                }
                if (saved) {
                    Log.d("StreamingMusicRepo", "Saved streaming catalog cache for $serviceId ($songCount songs)")
                }
            } catch (e: Exception) {
                Log.e("StreamingMusicRepo", "Error saving streaming catalog cache for $serviceId", e)
            }
        }
    }

    override fun hasCachedCatalog(serviceId: String?): Boolean {
        val targetService = serviceId ?: activeServiceId()
        if (songsFlow.value.isNotEmpty() && activeServiceId() == targetService) {
            return true
        }
        val cacheFile = getCatalogCacheFile(targetService)
        return cacheFile.exists() && cacheFile.length() > 0
    }

    override val currentService: SourceType
        get() = serviceToSourceType(activeServiceId())

    suspend fun connect(
        serviceId: String,
        serverUrl: String,
        username: String,
        password: String,
        saveCredentials: Boolean = true
    ): ServiceConnectionInfo {
        val normalizedService = normalizeServiceId(serviceId)

        val result = when (normalizedService) {
            StreamingServiceId.SUBSONIC -> subsonicClient.login(serverUrl, username, password, saveCredentials)
            StreamingServiceId.JELLYFIN -> jellyfinClient.login(serverUrl, username, password, saveCredentials)
            StreamingServiceId.YOUTUBE_MUSIC -> Result.success(youtubeMusicClient.connect())
            StreamingServiceId.JIOSAAVN -> Result.success(ProviderConnectionResult("JioSaavn", "https://www.jiosaavn.com"))
            else -> Result.failure(IllegalArgumentException("Unsupported streaming service"))
        }

        val connection = result.getOrElse { throw it }
        // A new login may be another account or server: never resume its predecessor's fetch.
        ResumableLibraryFetch.discard(getLibraryFetchCheckpointDir(normalizedService))
        return ServiceConnectionInfo(
            displayName = connection.displayName,
            serverUrl = connection.serverUrl
        )
    }

    suspend fun disconnect(serviceId: String) {
        val normalized = normalizeServiceId(serviceId)
        when (normalized) {
            StreamingServiceId.SUBSONIC -> subsonicClient.logout()
            StreamingServiceId.JELLYFIN -> jellyfinClient.logout()
            StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.disconnect()
            StreamingServiceId.JIOSAAVN -> Unit // Public catalogue: nothing to sign out of.
        }

        try {
            catalogCacheWriter.delete(getCatalogCacheFile(normalized))
            catalogSaveFilter.remember(null)
            ResumableLibraryFetch.discard(getLibraryFetchCheckpointDir(normalized))
        } catch (e: Exception) {
            Log.e("StreamingMusicRepo", "Error deleting catalog cache on disconnect", e)
        }

        if (activeServiceId() == normalized) {
            clearInMemoryCatalog()
        }
    }

    fun isServiceConnected(serviceId: String): Boolean {
        return when (normalizeServiceId(serviceId)) {
            StreamingServiceId.SUBSONIC -> subsonicClient.isConnected()
            StreamingServiceId.JELLYFIN -> jellyfinClient.isConnected()
            StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.isConnected()
            StreamingServiceId.JIOSAAVN -> true // No account or server is required.
            else -> false
        }
    }

    /** The explicit YouTube Music account choice, observed by setup and onboarding screens. */
    val youtubeAccount: StateFlow<YouTubeMusicAccount> = youtubeMusicClient.account

    suspend fun refreshYouTubeAccountProfileIfMissing() {
        youtubeMusicClient.refreshAccountProfileIfMissing()
    }

    fun isYouTubeSignedIn(): Boolean = youtubeMusicClient.isSignedIn()

    /**
     * Verifies and stores a Google session captured by the login WebView. A successful sign-in
     * starts a new account's library, so the previous catalog and playlist cache are discarded.
     */
    suspend fun signInYouTube(
        cookie: String,
        visitorData: String?
    ): Result<YouTubeMusicAccount> {
        val result = youtubeMusicClient.signIn(cookie, visitorData)
        if (result.isSuccess) {
            clearYouTubeAccountCaches()
        }
        return result
    }

    /** Sign out of Google. The caller decides whether to start anonymous mode again. */
    fun signOutYouTube() {
        youtubeMusicClient.signOut()
        if (activeServiceId() == StreamingServiceId.YOUTUBE_MUSIC) {
            clearInMemoryCatalog()
        }
        repositoryScope.launch {
            try {
                catalogCacheWriter.delete(getCatalogCacheFile(StreamingServiceId.YOUTUBE_MUSIC))
                catalogSaveFilter.remember(null)
                ResumableLibraryFetch.discard(
                    getLibraryFetchCheckpointDir(StreamingServiceId.YOUTUBE_MUSIC)
                )
            } catch (e: Exception) {
                Log.e("StreamingMusicRepo", "Error deleting YouTube Music cache on sign-out", e)
            }
        }
    }

    private suspend fun clearYouTubeAccountCaches() {
        try {
            catalogCacheWriter.delete(getCatalogCacheFile(StreamingServiceId.YOUTUBE_MUSIC))
            catalogSaveFilter.remember(null)
            ResumableLibraryFetch.discard(
                getLibraryFetchCheckpointDir(StreamingServiceId.YOUTUBE_MUSIC)
            )
        } catch (e: Exception) {
            Log.e("StreamingMusicRepo", "Error deleting YouTube Music cache on sign-in", e)
        }
        if (activeServiceId() == StreamingServiceId.YOUTUBE_MUSIC) {
            clearInMemoryCatalog()
        }
    }

    override suspend fun isAuthenticated(): Boolean {
        return isServiceConnected(activeServiceId())
    }

    override suspend fun authenticate(): Boolean {
        return when (activeServiceId()) {
            StreamingServiceId.SUBSONIC -> subsonicClient.ping().isSuccess
            StreamingServiceId.JELLYFIN -> jellyfinClient.ping().isSuccess
            StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.ping().isSuccess
            else -> false
        }
    }

    override suspend fun logout() {
        disconnect(activeServiceId())
    }

    override suspend fun getHomeSections(): List<StreamingHomeSection> {
        val serviceId = activeServiceId()
        if (serviceId == StreamingServiceId.YOUTUBE_MUSIC && isServiceConnected(serviceId)) {
            val homeRes = youtubeMusicClient.getHome()
            val homeBundle = homeRes.getOrNull()
            if (homeBundle != null && homeBundle.sections.isNotEmpty()) {
                val mappedSections = homeBundle.sections.mapNotNull { ytSection ->
                    val secSongs = mapProviderSongs(serviceId, ytSection.songs).map(::sanitizeSongMetadata)
                    rememberSongs(secSongs)
                    val secAlbums = ytSection.albums.mapNotNull { pAlbum ->
                        try { mapProviderAlbum(serviceId, pAlbum) } catch (e: Exception) { null }
                    }
                    val secPlaylists = ytSection.playlists.map { pPl ->
                        mapProviderPlaylist(serviceId, pPl)
                    }
                    val secArtists = mapProviderArtists(serviceId, ytSection.artists)
                    val section = StreamingHomeSection(
                        id = ytSection.title.lowercase().replace("[^a-z0-9]+".toRegex(), "_"),
                        title = ytSection.title,
                        subtitle = ytSection.subtitle,
                        songs = secSongs,
                        albums = secAlbums,
                        playlists = secPlaylists,
                        artists = secArtists
                    )
                    if (section.isNotEmpty) section else null
                }
                if (mappedSections.isNotEmpty()) {
                    repairCachedSongsImmediately()
                    val withPersonal = buildPersonalRails() + mappedSections
                    cachedHomeSections = withPersonal
                    saveCatalogCache(serviceId)
                    scheduleMissingCacheHydration()
                    return withPersonal
                }
            }
        }

        if (serviceId == StreamingServiceId.JIOSAAVN) {
            val jioSections = buildJioSaavnHomeSections()
            if (jioSections.isNotEmpty()) {
                repairCachedSongsImmediately()
                val withPersonal = buildPersonalRails() + jioSections
                cachedHomeSections = withPersonal
                saveCatalogCache(serviceId)
                scheduleMissingCacheHydration()
                return withPersonal
            }
        }

        val recommendations = getRecommendations(32)
        val newReleases = getNewReleases(16)
        val playlists = getFeaturedPlaylists(16)

        val fallbackSections = mutableListOf<StreamingHomeSection>()
        if (recommendations.isNotEmpty()) {
            fallbackSections += StreamingHomeSection(
                id = "quick_picks",
                title = "Quick picks",
                subtitle = "Start radio with a song",
                songs = recommendations.take(12)
            )
            if (recommendations.size > 12) {
                fallbackSections += StreamingHomeSection(
                    id = "speed_dial",
                    title = "Speed dial",
                    subtitle = "Your frequent listens",
                    songs = recommendations.drop(12).take(10)
                )
            }
        }
        if (newReleases.isNotEmpty()) {
            fallbackSections += StreamingHomeSection(
                id = "albums_for_you",
                title = "Albums for you",
                subtitle = "Curated based on your taste",
                albums = newReleases.take(8)
            )
            if (newReleases.size > 8) {
                fallbackSections += StreamingHomeSection(
                    id = "new_releases_section",
                    title = "New releases",
                    subtitle = "Fresh tracks and records",
                    albums = newReleases.drop(8)
                )
            }
        }
        if (playlists.isNotEmpty()) {
            fallbackSections += StreamingHomeSection(
                id = "community_playlists",
                title = "From the community",
                subtitle = "Trending community mixes",
                playlists = playlists
            )
        }
        if (fallbackSections.isNotEmpty()) {
            repairCachedSongsImmediately()
            val withPersonal = buildPersonalRails() + fallbackSections
            cachedHomeSections = withPersonal
            saveCatalogCache(serviceId)
            scheduleMissingCacheHydration()
            return withPersonal
        }
        repairCachedSongsImmediately()
        scheduleMissingCacheHydration()
        return buildPersonalRails()
    }

    override fun getCachedHomeSections(): List<StreamingHomeSection> = cachedHomeSections

    override suspend fun getExplore(): StreamingExploreBundle {
        val serviceId = activeServiceId()
        if (serviceId == StreamingServiceId.YOUTUBE_MUSIC && isServiceConnected(serviceId)) {
            val bundle = youtubeMusicClient.getExplore().getOrNull()
            if (bundle != null) {
                val albums = bundle.newReleases.mapNotNull {
                    try { mapProviderAlbum(serviceId, it) } catch (e: Exception) { null }
                }
                val charts = mapProviderSongs(serviceId, bundle.charts)
                rememberSongs(charts)
                val podcasts = bundle.podcasts.map {
                    mapProviderPlaylist(serviceId, it)
                }
                val moods = bundle.moodsAndGenres.map { it.title }.ifEmpty {
                    listOf("Workout", "Chill", "Focus", "Party", "Romance", "Feel Good", "Energy Boost", "Sleep")
                }
                return StreamingExploreBundle(
                    newReleases = albums,
                    moodsAndGenres = moods,
                    charts = charts,
                    podcasts = podcasts
                )
            }
        }
        return StreamingExploreBundle(
            newReleases = getNewReleases(12),
            moodsAndGenres = listOf("Workout", "Chill", "Focus", "Party", "Romance", "Feel Good", "Energy Boost", "Sleep"),
            charts = getRecommendations(12),
            podcasts = emptyList()
        )
    }

    override suspend fun getRecommendations(limit: Int): List<StreamingSong> {
        if (appSettings.offlineMode.value) {
            return downloadedSongsFlow.value.shuffled().take(limit.coerceAtLeast(1))
        }
        val serviceId = activeServiceId()
        if (serviceId == StreamingServiceId.YOUTUBE_MUSIC && isServiceConnected(serviceId)) {
            val providerSongs = youtubeMusicClient
                .getRecommendations(limit.coerceAtLeast(1))
                .getOrElse { error ->
                    Log.w("StreamingMusicRepo", "YouTube Music home failed", error)
                    emptyList()
                }
            val mapped = mapProviderSongs(serviceId, providerSongs)
            rememberSongs(mapped)
            return mapped
        }
        val activePrefix = "$serviceId::"
        return songCache.values
            .asSequence()
            .filter { it.id.startsWith(activePrefix) }
            .take(limit.coerceAtLeast(1))
            .toList()
    }

    override suspend fun getNewReleases(limit: Int): List<StreamingAlbum> {
        if (appSettings.offlineMode.value) {
            return deriveAlbumsFromSongs(downloadedSongsFlow.value, limit)
        }
        val serviceId = activeServiceId()
        if (!isServiceConnected(serviceId)) {
            return emptyList()
        }

        if (serviceId == StreamingServiceId.YOUTUBE_MUSIC) {
            return youtubeMusicClient.getNewReleases(limit.coerceAtLeast(1))
                .getOrElse { error ->
                    Log.w("StreamingMusicRepo", "YouTube Music new releases failed", error)
                    emptyList()
                }
                .mapNotNull { providerAlbum ->
                    try {
                        mapProviderAlbum(serviceId, providerAlbum)
                    } catch (e: Exception) {
                        null
                    }
                }
        }

        return when (serviceId) {
            StreamingServiceId.SUBSONIC -> {
                subsonicClient.getAlbumList("newest", limit).getOrNull() ?: emptyList()
            }
            StreamingServiceId.JELLYFIN -> {
                jellyfinClient.getAlbumList("newest", limit).getOrNull() ?: emptyList()
            }
            else -> emptyList()
        }.mapNotNull { providerAlbum ->
            try {
                mapProviderAlbum(serviceId, providerAlbum)
            } catch (e: Exception) {
                null
            }
        }.let { albums ->
            enrichAlbumsWithTrackCounts(serviceId, albums)
        }
    }

    override suspend fun getFeaturedPlaylists(limit: Int): List<StreamingPlaylist> {
        val safeLimit = limit.coerceAtLeast(1)
        if (activeServiceId() == StreamingServiceId.YOUTUBE_MUSIC &&
            isServiceConnected(StreamingServiceId.YOUTUBE_MUSIC)
        ) {
            val cached = playlistsFlow.value.filterIsInstance<StreamingPlaylist>()
            if (cached.isNotEmpty()) return cached.take(safeLimit)
            return youtubeMusicClient.getFeaturedPlaylists(safeLimit)
                .getOrElse { emptyList() }
                .map { mapProviderPlaylist(StreamingServiceId.YOUTUBE_MUSIC, it) }
        }
        return playlistsFlow.value
            .filterIsInstance<StreamingPlaylist>()
            .take(safeLimit)
    }

    override suspend fun getBrowseCategories(): List<BrowseCategory> {
        return listOf(
            BrowseCategory(id = "recent", name = "Recent"),
            BrowseCategory(id = "favorites", name = "Favorites"),
            BrowseCategory(id = "library", name = "Library")
        )
    }

    override suspend fun getCategoryPlaylists(categoryId: String, limit: Int): List<StreamingPlaylist> {
        val normalizedCategory = categoryId.trim().lowercase()
        val safeLimit = limit.coerceAtLeast(1)
        val playlists = playlistsFlow.value.filterIsInstance<StreamingPlaylist>()

        return when (normalizedCategory) {
            "recent", "library" -> playlists.take(safeLimit)
            "favorites" -> playlists.filter { it.id in followedPlaylistIds }.take(safeLimit)
            else -> playlists.filter {
                it.name.contains(categoryId, ignoreCase = true) ||
                    (it.description?.contains(categoryId, ignoreCase = true) == true)
            }.take(safeLimit).ifEmpty { playlists.take(safeLimit) }
        }
    }

    override suspend fun getTopCharts(limit: Int): List<StreamingSong> {
        return getExplore().charts.take(limit.coerceAtLeast(1))
    }

    override fun getLikedSongs(): Flow<List<StreamingSong>> = likedSongsFlow.asStateFlow()

    override suspend fun likeSong(songId: String): Boolean {
        if (appSettings.offlineMode.value) return false
        val decoded = decodeSongId(songId)
        if (decoded != null && isServiceConnected(decoded.first)) {
            val (serviceId, providerId) = decoded
            val success = when (serviceId) {
                StreamingServiceId.SUBSONIC -> subsonicClient.markFavorite(providerId, true).isSuccess
                StreamingServiceId.JELLYFIN -> jellyfinClient.markFavorite(providerId, true).isSuccess
                // A signed-in account gets a real YouTube Music like; anonymous mode keeps the
                // like on this device only.
                StreamingServiceId.YOUTUBE_MUSIC -> if (youtubeMusicClient.isSignedIn()) {
                    youtubeMusicClient.setLiked(providerId, true).isSuccess
                } else {
                    true
                }
                else -> false
            }
            if (!success) return false
        }
        
        likedSongIds.add(songId)
        updateLikedSongsFlow()
        return true
    }

    override suspend fun unlikeSong(songId: String): Boolean {
        if (appSettings.offlineMode.value) return false
        val decoded = decodeSongId(songId)
        if (decoded != null && isServiceConnected(decoded.first)) {
            val (serviceId, providerId) = decoded
            val success = when (serviceId) {
                StreamingServiceId.SUBSONIC -> subsonicClient.markFavorite(providerId, false).isSuccess
                StreamingServiceId.JELLYFIN -> jellyfinClient.markFavorite(providerId, false).isSuccess
                StreamingServiceId.YOUTUBE_MUSIC -> if (youtubeMusicClient.isSignedIn()) {
                    youtubeMusicClient.setLiked(providerId, false).isSuccess
                } else {
                    true
                }
                else -> false
            }
            if (!success) return false
        }
        
        val removed = likedSongIds.remove(songId)
        updateLikedSongsFlow()
        return removed
    }

    override suspend fun isSongLiked(songId: String): Boolean = likedSongIds.contains(songId)

    override suspend fun followArtist(artistId: String): Boolean {
        if (appSettings.offlineMode.value) return false
        if (artistId in followedArtistIds) return true
        if (!setProviderArtistFollowed(artistId, followed = true)) return false
        followedArtistIds.add(artistId)
        updateFollowedArtistsFlow()
        saveCatalogCache(artistId.substringBefore("::", activeServiceId()))
        return true
    }

    override suspend fun unfollowArtist(artistId: String): Boolean {
        if (appSettings.offlineMode.value) return false
        if (artistId !in followedArtistIds) return true
        if (!setProviderArtistFollowed(artistId, followed = false)) return false
        val removed = followedArtistIds.remove(artistId)
        updateFollowedArtistsFlow()
        saveCatalogCache(artistId.substringBefore("::", activeServiceId()))
        return removed
    }

    override suspend fun isArtistFollowed(artistId: String): Boolean = followedArtistIds.contains(artistId)

    override fun getFollowedArtists(): Flow<List<StreamingArtist>> = followedArtistsFlow.asStateFlow()

    private suspend fun setProviderArtistFollowed(artistId: String, followed: Boolean): Boolean {
        val serviceId = artistId.substringBefore("::", activeServiceId())
        if (!isServiceConnected(serviceId)) return false

        val artistName = extractArtistNameFromId(artistId)
        val cachedArtist = artistsFlow.value
            .filterIsInstance<StreamingArtist>()
            .firstOrNull { it.id == artistId || it.name.equals(artistName, ignoreCase = true) }
        val providerId = cachedArtist?.externalId
            ?.takeIf { it.isNotBlank() }
            ?: resolveProviderArtistId(serviceId, artistName)
            ?: return false

        return when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.markFavorite(providerId, followed).isSuccess
            StreamingServiceId.JELLYFIN -> jellyfinClient.markFavorite(providerId, followed).isSuccess
            StreamingServiceId.YOUTUBE_MUSIC ->
                youtubeMusicClient.setArtistFollowed(providerId, followed).isSuccess
            else -> false
        }
    }

    override suspend fun saveAlbum(albumId: String): Boolean {
        if (appSettings.offlineMode.value) return false
        val decoded = decodeAlbumId(albumId)
        if (decoded != null && isServiceConnected(decoded.serviceId)) {
            val serviceId = decoded.serviceId
            var providerId = decoded.providerAlbumId
            if (providerId.isNullOrBlank()) {
                val matchedAlbum = albumsFlow.value.firstOrNull { it.id == albumId } as? StreamingAlbum
                providerId = matchedAlbum?.externalId
            }
            if (!providerId.isNullOrBlank()) {
                val success = when (serviceId) {
                    StreamingServiceId.SUBSONIC -> subsonicClient.markFavorite(providerId, true).isSuccess
                    StreamingServiceId.JELLYFIN -> jellyfinClient.markFavorite(providerId, true).isSuccess
                    StreamingServiceId.YOUTUBE_MUSIC -> true
                    else -> false
                }
                if (!success) return false
            }
        }

        savedAlbumIds.add(albumId)
        updateSavedAlbumsFlow()
        return true
    }

    override suspend fun unsaveAlbum(albumId: String): Boolean {
        if (appSettings.offlineMode.value) return false
        val decoded = decodeAlbumId(albumId)
        if (decoded != null && isServiceConnected(decoded.serviceId)) {
            val serviceId = decoded.serviceId
            var providerId = decoded.providerAlbumId
            if (providerId.isNullOrBlank()) {
                val matchedAlbum = albumsFlow.value.firstOrNull { it.id == albumId } as? StreamingAlbum
                providerId = matchedAlbum?.externalId
            }
            if (!providerId.isNullOrBlank()) {
                val success = when (serviceId) {
                    StreamingServiceId.SUBSONIC -> subsonicClient.markFavorite(providerId, false).isSuccess
                    StreamingServiceId.JELLYFIN -> jellyfinClient.markFavorite(providerId, false).isSuccess
                    StreamingServiceId.YOUTUBE_MUSIC -> true
                    else -> false
                }
                if (!success) return false
            }
        }

        val removed = savedAlbumIds.remove(albumId)
        updateSavedAlbumsFlow()
        return removed
    }

    override fun getSavedAlbums(): Flow<List<StreamingAlbum>> = savedAlbumsFlow.asStateFlow()

    override suspend fun followPlaylist(playlistId: String): Boolean {
        if (appSettings.offlineMode.value) return false
        val playlist = getPlaylistById(playlistId) ?: return false
        followedPlaylistIds.add(playlist.id)
        return true
    }

    override suspend fun unfollowPlaylist(playlistId: String): Boolean {
        if (appSettings.offlineMode.value) return false
        return deletePlaylist(playlistId)
    }

    private fun customPlaylistsFile(): java.io.File =
        java.io.File(context.filesDir, "custom_streaming_playlists.json")

    private fun songToJson(song: StreamingSong): org.json.JSONObject = org.json.JSONObject().apply {
        put("id", song.id)
        put("title", song.title)
        put("artist", song.artist)
        put("album", song.album)
        put("duration", song.duration)
        put("artworkUri", song.artworkUri ?: "")
        put("sourceType", song.sourceType.name)
        put("externalId", song.externalId ?: "")
        put("albumId", song.albumId ?: "")
        put("albumArtist", song.albumArtist ?: "")
        put("genre", song.genre ?: "")
    }

    private fun songFromJson(obj: org.json.JSONObject): StreamingSong? {
        val id = obj.optString("id", "").trim()
        val title = obj.optString("title", "").trim()
        if (id.isEmpty() || title.isEmpty()) return null
        val srcName = obj.optString("sourceType", SourceType.YOUTUBE_MUSIC.name)
        val sourceType = runCatching { SourceType.valueOf(srcName) }.getOrDefault(SourceType.YOUTUBE_MUSIC)
        val song = StreamingSong(
            id = id,
            title = title,
            artist = obj.optString("artist", ""),
            album = obj.optString("album", ""),
            duration = obj.optLong("duration", 0L),
            artworkUri = obj.optString("artworkUri", "").takeIf { it.isNotBlank() },
            sourceType = sourceType,
            streamingUrl = null,
            previewUrl = null,
            isPlayable = true,
            externalId = obj.optString("externalId", "").takeIf { it.isNotBlank() },
            albumId = obj.optString("albumId", "").takeIf { it.isNotBlank() },
            albumArtist = obj.optString("albumArtist", "").takeIf { it.isNotBlank() },
            genre = obj.optString("genre", "").takeIf { it.isNotBlank() }
        )
        StreamingPlaybackMetadata.remember(song.id, song.title, song.artist, song.duration)
        return song
    }

    private fun loadCustomStreamingPlaylists(): List<StreamingPlaylist> {
        val file = customPlaylistsFile()
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(file.readText(Charsets.UTF_8))
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    val name = obj.optString("name", "").trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    val ownerName = obj.optString("ownerName", "").takeIf { it.isNotBlank() }
                    val srcName = obj.optString("sourceType", SourceType.YOUTUBE_MUSIC.name)
                    val sourceType = runCatching { SourceType.valueOf(srcName) }.getOrDefault(SourceType.YOUTUBE_MUSIC)
                    val tracksArr = obj.optJSONArray("tracks") ?: org.json.JSONArray()
                    val tracks = buildList(tracksArr.length()) {
                        for (j in 0 until tracksArr.length()) {
                            tracksArr.optJSONObject(j)?.let(::songFromJson)?.let { track ->
                                songCache.putIfAbsent(track.id, track)
                                add(track)
                            }
                        }
                    }
                    add(
                        StreamingPlaylist(
                            id = id,
                            name = name,
                            description = obj.optString("description", "").takeIf { it.isNotBlank() }
                                ?: ownerName?.let { "Imported by $it" },
                            artworkUri = obj.optString("artworkUri", "").takeIf { it.isNotBlank() },
                            songCount = tracks.size,
                            isEditable = true,
                            sourceType = sourceType,
                            externalId = id.substringAfter("::playlist::"),
                            owner = ownerName?.let {
                                chromahub.rhythm.app.features.streaming.domain.model.PlaylistOwner(
                                    id = "custom_owner",
                                    displayName = it,
                                    isCurrentUser = true
                                )
                            },
                            tracks = tracks
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveCustomStreamingPlaylists(playlists: List<StreamingPlaylist>) {
        synchronized(this) {
            runCatching {
                val arr = org.json.JSONArray()
                playlists.forEach { pl ->
                    arr.put(org.json.JSONObject().apply {
                        put("id", pl.id)
                        put("name", pl.name)
                        put("description", pl.description ?: "")
                        put("artworkUri", pl.artworkUri ?: "")
                        put("ownerName", pl.owner?.displayName ?: "")
                        put("sourceType", pl.sourceType.name)
                        val tracksArr = org.json.JSONArray()
                        pl.getTracks().forEach { t -> tracksArr.put(songToJson(t)) }
                        put("tracks", tracksArr)
                    })
                }
                val target = customPlaylistsFile()
                val tmp = java.io.File(target.parentFile, "${target.name}.tmp")
                java.io.FileOutputStream(tmp).use { fos ->
                    fos.write(arr.toString().toByteArray(Charsets.UTF_8))
                    fos.fd.sync()
                }
                if (target.exists()) target.delete()
                tmp.renameTo(target)
            }
        }
    }

    private fun mergeCustomPlaylists(remote: List<StreamingPlaylist>): List<StreamingPlaylist> {
        val custom = loadCustomStreamingPlaylists()
        if (custom.isEmpty()) return remote
        val customIds = custom.map { it.id }.toSet()
        return custom + remote.filterNot { it.id in customIds }
    }

    override suspend fun importCustomPlaylist(
        name: String,
        ownerName: String?,
        artworkUri: String?,
        tracks: List<StreamingSong>
    ): StreamingPlaylist? {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return null
        val cleanOwner = ownerName?.trim()?.takeIf { it.isNotBlank() }
        val cleanArt = artworkUri?.trim()?.takeIf { it.isNotBlank() }
        val serviceId = activeServiceId()
        val id = encodePlaylistId(serviceId, "custom_${System.currentTimeMillis()}")
        tracks.forEach { song ->
            songCache[song.id] = song
            StreamingPlaybackMetadata.remember(song.id, song.title, song.artist, song.duration)
        }
        val playlist = StreamingPlaylist(
            id = id,
            name = cleanName,
            description = cleanOwner?.let { "Imported by $it" },
            artworkUri = cleanArt,
            songCount = tracks.size,
            isEditable = true,
            sourceType = serviceToSourceType(serviceId),
            externalId = id.substringAfter("::playlist::"),
            owner = cleanOwner?.let {
                chromahub.rhythm.app.features.streaming.domain.model.PlaylistOwner(
                    id = "custom_owner",
                    displayName = it,
                    isCurrentUser = true
                )
            },
            tracks = tracks
        )
        val existingCustom = loadCustomStreamingPlaylists().filterNot { it.id == id }
        val updatedCustom = listOf(playlist) + existingCustom
        saveCustomStreamingPlaylists(updatedCustom)
        val currentRemote = playlistsFlow.value.filterIsInstance<StreamingPlaylist>().filterNot {
            it.id == id || it.id.contains("::playlist::custom_")
        }
        playlistsFlow.value = updatedCustom + currentRemote
        return playlist
    }

    override suspend fun renamePlaylist(playlistId: String, newName: String): Boolean {
        val trimmedName = newName.trim()
        if (trimmedName.isBlank()) return false
        val customList = loadCustomStreamingPlaylists()
        val customIdx = customList.indexOfFirst { it.id == playlistId }
        if (customIdx >= 0) {
            val updated = customList.toMutableList()
            updated[customIdx] = updated[customIdx].copy(name = trimmedName)
            saveCustomStreamingPlaylists(updated)
            playlistsFlow.value = mergeCustomPlaylists(
                playlistsFlow.value.filterIsInstance<StreamingPlaylist>().filterNot { it.id.contains("::playlist::custom_") }
            )
            return true
        }
        if (appSettings.offlineMode.value) return false
        val decodedPlaylist = decodePlaylistId(playlistId) ?: return false
        val serviceId = decodedPlaylist.first
        val providerPlaylistId = decodedPlaylist.second

        if (!isServiceConnected(serviceId)) {
            return false
        }

        if (providerPlaylistId.isBlank()) {
            return false
        }

        return when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.updatePlaylist(providerPlaylistId, name = trimmedName).isSuccess
            StreamingServiceId.JELLYFIN -> jellyfinClient.updatePlaylist(providerPlaylistId, name = trimmedName).isSuccess
            else -> false
        }.also { success ->
            if (success) {
                syncPlaylists()
            }
        }
    }

    override suspend fun deletePlaylist(playlistId: String): Boolean {
        val customList = loadCustomStreamingPlaylists()
        if (customList.any { it.id == playlistId }) {
            val remaining = customList.filterNot { it.id == playlistId }
            saveCustomStreamingPlaylists(remaining)
            playlistsFlow.value = playlistsFlow.value.filterNot { it.id == playlistId }
            return true
        }
        if (appSettings.offlineMode.value) return false
        val decodedPlaylist = decodePlaylistId(playlistId) ?: return false
        val serviceId = decodedPlaylist.first
        val providerPlaylistId = decodedPlaylist.second

        if (!isServiceConnected(serviceId)) {
            return false
        }

        return when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.deletePlaylist(providerPlaylistId).isSuccess
            StreamingServiceId.JELLYFIN -> jellyfinClient.deletePlaylist(providerPlaylistId).isSuccess
            else -> false
        }.also { success ->
            if (success) {
                syncPlaylists()
            }
        }
    }

    override suspend fun createPlaylist(
        name: String,
        description: String?,
        isPublic: Boolean
    ): StreamingPlaylist? {
        val serviceId = activeServiceId()
        if (!appSettings.offlineMode.value && isServiceConnected(serviceId)) {
            val createdPlaylist = when (serviceId) {
                StreamingServiceId.JELLYFIN -> jellyfinClient.createPlaylist(
                    name = name,
                    songIds = emptyList(),
                    description = description,
                    isPublic = isPublic
                ).getOrNull()

                StreamingServiceId.SUBSONIC -> subsonicClient.createPlaylist(
                    name = name,
                    songIds = emptyList()
                ).getOrNull()
                else -> null
            }
            if (createdPlaylist != null) {
                val mappedPlaylist = mapProviderPlaylist(serviceId, createdPlaylist)
                playlistsFlow.value = (playlistsFlow.value.filterNot { it.id == mappedPlaylist.id } + mappedPlaylist)
                    .sortedBy { it.name.lowercase() }
                return mappedPlaylist
            }
        }
        return importCustomPlaylist(name = name, ownerName = description, artworkUri = null, tracks = emptyList())
    }

    override suspend fun addSongsToPlaylist(playlistId: String, songIds: List<String>): Boolean {
        val customList = loadCustomStreamingPlaylists()
        val customIdx = customList.indexOfFirst { it.id == playlistId }
        if (customIdx >= 0) {
            val target = customList[customIdx]
            val existingIds = target.getTracks().map { it.id }.toSet()
            val added = songIds.filter { it !in existingIds }.mapNotNull { id ->
                (songCache[id] ?: streamingCacheIndex.song(id) ?: downloadedSongsMap[id])
            }
            if (added.isNotEmpty()) {
                val mergedTracks = target.getTracks() + added
                val updated = customList.toMutableList()
                updated[customIdx] = target.copy(songCount = mergedTracks.size, tracks = mergedTracks)
                saveCustomStreamingPlaylists(updated)
                playlistsFlow.value = mergeCustomPlaylists(
                    playlistsFlow.value.filterIsInstance<StreamingPlaylist>().filterNot { it.id.contains("::playlist::custom_") }
                )
            }
            return true
        }
        val decodedPlaylist = decodePlaylistId(playlistId)
        val serviceId = decodedPlaylist?.first
        val providerPlaylistId = decodedPlaylist?.second
        val providerSongIds = songIds.mapNotNull { decodeSongId(it)?.second ?: it }.filter { it.isNotBlank() }

        val remoteSuccess = if (
            !appSettings.offlineMode.value &&
            serviceId != null &&
            !providerPlaylistId.isNullOrBlank() &&
            providerSongIds.isNotEmpty() &&
            isServiceConnected(serviceId)
        ) {
            when (serviceId) {
                StreamingServiceId.JELLYFIN -> jellyfinClient.addSongsToPlaylist(providerPlaylistId, providerSongIds).isSuccess
                StreamingServiceId.SUBSONIC -> subsonicClient.updatePlaylist(providerPlaylistId, songIdsToAdd = providerSongIds).isSuccess
                else -> false
            }
        } else {
            false
        }

        if (remoteSuccess) {
            syncPlaylists()
            return true
        }

        // Persist additions locally for YouTube Music / saved playlists or offline edits so user edits are never lost.
        val resolvedSongs = songIds.mapNotNull { id ->
            songCache[id] ?: streamingCacheIndex.song(id) ?: downloadedSongsMap[id]
        }
        if (resolvedSongs.isEmpty()) return false

        val basePlaylist = (playlistsFlow.value.filterIsInstance<StreamingPlaylist>().firstOrNull { it.id == playlistId }
            ?: getPlaylistById(playlistId) as? StreamingPlaylist)
            ?: return false
        val baseTracks = if (basePlaylist.getTracks().isNotEmpty() || decodedPlaylist == null || appSettings.offlineMode.value) {
            basePlaylist.getTracks()
        } else {
            fetchPlaylistTracks(decodedPlaylist.first, decodedPlaylist.second)
        }
        val existingIds = baseTracks.map { it.id }.toSet()
        val added = resolvedSongs.filter { it.id !in existingIds }
        val mergedTracks = baseTracks + added
        val updatedPlaylist = basePlaylist.copy(
            songCount = mergedTracks.size,
            isEditable = true,
            tracks = mergedTracks
        )
        saveCustomStreamingPlaylists(listOf(updatedPlaylist) + customList.filterNot { it.id == playlistId })
        playlistsFlow.value = mergeCustomPlaylists(
            playlistsFlow.value.filterIsInstance<StreamingPlaylist>().filterNot { it.id == playlistId }
        )
        return true
    }

    override suspend fun removeSongsFromPlaylist(playlistId: String, songIds: List<String>): Boolean {
        val customList = loadCustomStreamingPlaylists()
        val customIdx = customList.indexOfFirst { it.id == playlistId }
        if (customIdx >= 0) {
            val target = customList[customIdx]
            val toRemove = songIds.toSet()
            val remainingTracks = target.getTracks().filterNot { it.id in toRemove }
            val updated = customList.toMutableList()
            updated[customIdx] = target.copy(songCount = remainingTracks.size, tracks = remainingTracks)
            saveCustomStreamingPlaylists(updated)
            playlistsFlow.value = mergeCustomPlaylists(
                playlistsFlow.value.filterIsInstance<StreamingPlaylist>().filterNot { it.id.contains("::playlist::custom_") }
            )
            return true
        }
        if (appSettings.offlineMode.value) return false
        val decodedPlaylist = decodePlaylistId(playlistId) ?: return false
        val serviceId = decodedPlaylist.first
        val providerPlaylistId = decodedPlaylist.second
        val providerSongIds = songIds.mapNotNull { decodeSongId(it)?.second ?: it }.filter { it.isNotBlank() }

        if (providerSongIds.isEmpty() || !isServiceConnected(serviceId)) {
            return false
        }

        val success = when (serviceId) {
            StreamingServiceId.JELLYFIN -> jellyfinClient.removeSongsFromPlaylist(providerPlaylistId, providerSongIds).isSuccess
            StreamingServiceId.SUBSONIC -> {
                val songsResult = subsonicClient.getPlaylistSongs(providerPlaylistId, limit = 1000)
                val songs = songsResult.getOrElse { emptyList() }
                val indexesToRemove = providerSongIds.mapNotNull { id -> 
                    val index = songs.indexOfFirst { it.providerId == id }
                    if (index >= 0) index else null
                }
                if (indexesToRemove.isNotEmpty()) {
                    subsonicClient.updatePlaylist(providerPlaylistId, songIndexesToRemove = indexesToRemove).isSuccess
                } else false
            }
            else -> false
        }

        if (success) {
            syncPlaylists()
        }

        return success
    }

    private fun readFlacStreamInfo(file: java.io.File): Pair<Int, Int>? {
        return try {
            if (!file.exists() || file.length() < 42L) return null
            file.inputStream().use { input ->
                val buf = ByteArray(42)
                var totalRead = 0
                while (totalRead < buf.size) {
                    val n = input.read(buf, totalRead, buf.size - totalRead)
                    if (n <= 0) break
                    totalRead += n
                }
                if (totalRead < 42) return null
                if (buf[0] != 'f'.code.toByte() || buf[1] != 'L'.code.toByte() ||
                    buf[2] != 'a'.code.toByte() || buf[3] != 'C'.code.toByte()
                ) return null
                val blockType = buf[4].toInt() and 0x7F
                if (blockType != 0) return null
                val b18 = buf[18].toInt() and 0xFF
                val b19 = buf[19].toInt() and 0xFF
                val b20 = buf[20].toInt() and 0xFF
                val b21 = buf[21].toInt() and 0xFF
                val sampleRate = (b18 shl 12) or (b19 shl 4) or (b20 ushr 4)
                val bitDepth = (((b20 and 0x01) shl 4) or (b21 ushr 4)) + 1
                if (sampleRate > 0 && bitDepth in 8..32) sampleRate to bitDepth else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureLocalPlaybackFormat(songId: String, localFile: java.io.File) {
        val song = synchronized(downloadIndexLock) { downloadedSongsMap[songId] }
            ?: songCache[songId]
            ?: streamingCacheIndex.song(songId)
        val ext = localFile.extension.lowercase(Locale.ROOT)
        val isLossless = ext in setOf("flac", "wav", "alac", "aiff")
        val existing = ResolvedPlaybackFormat.get(songId)
        val existingLosslessMismatch = existing != null && existing.isLossless != isLossless
        val existingCodecMismatch = existing != null && ext.isNotBlank() &&
            !existing.codec.equals(ext, ignoreCase = true) && !existing.isLossless
        if (existing != null && existing.bitrate > 0 && existing.bitDepth > 0 &&
            !existingLosslessMismatch && !existingCodecMismatch
        ) {
            return
        }
        val flacInfo = if (ext == "flac") readFlacStreamInfo(localFile) else null
        val sampleRate = flacInfo?.first ?: song?.sampleRate?.takeIf { it > 0 } ?: 44_100
        val bitDepth = flacInfo?.second ?: if (isLossless) 24 else 16
        val durationMs = song?.duration?.takeIf { it > 0L }
            ?: StreamingPlaybackMetadata.get(songId)?.durationMs?.takeIf { it > 0L }
            ?: 0L
        val computedBitrate = if (durationMs > 0L && localFile.length() > 0L) {
            ((localFile.length() * 8L * 1000L) / durationMs).toInt()
        } else {
            0
        }
        val bitrate = song?.bitrate?.takeIf { it > 0 }
            ?: computedBitrate.takeIf { it > 0 }
            ?: if (isLossless) 960_000 else 320_000
        val codec = song?.codec?.takeIf { it.isNotBlank() } ?: ext.uppercase(Locale.ROOT).ifBlank { "FLAC" }
        ResolvedPlaybackFormat.record(
            songId = songId,
            bitrate = bitrate,
            sampleRate = sampleRate,
            codec = codec,
            bitDepth = bitDepth,
            provider = if (isLossless) "VYBE Offline Lossless" else "VYBE Offline",
            isLossless = isLossless
        )
    }

    override fun getLocalDownloadedUri(songId: String): String? {
        val localFile = getDownloadFile(songId)
        if (localFile.exists() && localFile.length() > MIN_VALID_DOWNLOAD_BYTES) {
            ensureLocalPlaybackFormat(songId, localFile)
            return Uri.fromFile(localFile).toString()
        }
        return null
    }

    override suspend fun getStreamingUrl(songId: String): String? {
        decodeSongId(songId) ?: return null

        // 1. If downloaded, return the local downloaded file URI and ensure offline format metadata
        val localFile = getDownloadFile(songId)
        if (localFile.exists() && localFile.length() > MIN_VALID_DOWNLOAD_BYTES) {
            ensureLocalPlaybackFormat(songId, localFile)
            return Uri.fromFile(localFile).toString()
        }

        // 2. Check if offline mode is enabled - fallback to cache or return null
        if (appSettings.offlineMode.value) {
            val cached = songCache[songId] ?: streamingCacheIndex.song(songId)
            return cached?.streamingUrl
        }

        return resolveRemoteStreamingUrl(songId)
    }

    private suspend fun resolveRemoteStreamingUrl(songId: String): String? {
        val (serviceId, providerId) = decodeSongId(songId) ?: return null

        // Check if streaming is allowed by network settings
        val allowCellular = appSettings.allowCellularStreaming.value
        if (!NetworkUtils.canStream(context, allowCellular)) {
            return null // Network conditions don't allow streaming
        }

        // Check if service is connected
        if (!isServiceConnected(serviceId)) {
            return null // Provider is not connected
        }

        val requestedQuality = effectiveStreamingQuality()
        val attempts = mutableListOf<PlaybackResolutionTrace.Attempt>()

        fun formatOutcomeSummary(providerName: String): String {
            val fmt = ResolvedPlaybackFormat.get(songId)
            return if (fmt != null && fmt.provider.equals(providerName, ignoreCase = true) && fmt.bitrate > 0) {
                "${fmt.bitrate / 1000} kbps ${fmt.codec}"
            } else {
                "Resolved"
            }
        }

        if (serviceId == StreamingServiceId.YOUTUBE_MUSIC || serviceId == StreamingServiceId.JIOSAAVN) {
            val hifiUrl = tryPreferredHiFiSources(
                songId = songId,
                requestedQuality = requestedQuality,
                attempts = attempts,
                formatOutcomeSummary = ::formatOutcomeSummary
            )
            if (!hifiUrl.isNullOrBlank()) {
                return hifiUrl
            }
        }

        if (serviceId == StreamingServiceId.YOUTUBE_MUSIC) {
            suspend fun tryJioSaavn(qualityArg: String): String? {
                val resolved = resolveUnlessFailed(songId, "JioSaavn") {
                    resolveViaJioSaavn(songId, targetQuality = qualityArg)
                }
                if (!resolved.isNullOrBlank()) {
                    attempts += PlaybackResolutionTrace.Attempt("JioSaavn", formatOutcomeSummary("JioSaavn"), true)
                    PlaybackResolutionTrace.record(songId, requestedQuality, "JioSaavn", attempts)
                } else {
                    attempts += PlaybackResolutionTrace.Attempt("JioSaavn", "No match or cooldown", false)
                }
                return resolved
            }

            suspend fun tryYouTube(qualityArg: String): String? {
                val resolved = resolveViaYouTubeMusic(songId, providerId, qualityArg)
                if (!resolved.isNullOrBlank()) {
                    attempts += PlaybackResolutionTrace.Attempt("YouTube Music", formatOutcomeSummary("YouTube Music"), true)
                    PlaybackResolutionTrace.record(songId, requestedQuality, "YouTube Music", attempts)
                } else {
                    attempts += PlaybackResolutionTrace.Attempt("YouTube Music", "Unavailable", false)
                }
                return resolved
            }

            val url = when (requestedQuality) {
                "LOSSLESS" -> tryJioSaavn("HIGH") ?: tryYouTube("HIGH")
                "HIGH" -> tryJioSaavn("HIGH") ?: tryYouTube("HIGH")
                "NORMAL" -> tryJioSaavn("NORMAL") ?: tryYouTube("NORMAL")
                "LOW" -> tryYouTube("LOW") ?: tryJioSaavn("LOW")
                else -> tryJioSaavn("HIGH") ?: tryYouTube("HIGH")
            }
            if (!url.isNullOrBlank()) {
                return url
            }
        }

        if (serviceId == StreamingServiceId.JIOSAAVN) {
            val quality = effectiveStreamingQuality()
            val qualityKey = providerUrlKey(songId, quality)
            jioSaavnUrlCache[qualityKey]?.let { cached ->
                recordJioSaavnFormat(songId, cached)
                if (attempts.isNotEmpty()) {
                    attempts += PlaybackResolutionTrace.Attempt("JioSaavn", formatOutcomeSummary("JioSaavn"), true)
                    PlaybackResolutionTrace.record(songId, requestedQuality, "JioSaavn", attempts)
                }
                return cached.url
            }

            val resolvedUrl = jioSaavnClient.resolveStreamUrl(
                songId = providerId,
                quality = quality
            )
            if (!resolvedUrl.isNullOrBlank()) {
                val format = JioSaavnClient.getCachedFormat(providerId)
                val resolved = ResolvedProviderAudio(
                    url = resolvedUrl,
                    bitrate = format?.bitrate ?: when (quality) {
                        "LOW" -> 96_000
                        "NORMAL" -> 160_000
                        else -> 320_000
                    },
                    sampleRate = format?.sampleRate ?: 44_100,
                    codec = format?.codec ?: "AAC",
                    requestUserAgent = JioSaavnClient.USER_AGENT
                )
                jioSaavnUrlCache[qualityKey] = resolved
                recordJioSaavnFormat(songId, resolved)
                if (attempts.isNotEmpty()) {
                    attempts += PlaybackResolutionTrace.Attempt("JioSaavn", formatOutcomeSummary("JioSaavn"), true)
                    PlaybackResolutionTrace.record(songId, requestedQuality, "JioSaavn", attempts)
                }
                songCache[songId]?.let { song ->
                    val updated = song.copy(
                        streamingUrl = resolvedUrl,
                        bitrate = resolved.bitrate,
                        sampleRate = resolved.sampleRate,
                        codec = resolved.codec
                    )
                    songCache[songId] = updated
                    streamingCacheIndex.record(updated)
                }
            }
            return resolvedUrl
        }

        val bitrate = desiredBitrateKbps()
        val wantsOriginalLossless = effectiveStreamingQuality() == "LOSSLESS"

        val resolved = when (serviceId) {
            // The download/raw endpoints return the untouched source file and avoid an
            // accidental MP3 transcode in the server's universal streaming endpoint.
            StreamingServiceId.SUBSONIC -> if (wantsOriginalLossless) {
                subsonicClient.buildDownloadUrl(providerId, format = "raw")
            } else {
                subsonicClient.buildStreamUrl(providerId, bitrate)
            }
            StreamingServiceId.JELLYFIN -> if (wantsOriginalLossless) {
                jellyfinClient.buildDownloadUrl(providerId)
            } else {
                jellyfinClient.buildStreamUrl(providerId, bitrate)
            }
            else -> null
        }

        if (!resolved.isNullOrBlank()) {
            val existing = songCache[songId]
            if (existing != null) {
                songCache[songId] = existing.copy(streamingUrl = resolved)
            }
        }

        return resolved
    }

    override fun reportStreamingFailure(songId: String) {
        val failedProvider = ResolvedPlaybackFormat.get(songId)?.provider
        if (!failedProvider.isNullOrBlank()) {
            val songFailures = providerFailures.computeIfAbsent(songId) { ConcurrentHashMap() }
            if (songFailures.size > 16) songFailures.clear()
            songFailures[failedProvider.lowercase(Locale.ROOT)] = System.currentTimeMillis() + PROVIDER_FAILURE_COOLDOWN_MS
        }

        qobuzUrlCache.keys.removeAll { it.startsWith("$songId|") }
        externalLosslessUrlCache.keys.removeAll { it.startsWith("$songId|") }
        jioSaavnUrlCache.keys.removeAll { it.startsWith("$songId|") }
        songCache[songId]?.let { song ->
            if (song.streamingUrl?.startsWith("file:", ignoreCase = true) != true) {
                val cleared = song.copy(
                    streamingUrl = null,
                    bitrate = null,
                    sampleRate = null,
                    codec = null
                )
                songCache[songId] = cleared
                streamingCacheIndex.record(cleared)
            }
        }
        ResolvedPlaybackFormat.forget(songId)
        Log.w("StreamingMusicRepo", "Invalidated failed ${failedProvider ?: "cached"} stream for $songId")
    }

    override suspend fun testQobuzConnection(
        appId: String,
        appSecret: String,
        userAuthToken: String
    ): Result<String> = qobuzClient.testCredentials(appId, appSecret, userAuthToken)

    override suspend fun refetchSongDetailsAndSource(songId: String): StreamingSong? {
        forceRefreshStreamingSource(songId)
        val (serviceId, providerId) = decodeSongId(songId) ?: return null
        var refreshedSong = songCache[songId] ?: streamingCacheIndex.song(songId)

        if (serviceId == StreamingServiceId.YOUTUBE_MUSIC) {
            val resolvedDetails = withTimeoutOrNull(4_000L) {
                youtubeMusicClient.resolveSongDetails(providerId)
            }
            val matchedProviderSong = if (resolvedDetails != null &&
                LosslessTrackMatcher.isMeaningfulArtist(resolvedDetails.artist)
            ) {
                resolvedDetails
            } else {
                val cachedMeta = StreamingPlaybackMetadata.get(songId)
                val searchQuery = listOfNotNull(
                    refreshedSong?.title?.takeIf { it.isNotBlank() } ?: cachedMeta?.title?.takeIf { it.isNotBlank() },
                    refreshedSong?.artist?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                        ?: cachedMeta?.artist?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                ).joinToString(" ").ifBlank { providerId }

                val candidateSongs = youtubeMusicClient.searchSongs(searchQuery, limit = 8).getOrNull().orEmpty()
                candidateSongs.firstOrNull { it.providerId == providerId }
                    ?: resolvedDetails
                    ?: youtubeMusicClient.searchSongs(providerId, limit = 3).getOrNull()
                        ?.firstOrNull { it.providerId == providerId }
            }

            if (matchedProviderSong != null) {
                val mapped = mapProviderSong(serviceId, matchedProviderSong)
                refreshedSong = if (refreshedSong != null) {
                    refreshedSong.copy(
                        title = mapped.title.ifBlank { refreshedSong.title },
                        artist = mapped.artist.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                            ?: refreshedSong.artist,
                        album = mapped.album.ifBlank { refreshedSong.album },
                        albumId = mapped.albumId ?: refreshedSong.albumId,
                        duration = mapped.duration.takeIf { it > 0L } ?: refreshedSong.duration,
                        artworkUri = mapped.artworkUri ?: refreshedSong.artworkUri
                    )
                } else {
                    mapped
                }
            }
        } else if (serviceId == StreamingServiceId.JIOSAAVN) {
            val tracks = jioSaavnClient.searchTracks(
                query = refreshedSong?.let { "${it.title} ${it.artist}".trim() }.orEmpty().ifBlank { providerId },
                limit = 5
            )
            val matched = tracks.firstOrNull { it.id == providerId }
            if (matched != null) {
                val durMs = if (matched.durationMs > 0L) matched.durationMs else (refreshedSong?.duration ?: 0L)
                refreshedSong = (refreshedSong ?: StreamingSong(
                    id = songId,
                    title = matched.title,
                    artist = matched.artist,
                    album = matched.album ?: "",
                    duration = durMs,
                    artworkUri = matched.artworkUrl,
                    sourceType = SourceType.JIOSAAVN,
                    streamingUrl = null,
                    previewUrl = null
                )).copy(
                    title = matched.title.ifBlank { refreshedSong?.title.orEmpty() },
                    artist = matched.artist.ifBlank { refreshedSong?.artist.orEmpty() },
                    album = matched.album?.ifBlank { refreshedSong?.album.orEmpty() } ?: refreshedSong?.album.orEmpty(),
                    duration = durMs,
                    artworkUri = matched.artworkUrl ?: refreshedSong?.artworkUri
                )
            }
        }

        refreshedSong?.let { song ->
            songCache[songId] = song
            StreamingPlaybackMetadata.remember(songId, song.title, song.artist, song.duration)
            streamingCacheIndex.record(song)
        }

        val resolvedUrl = getStreamingUrl(songId)
        val format = ResolvedPlaybackFormat.get(songId)
        val latest = songCache[songId] ?: refreshedSong ?: streamingCacheIndex.song(songId)
        if (latest != null) {
            val updated = latest.copy(
                streamingUrl = resolvedUrl ?: latest.streamingUrl,
                bitrate = format?.bitrate ?: latest.bitrate,
                sampleRate = format?.sampleRate ?: latest.sampleRate,
                codec = format?.codec ?: latest.codec
            )
            songCache[songId] = updated
            streamingCacheIndex.record(updated)
            StreamingPlaybackMetadata.remember(songId, updated.title, updated.artist, updated.duration)
            _songMetadataUpdates.tryEmit(updated)
            return updated
        }
        return null
    }

    override fun forceRefreshStreamingSource(songId: String) {
        providerFailures.remove(songId)
        qobuzMisses.remove(songId)
        arcodMisses.remove(songId)
        hifiApiMisses.remove(songId)
        echoMisses.remove(songId)
        jioSaavnMisses.remove(songId)
        qobuzClient.resetHealth()
        arcodHiFiClient.resetHealth()
        hiFiApiClient.resetAll(HiFiApiClient.parseConfiguredUrls(appSettings.customHiFiApiUrls.value))
        listOf(
            appSettings.customEchoLosslessUrl.value.ifBlank { BuildConfig.VYBE_LOSSLESS_AUDIO_SERVICE_URL },
            appSettings.customEchoHighUrl.value.ifBlank { BuildConfig.VYBE_HIGH_QUALITY_AUDIO_SERVICE_URL }
        ).filter { it.isNotBlank() }.forEach(echoAudioExtensionClient::resetHealth)
        qobuzUrlCache.keys.removeAll { it.startsWith("$songId|") }
        externalLosslessUrlCache.keys.removeAll { it.startsWith("$songId|") }
        jioSaavnUrlCache.keys.removeAll { it.startsWith("$songId|") }
        songCache[songId]?.let { song ->
            val refreshed = if (song.streamingUrl?.startsWith("file:", ignoreCase = true) == true) {
                song.copy(streamingUrl = null)
            } else {
                song.copy(streamingUrl = null, bitrate = null, sampleRate = null, codec = null)
            }
            songCache[songId] = refreshed
            streamingCacheIndex.record(refreshed)
        }
        ResolvedPlaybackFormat.forget(songId)
        PlaybackResolutionTrace.forget(songId)
        Log.i("StreamingMusicRepo", "Hard refresh requested for $songId; provider ladder reset")
    }

    override suspend fun reportPlaybackStart(songId: String): Boolean {
        val decoded = decodeSongId(songId) ?: return false
        val (serviceId, providerId) = decoded
        if (!isServiceConnected(serviceId)) return false
        
        return when (serviceId) {
            StreamingServiceId.JELLYFIN -> jellyfinClient.reportPlaybackStart(providerId).isSuccess
            StreamingServiceId.SUBSONIC -> true // Subsonic typically only scrobbles during/at the end
            else -> false
        }
    }

    override suspend fun reportPlaybackStop(songId: String, positionMs: Long): Boolean {
        val decoded = decodeSongId(songId) ?: return false
        val (serviceId, providerId) = decoded
        if (!isServiceConnected(serviceId)) return false
        
        return when (serviceId) {
            StreamingServiceId.JELLYFIN -> jellyfinClient.reportPlaybackStop(providerId, positionMs * 10_000L).isSuccess // Convert ms to ticks
            StreamingServiceId.SUBSONIC -> subsonicClient.scrobble(providerId, true).isSuccess
            else -> false
        }
    }

    override suspend fun reportPlaybackProgress(songId: String, positionMs: Long, isPaused: Boolean): Boolean {
        val decoded = decodeSongId(songId) ?: return false
        val (serviceId, providerId) = decoded
        if (!isServiceConnected(serviceId)) return false

        return when (serviceId) {
            StreamingServiceId.JELLYFIN -> jellyfinClient.reportPlaybackProgress(providerId, positionMs * 10_000L, isPaused).isSuccess
            StreamingServiceId.SUBSONIC -> subsonicClient.reportPlaybackProgress(providerId, positionMs, isPaused).isSuccess
            else -> false
        }
    }

    /**
     * Invalidate cached streaming URL for a specific song.
     */
    fun invalidateStreamingUrlCache(songId: String) {
        songCache.remove(songId)
    }

    /**
     * Clear all cached streaming URLs so subsequent requests re-resolve.
     */
    fun invalidateAllStreamingUrlCache() {
        songCache.clear()
        restoreDownloadedSongsIntoSongCache()
    }

    private fun isPhonkOrFunkTrack(song: StreamingSong): Boolean {
        val text = "${song.title} ${song.album} ${song.genre.orEmpty()}".lowercase(Locale.ROOT)
        return text.contains("phonk") ||
            text.contains("montagem") ||
            text.contains("brazilian funk") ||
            text.contains("drift funk")
    }

    override suspend fun getRelatedTracks(songId: String, limit: Int): List<StreamingSong> {
        val seedSong = songCache[songId]
            ?: downloadedSongsMap[songId]
            ?: streamingCacheIndex.song(songId)
            ?: songsFlow.value.filterIsInstance<StreamingSong>().firstOrNull { it.id == songId }
        val seedIsPhonk = seedSong?.let(::isPhonkOrFunkTrack) == true
        fun isAllowedRelated(candidate: StreamingSong): Boolean {
            if (candidate.id == songId || !candidate.isPlayable) return false
            if (appSettings.hasBlockedArtistInCredit(candidate.artist, candidate.artistNames)) return false
            if (!seedIsPhonk && isPhonkOrFunkTrack(candidate)) return false
            if (chromahub.rhythm.app.util.RelatedTrackFilter.isDuplicateTitle(seedSong?.title, candidate.title)) return false
            return true
        }

        if (appSettings.offlineMode.value || !NetworkUtils.canStream(context, appSettings.allowCellularStreaming.value)) {
            val pool = (downloadedSongsFlow.value + streamingCacheIndex.songs.value).distinctBy { it.id }
            val seed = seedSong ?: pool.firstOrNull { it.id == songId }
            val filtered = pool.filter(::isAllowedRelated)
            if (seed == null) return filtered.take(limit.coerceAtLeast(1))
            val sameArtist = filtered.filter { artistCreditMatches(it.artist, it.artistNames, seed.artist) }
            val sameGenre = if (!seed.genre.isNullOrBlank()) {
                filtered.filter { it.genre.equals(seed.genre, ignoreCase = true) }
            } else emptyList()
            val prioritized = if (appSettings.contextQueuePreference.value == "GENRE_FIRST") {
                sameGenre + sameArtist + filtered
            } else {
                sameArtist + sameGenre + filtered
            }
            return chromahub.rhythm.app.util.RelatedTrackFilter.filterDistinctRelated(
                seedTitle = seed.title,
                candidates = prioritized,
                titleSelector = { it.title },
                idSelector = { it.id }
            ).take(limit.coerceAtLeast(1))
        }

        val decodedSong = decodeSongId(songId)
        val serviceId = decodedSong?.first ?: activeServiceId()
        val fetchLimit = maxOf(limit * 2, 40)
        val providerTracks = if (decodedSong != null) {
            when (serviceId) {
                StreamingServiceId.SUBSONIC -> subsonicClient.getRelatedTracks(decodedSong.second, fetchLimit)
                StreamingServiceId.JELLYFIN -> jellyfinClient.getRelatedTracks(decodedSong.second, fetchLimit)
                StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.getRelatedSongs(decodedSong.second, fetchLimit)
                StreamingServiceId.JIOSAAVN -> {
                    val artist = seedSong?.artist.orEmpty()
                    Result.success(
                        jioSaavnClient.searchTracks(artist, fetchLimit + 1)
                            .filter { it.id != decodedSong.second }
                            .map { it.toProviderSong() }
                    )
                }
                else -> Result.success(emptyList())
            }.getOrElse { emptyList() }
        } else emptyList()

        val directRelated = chromahub.rhythm.app.util.RelatedTrackFilter.filterDistinctRelated(
            seedTitle = seedSong?.title,
            candidates = providerTracks
                .map { mapProviderSong(serviceId, it) }
                .filter(::isAllowedRelated),
            titleSelector = { it.title },
            idSelector = { it.id }
        )

        val minDesired = (limit / 2).coerceAtLeast(5)
        if (directRelated.size >= minDesired || seedSong == null) {
            return directRelated.take(limit.coerceAtLeast(1))
        }

        val artistMatches = if (seedSong.artist.isNotBlank()) {
            runCatching {
                getArtistTopTracks(buildArtistId(serviceId, seedSong.artist), fetchLimit)
            }.getOrDefault(emptyList()).filter(::isAllowedRelated)
        } else emptyList()

        val searchFallback = if ((directRelated.size + artistMatches.size) < minDesired && seedSong.artist.isNotBlank()) {
            runCatching {
                searchSongs(seedSong.artist).filterIsInstance<StreamingSong>()
            }.getOrDefault(emptyList()).filter(::isAllowedRelated)
        } else emptyList()

        return chromahub.rhythm.app.util.RelatedTrackFilter.filterDistinctRelated(
            seedTitle = seedSong.title,
            candidates = directRelated + artistMatches + searchFallback,
            titleSelector = { it.title },
            idSelector = { it.id }
        ).take(limit.coerceAtLeast(1))
    }

    override suspend fun getArtistTopTracks(artistId: String, limit: Int): List<StreamingSong> {
        val artistName = extractArtistNameFromId(artistId)
        if (artistName.isBlank()) {
            return emptyList()
        }
        val primaryQuery = chromahub.rhythm.app.util.ArtistCollaborationUtils
            .canonicalArtistQueries(artistName)
            .firstOrNull()
            ?: artistName

        val isOnline = NetworkUtils.isNetworkAvailable(context) && !appSettings.offlineMode.value
        if (isOnline) {
            val serviceId = artistId.substringBefore("::", activeServiceId())
            if (isServiceConnected(serviceId)) {
                try {
                    val providerTracksResult = when (serviceId) {
                        StreamingServiceId.SUBSONIC -> subsonicClient.getArtistTopTracks(primaryQuery, limit)
                        StreamingServiceId.JELLYFIN -> jellyfinClient.getArtistTopTracks(primaryQuery, limit)
                        StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.getArtistTopSongsByName(artistName, limit)
                        StreamingServiceId.JIOSAAVN -> Result.success(
                            jioSaavnClient.searchTracks(primaryQuery, limit).map { it.toProviderSong() }
                        )
                        else -> Result.success(emptyList())
                    }
                    val providerTracks = providerTracksResult.getOrNull()
                    if (providerTracks != null && providerTracks.isNotEmpty()) {
                        val mapped = providerTracks.map { mapProviderSong(serviceId, it) }.distinctBy { it.id }
                        val strictMatches = mapped.filter {
                            artistCreditMatches(it.artist, it.artistNames, artistName) ||
                                artistCreditMatches(it.artist, it.artistNames, primaryQuery)
                        }
                        val resolved = if (strictMatches.isNotEmpty()) {
                            strictMatches.distinctBy { it.id }
                        } else {
                            mapped
                        }
                        return resolved.take(limit.coerceAtLeast(1))
                    }
                } catch (e: Exception) {
                    Log.w("StreamingMusicRepo", "Network getArtistTopTracks failed, falling back to offline", e)
                }
            }
        }

        // Offline / Failure Fallback:
        return cachedSongsForArtist(artistName).take(limit.coerceAtLeast(1))
    }

    override suspend fun getAlbumSongs(albumId: String): List<StreamingSong> {
        val decodedId = decodeAlbumId(albumId) ?: return emptyList()
        val providerAlbumId = decodedId.providerAlbumId
        val isOnline = NetworkUtils.isNetworkAvailable(context) && !appSettings.offlineMode.value
        
        var resolvedProviderAlbumId = providerAlbumId
        if (resolvedProviderAlbumId == null && isOnline) {
            val albumTitle = decodedId.title
            val albumArtist = decodedId.artist
            if (albumTitle.isNotBlank()) {
                val searchResults = when (decodedId.serviceId) {
                    StreamingServiceId.SUBSONIC -> subsonicClient.searchAlbums(albumTitle).getOrNull()
                    StreamingServiceId.JELLYFIN -> jellyfinClient.searchAlbums(albumTitle).getOrNull()
                    StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.searchAlbums(albumTitle).getOrNull()
                    StreamingServiceId.JIOSAAVN -> jioSaavnClient.searchAlbums(albumTitle).getOrNull()
                    else -> null
                }
                val titleMatches = searchResults.orEmpty().filter {
                    it.title.equals(albumTitle, ignoreCase = true)
                }
                val matchedAlbum = if (albumArtist.isBlank()) {
                    titleMatches.singleOrNull()
                } else {
                    titleMatches.firstOrNull {
                        artistCreditMatches(it.artist, emptyList(), albumArtist)
                    }
                }
                if (matchedAlbum != null) {
                    resolvedProviderAlbumId = matchedAlbum.providerId
                }
            }
        }

        if (isOnline && resolvedProviderAlbumId != null) {
            try {
                val providerSongs = when (decodedId.serviceId) {
                    StreamingServiceId.SUBSONIC -> subsonicClient.getAlbumSongs(resolvedProviderAlbumId).getOrNull()
                    StreamingServiceId.JELLYFIN -> jellyfinClient.getAlbumSongs(resolvedProviderAlbumId).getOrNull()
                    StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.getAlbumSongs(resolvedProviderAlbumId).getOrNull()
                    StreamingServiceId.JIOSAAVN -> jioSaavnClient.getAlbumTracks(resolvedProviderAlbumId)
                        .map { it.toProviderSong() }
                    else -> null
                }
                if (!providerSongs.isNullOrEmpty()) {
                    return providerSongs.mapNotNull { providerSong ->
                        try {
                            mapProviderSong(decodedId.serviceId, providerSong)
                        } catch (e: Exception) {
                            null
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("StreamingMusicRepo", "Network getAlbumSongs failed for album $albumId, falling back to offline", e)
            }
        }

        // Artist-track fallback: for singles / song-albums the server may not expose an album
        // object at all; query the artist's tracks and filter by album title instead.
        val albumTitle = decodedId.title
        val albumArtist = decodedId.artist
        if (isOnline && albumTitle.isNotBlank() && albumArtist.isNotBlank()) {
            try {
                val artistTracks = when (decodedId.serviceId) {
                    StreamingServiceId.SUBSONIC -> subsonicClient.getArtistTopTracks(albumArtist, limit = 100).getOrNull()
                    StreamingServiceId.JELLYFIN -> jellyfinClient.getArtistTopTracks(albumArtist, limit = 100).getOrNull()
                    StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.getArtistTopSongsByName(albumArtist, limit = 100).getOrNull()
                    else -> null
                }
                if (!artistTracks.isNullOrEmpty()) {
                    val filtered = artistTracks
                        .filter { it.album.equals(albumTitle, ignoreCase = true) }
                        .map { mapProviderSong(decodedId.serviceId, it) }
                    if (filtered.isNotEmpty()) return filtered
                }
            } catch (e: Exception) {
                Log.w("StreamingMusicRepo", "Artist-track fallback failed for album $albumId", e)
            }
        }

        // Offline / Failure Fallback:
        // 1. Try matching exactly by albumId
        val snapshot = downloadedSongsFlow.value
        val matchesByAlbumId = snapshot.filter { it.albumId == albumId }
        if (matchesByAlbumId.isNotEmpty()) {
            return matchesByAlbumId
        }
        
        // 2. Try matching by legacy title/artist
        if (albumTitle.isNotBlank()) {
            return snapshot.filter {
                it.album.equals(albumTitle, ignoreCase = true) &&
                (it.albumArtist.equals(albumArtist, ignoreCase = true) || it.artist.equals(albumArtist, ignoreCase = true))
            }
        }
        
        return emptyList()
    }

    override suspend fun getArtistAlbums(artistId: String): List<StreamingAlbum> {
        val artistName = extractArtistNameFromId(artistId)
        if (artistName.isBlank()) return emptyList()
        
        val isOnline = NetworkUtils.isNetworkAvailable(context) && !appSettings.offlineMode.value
        if (isOnline) {
            val serviceId = activeServiceId()
            if (isServiceConnected(serviceId)) {
                try {
                    val providerResult = when (serviceId) {
                        StreamingServiceId.SUBSONIC -> subsonicClient.getArtistAlbums(artistName)
                        StreamingServiceId.JELLYFIN -> jellyfinClient.getArtistAlbums(artistName)
                        StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.getArtistAlbumsByName(artistName)
                        else -> Result.success(emptyList())
                    }
                    val albums = providerResult.getOrNull()
                        ?.map { mapProviderAlbum(serviceId, it) }
                        ?.filter {
                            serviceId == StreamingServiceId.YOUTUBE_MUSIC ||
                                artistCreditMatches(it.artist, emptyList(), artistName)
                        }
                    if (!albums.isNullOrEmpty()) {
                        return if (serviceId == StreamingServiceId.YOUTUBE_MUSIC) albums else {
                            enrichAlbumsWithTrackCounts(serviceId, albums)
                        }
                    }
                } catch (e: Exception) {
                    Log.w("StreamingMusicRepo", "Network getArtistAlbums failed, falling back to offline", e)
                }
            }
        }

        // Offline / Failure Fallback:
        val artistSongs = cachedSongsForArtist(artistName).ifEmpty {
            downloadedSongsFlow.value.filter { it.artist.equals(artistName, ignoreCase = true) }
        }
        return deriveAlbumsFromSongs(artistSongs, 100)
    }
    
    private fun extractArtistNameFromId(artistId: String): String {
        // Handle multiple ID formats:
        // "JELLYFIN::artist::artist_name" -> "artist_name"
        if (artistId.contains("::")) {
            val parts = artistId.split("::") 
            if (parts.size >= 3 && parts[1] == "artist") {
                // Format: "JELLYFIN::artist::artist_name"
                return parts[2].replace("_", " ").trim()
            }
        }
        
        // "derived:JELLYFIN:artist:artist_name" -> "artist_name"
        if (artistId.contains(":artist:")) {
            val afterArtist = artistId.substringAfter(":artist:")
            return afterArtist.replace("_", " ").trim()
        }
        
        // Fallback: assume the whole ID is a name
        return artistId.replace("_", " ").trim()
    }

    private suspend fun resolveProviderArtistId(serviceId: String, artistName: String): String? {
        val providerArtists = when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.searchArtists(artistName, limit = 20)
            StreamingServiceId.JELLYFIN -> jellyfinClient.searchArtists(artistName, limit = 20)
            StreamingServiceId.YOUTUBE_MUSIC -> {
                val browseId = youtubeMusicClient.findArtistBrowseId(artistName)
                Result.success(
                    browseId?.let { listOf(ProviderArtist(providerId = it, name = artistName)) }.orEmpty()
                )
            }
            else -> Result.success(emptyList())
        }.getOrElse { emptyList() }

        val exactMatch = providerArtists.firstOrNull { it.name.equals(artistName, ignoreCase = true) }
        return (exactMatch ?: providerArtists.firstOrNull())?.providerId
    }

    override suspend fun getRelatedArtists(artistId: String, limit: Int): List<StreamingArtist> {
        if (appSettings.offlineMode.value) {
            return emptyList()
        }
        val artistName = extractArtistNameFromId(artistId)
        if (artistName.isBlank()) {
            return emptyList()
        }

        val serviceId = artistId.substringBefore("::", activeServiceId())
                val providerArtistId = resolveProviderArtistId(serviceId, artistName) ?: return emptyList()

        val providerArtists = when (serviceId) {
                    StreamingServiceId.SUBSONIC -> subsonicClient.getRelatedArtists(providerArtistId, limit)
                    StreamingServiceId.JELLYFIN -> jellyfinClient.getRelatedArtists(providerArtistId, limit)
            else -> Result.success(emptyList())
        }.getOrElse { emptyList() }

                return mapProviderArtists(serviceId, providerArtists)
    }

    private fun sniffAudioExtension(
        header: ByteArray,
        headerLen: Int,
        contentDisposition: String?,
        contentType: String?,
        targetUrl: String
    ): String {
        if (headerLen >= 4) {
            if (header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() &&
                header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte()
            ) return ".flac"
            if (header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()
            ) return ".ogg"
            if (header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte()
            ) return ".wav"
            if ((header[0].toInt() and 0xFF) == 0x1A && (header[1].toInt() and 0xFF) == 0x45 &&
                (header[2].toInt() and 0xFF) == 0xDF && (header[3].toInt() and 0xFF) == 0xA3
            ) return ".webm"
            if (headerLen >= 8 && header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
            ) return ".m4a"
            if (header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() &&
                header[2] == '3'.code.toByte()
            ) return ".mp3"
            if ((header[0].toInt() and 0xFF) == 0xFF && (header[1].toInt() and 0xE0) == 0xE0) {
                return ".mp3"
            }
        }
        if (targetUrl.contains("mime=audio%2Fwebm", ignoreCase = true) ||
            targetUrl.contains("mime=audio/webm", ignoreCase = true)
        ) return ".webm"
        if (targetUrl.contains("mime=audio%2Fmp4", ignoreCase = true) ||
            targetUrl.contains("mime=audio/mp4", ignoreCase = true)
        ) return ".m4a"
        return extractExtension(contentDisposition, contentType)
    }

    private fun parseContentRangeTotal(contentRange: String?): Long {
        if (contentRange.isNullOrBlank()) return -1L
        val totalStr = contentRange.substringAfter("/", "").trim()
        return totalStr.toLongOrNull() ?: -1L
    }

    private fun defaultDownloadUserAgent(serviceId: String): String = when (serviceId) {
        StreamingServiceId.YOUTUBE_MUSIC -> YouTubeClient.USER_AGENT_VISIONOS
        StreamingServiceId.JIOSAAVN -> JioSaavnClient.USER_AGENT
        StreamingServiceId.SUBSONIC, StreamingServiceId.JELLYFIN ->
            "Rhythm/${chromahub.rhythm.app.BuildConfig.VERSION_NAME} (Android)"
        else -> LosslessMediaProbe.DEFAULT_USER_AGENT
    }

    private fun isUnsupportedStreamPayload(contentType: String?, header: ByteArray, headerLen: Int): Boolean {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (mime.contains("text/html") ||
            mime.contains("application/json") ||
            mime.contains("application/xml") ||
            mime.contains("dash+xml") ||
            mime.contains("mpegurl") ||
            mime.contains("text/plain")
        ) {
            return true
        }
        if (headerLen >= 4) {
            val headText = String(header, 0, minOf(headerLen, 32), Charsets.ISO_8859_1)
                .trimStart()
                .lowercase(Locale.ROOT)
            if (headText.startsWith("<!doctype") ||
                headText.startsWith("<html") ||
                headText.startsWith("<mpd") ||
                headText.startsWith("#extm3u") ||
                headText.startsWith("{")
            ) {
                return true
            }
        }
        return false
    }

    private suspend fun downloadAudioToPartialFile(
        targetUrl: String,
        serviceId: String,
        partialFile: java.io.File,
        songTitle: String,
        songId: String,
        requestUserAgent: String? = null
    ): String {
        val effectiveUserAgent = requestUserAgent?.takeIf { it.isNotBlank() } ?: defaultDownloadUserAgent(serviceId)

        fun buildRequest(url: String, rangeHeader: String? = null): okhttp3.Request {
            val reqBuilder = okhttp3.Request.Builder()
                .url(url)
                .header("User-Agent", effectiveUserAgent)
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
            if (rangeHeader != null) {
                reqBuilder.header("Range", rangeHeader)
            }
            if (serviceId == StreamingServiceId.JELLYFIN) {
                jellyfinClient.getAccessToken()?.let { token ->
                    reqBuilder.header(
                        "Authorization",
                        "MediaBrowser Client=\"Rhythm\", Device=\"Rhythm Android\", DeviceId=\"rhythm-android-client\", Version=\"${chromahub.rhythm.app.BuildConfig.VERSION_NAME}\", Token=\"$token\""
                    )
                    reqBuilder.header("X-Emby-Token", token)
                }
            }
            return reqBuilder.build()
        }

        if (partialFile.exists()) {
            partialFile.delete()
        }
        streamingNotificationManager.notifyDownloadProgress(songTitle, 0L, -1L, songKey = songId)
        publishDownloadProgress(songId, -1f)

        val headerBytes = ByteArray(64)
        var headerCaptured = 0
        var bytesReadTotal = 0L
        var expectedTotalBytes = -1L
        var contentDisposition: String? = null
        var contentType: String? = null
        var lastNotifyTime = 0L
        var lastUiTime = 0L
        var resumeAttempt = 0

        while (true) {
            val rangeHeader = if (bytesReadTotal > 0L) "bytes=$bytesReadTotal-" else null
            val response = downloadHttpClient.newCall(buildRequest(targetUrl, rangeHeader)).execute()
            var shouldRetryResume = false
            try {
                if (!response.isSuccessful) {
                    throw java.io.IOException("HTTP ${response.code}")
                }
                if (bytesReadTotal > 0L && response.code != 206) {
                    bytesReadTotal = 0L
                    headerCaptured = 0
                    if (partialFile.exists()) partialFile.delete()
                }
                val respDisposition = response.header("Content-Disposition")
                val respType = response.header("Content-Type")
                if (contentDisposition == null) contentDisposition = respDisposition
                if (contentType == null) contentType = respType

                if (bytesReadTotal == 0L) {
                    val rangeTotal = parseContentRangeTotal(response.header("Content-Range")).takeIf { it > 0L }
                    val bodyLen = response.body.contentLength().takeIf { it > 0L }
                    expectedTotalBytes = rangeTotal ?: bodyLen ?: -1L
                }

                val buffer = ByteArray(65_536)
                response.body.byteStream().use { inputStream ->
                    java.io.BufferedOutputStream(java.io.FileOutputStream(partialFile, bytesReadTotal > 0L), 65_536).use { outputStream ->
                        var bytesRead: Int
                        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                            if (bytesRead == 0) continue
                            if (headerCaptured < headerBytes.size) {
                                val toCopy = minOf(bytesRead, headerBytes.size - headerCaptured)
                                System.arraycopy(buffer, 0, headerBytes, headerCaptured, toCopy)
                                headerCaptured += toCopy
                                if (headerCaptured >= 4 && isUnsupportedStreamPayload(respType, headerBytes, headerCaptured)) {
                                    throw java.io.IOException("Non-audio stream payload (${respType ?: "unknown"})")
                                }
                            }
                            outputStream.write(buffer, 0, bytesRead)
                            bytesReadTotal += bytesRead
                            val now = System.currentTimeMillis()
                            if (now - lastUiTime >= 100L || (expectedTotalBytes > 0L && bytesReadTotal >= expectedTotalBytes)) {
                                lastUiTime = now
                                publishDownloadProgress(
                                    songId,
                                    if (expectedTotalBytes > 0L) {
                                        (bytesReadTotal.toFloat() / expectedTotalBytes.toFloat()).coerceIn(0.01f, 0.99f)
                                    } else {
                                        -1f
                                    }
                                )
                            }
                            if (now - lastNotifyTime > 350L || (expectedTotalBytes > 0L && bytesReadTotal >= expectedTotalBytes)) {
                                lastNotifyTime = now
                                streamingNotificationManager.notifyDownloadProgress(
                                    songTitle,
                                    bytesReadTotal,
                                    expectedTotalBytes,
                                    songKey = songId
                                )
                            }
                        }
                        outputStream.flush()
                    }
                }
            } catch (ioe: java.io.IOException) {
                val msg = ioe.message.orEmpty()
                val nonRetryable = msg.startsWith("HTTP ") || msg.startsWith("Non-audio ")
                if (!nonRetryable && bytesReadTotal > 0L && resumeAttempt < 2) {
                    resumeAttempt++
                    shouldRetryResume = true
                } else {
                    throw ioe
                }
            } finally {
                response.close()
            }

            if (shouldRetryResume) continue

            if (bytesReadTotal <= MIN_VALID_DOWNLOAD_BYTES) {
                if (expectedTotalBytes <= 0L || bytesReadTotal < expectedTotalBytes) {
                    throw java.io.IOException("Stream too small or incomplete ($bytesReadTotal bytes)")
                }
            }
            if (expectedTotalBytes > 0L && bytesReadTotal < expectedTotalBytes) {
                if (resumeAttempt < 2) {
                    resumeAttempt++
                    continue
                }
                throw java.io.IOException("Incomplete stream ($bytesReadTotal/$expectedTotalBytes bytes)")
            }
            break
        }

        if (isUnsupportedStreamPayload(contentType, headerBytes, headerCaptured)) {
            throw java.io.IOException("Non-audio response (${contentType ?: "unknown"})")
        }

        return sniffAudioExtension(
            header = headerBytes,
            headerLen = headerCaptured,
            contentDisposition = contentDisposition,
            contentType = contentType,
            targetUrl = targetUrl
        )
    }

    override suspend fun downloadSong(song: StreamingSong): Boolean {
        if (song.id.isNotBlank()) {
            songCache[song.id] = song
            StreamingPlaybackMetadata.remember(
                songId = song.id,
                title = song.title,
                artist = song.artist,
                durationMs = song.duration
            )
        }
        return downloadSong(song.id)
    }

    override suspend fun downloadSong(songId: String): Boolean {
        if (isDownloaded(songId)) return true
        publishDownloadProgress(songId, -1f)
        val deferred = inFlightDownloads.computeIfAbsent(songId) {
            repositoryScope.async {
                executeDownloadSong(songId)
            }
        }
        return try {
            deferred.await()
        } finally {
            inFlightDownloads.remove(songId, deferred)
            publishDownloadProgress(songId, null)
        }
    }

    private suspend fun resolveDownloadUrlForAttempt(
        songId: String,
        serviceId: String,
        providerId: String,
        attemptIndex: Int,
        excludedYtClients: Set<String>,
        triedUrls: Set<String>
    ): String? {
        fun String?.validHttpUrl(): String? = this?.takeIf {
            (it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)) &&
                it !in triedUrls
        }

        if (attemptIndex == 0 || excludedYtClients.isEmpty()) {
            resolveRemoteStreamingUrl(songId).validHttpUrl()?.let { return it }
        }

        return when (serviceId) {
            StreamingServiceId.YOUTUBE_MUSIC -> {
                resolveViaYouTubeMusic(
                    songId = songId,
                    videoId = providerId,
                    quality = "HIGH",
                    excludeClientKeys = excludedYtClients
                ).validHttpUrl()
            }
            StreamingServiceId.JIOSAAVN -> {
                val fallbackQuality = if (attemptIndex == 1) "HIGH" else "NORMAL"
                val url = jioSaavnClient.resolveStreamUrl(providerId, fallbackQuality).validHttpUrl()
                if (url != null) {
                    val fmt = JioSaavnClient.getCachedFormat(providerId)
                    ResolvedPlaybackFormat.record(
                        songId = songId,
                        bitrate = fmt?.bitrate ?: if (fallbackQuality == "NORMAL") 160_000 else 320_000,
                        sampleRate = fmt?.sampleRate ?: 44_100,
                        codec = fmt?.codec ?: "AAC",
                        bitDepth = 16,
                        provider = "JioSaavn",
                        isLossless = false,
                        requestUserAgent = JioSaavnClient.USER_AGENT
                    )
                }
                url
            }
            StreamingServiceId.SUBSONIC -> {
                val primary = subsonicClient.buildDownloadUrl(providerId, format = "raw").validHttpUrl()
                primary ?: subsonicClient.buildStreamUrl(providerId, desiredBitrateKbps()).validHttpUrl()
            }
            StreamingServiceId.JELLYFIN -> {
                val primary = jellyfinClient.buildDownloadUrl(providerId).validHttpUrl()
                primary ?: jellyfinClient.buildStreamUrl(providerId, desiredBitrateKbps()).validHttpUrl()
            }
            else -> null
        }
    }

    private suspend fun executeDownloadSong(songId: String): Boolean = withContext(Dispatchers.IO) {
        lastDownloadErrors.remove(songId)
        if (isDownloaded(songId)) return@withContext true

        val (serviceId, providerId) = decodeSongId(songId) ?: run {
            lastDownloadErrors[songId] = "Unsupported track ID"
            return@withContext false
        }

        var song = synchronized(downloadIndexLock) { downloadedSongsMap[songId] }
            ?: songCache[songId]
            ?: streamingCacheIndex.song(songId)
            ?: songsFlow.value.filterIsInstance<StreamingSong>().firstOrNull { it.id == songId }
            ?: likedSongsFlow.value.firstOrNull { it.id == songId }

        if (song == null) {
            song = (getSongById(songId) as? StreamingSong)
        }
        if (song == null) {
            val meta = StreamingPlaybackMetadata.get(songId) ?: resolveTrackMetadataEntry(songId)
            if (meta != null) {
                song = buildLookupSong(songId, meta)
            }
        }
        val finalSong = song ?: run {
            lastDownloadErrors[songId] = "Track metadata unavailable"
            return@withContext false
        }

        if (StreamingPlaybackMetadata.get(songId) == null) {
            StreamingPlaybackMetadata.remember(
                songId = songId,
                title = finalSong.title,
                artist = finalSong.artist,
                durationMs = finalSong.duration
            )
        }
        val existingLocalFile = getDownloadFile(songId)
        if (existingLocalFile.exists()) {
            if (existingLocalFile.length() > MIN_VALID_DOWNLOAD_BYTES) {
                ensureLocalPlaybackFormat(songId, existingLocalFile)
                val recordedFormat = ResolvedPlaybackFormat.get(songId)
                val reconciledSong = finalSong.copy(
                    streamingUrl = Uri.fromFile(existingLocalFile).toString(),
                    bitrate = recordedFormat?.bitrate ?: finalSong.bitrate,
                    sampleRate = recordedFormat?.sampleRate ?: finalSong.sampleRate,
                    codec = recordedFormat?.codec ?: existingLocalFile.extension.uppercase(Locale.ROOT)
                )
                synchronized(downloadIndexLock) {
                    downloadedSongsMap[songId] = reconciledSong
                }
                songCache[songId] = reconciledSong
                streamingCacheIndex.record(reconciledSong)
                saveDownloadedSongsIndex()
                streamingNotificationManager.notifyDownloadComplete(
                    songTitle = reconciledSong.title,
                    songKey = songId,
                    artworkUri = reconciledSong.artworkUri
                )
                return@withContext true
            } else {
                existingLocalFile.delete()
            }
        }

        if (!NetworkUtils.canStream(context, appSettings.allowCellularStreaming.value)) {
            val msg = if (NetworkUtils.isNetworkAvailable(context)) {
                "Cellular downloads disabled (Wi-Fi only)"
            } else {
                "No internet connection"
            }
            lastDownloadErrors[songId] = msg
            streamingNotificationManager.notifyDownloadFailed(finalSong.title, msg, songKey = songId)
            return@withContext false
        }
        if (!isServiceConnected(serviceId)) {
            val msg = "Streaming service not connected"
            lastDownloadErrors[songId] = msg
            streamingNotificationManager.notifyDownloadFailed(finalSong.title, msg, songKey = songId)
            return@withContext false
        }

        val safeSongId = safeDownloadId(songId)
        val partialFile = java.io.File(downloadDirectory, "${safeSongId}.partial")
        var finalFile: java.io.File? = null
        try {
            val excludedYtClients = mutableSetOf<String>()
            val triedUrls = mutableSetOf<String>()
            var lastFailureMessage: String? = null
            var resolvedExt: String? = null

            for (attemptIndex in 0 until 5) {
                if (partialFile.exists()) partialFile.delete()
                val targetUrl = resolveDownloadUrlForAttempt(
                    songId = songId,
                    serviceId = serviceId,
                    providerId = providerId,
                    attemptIndex = attemptIndex,
                    excludedYtClients = excludedYtClients,
                    triedUrls = triedUrls
                )
                if (targetUrl.isNullOrBlank()) {
                    if (lastFailureMessage == null) {
                        lastFailureMessage = "Stream unavailable"
                    }
                    break
                }
                triedUrls.add(targetUrl)
                val activeFormat = ResolvedPlaybackFormat.get(songId)
                try {
                    resolvedExt = downloadAudioToPartialFile(
                        targetUrl = targetUrl,
                        serviceId = serviceId,
                        partialFile = partialFile,
                        songTitle = finalSong.title,
                        songId = songId,
                        requestUserAgent = activeFormat?.requestUserAgent
                    )
                    break
                } catch (attemptErr: Exception) {
                    if (attemptErr is CancellationException) throw attemptErr
                    lastFailureMessage = attemptErr.message ?: attemptErr.javaClass.simpleName
                    Log.w(
                        "StreamingMusicRepo",
                        "Download attempt ${attemptIndex + 1} failed for $songId (${activeFormat?.provider ?: serviceId}): $lastFailureMessage"
                    )
                    if (activeFormat?.provider.equals("YouTube Music", ignoreCase = true) &&
                        !activeFormat?.clientName.isNullOrBlank()
                    ) {
                        excludedYtClients.add(activeFormat!!.clientName!!)
                    }
                    reportStreamingFailure(songId)
                }
            }

            val ext = resolvedExt ?: run {
                val reason = lastFailureMessage ?: "Stream unavailable"
                lastDownloadErrors[songId] = reason
                streamingNotificationManager.notifyDownloadFailed(finalSong.title, reason, songKey = songId)
                return@withContext false
            }

            val targetFile = java.io.File(downloadDirectory, "$safeSongId$ext")
            finalFile = targetFile
            if (targetFile.exists()) targetFile.delete()
            if (!partialFile.renameTo(targetFile)) {
                partialFile.copyTo(targetFile, overwrite = true)
                partialFile.delete()
            }
            if (!targetFile.exists() || targetFile.length() <= 0L) {
                throw java.io.IOException("Failed to commit downloaded audio file")
            }

            val safeAlbumKey = (finalSong.albumId ?: "${finalSong.artist}_${finalSong.album}")
                .replace(":", "_").replace("/", "_").replace("\\", "_").replace(" ", "_").lowercase()
            val albumArtFile = java.io.File(downloadDirectory, "${safeAlbumKey}_album_art.jpg")
            val songArtFile = java.io.File(downloadDirectory, "${safeSongId}_art.jpg")

            val existingLocalArt: String? = when {
                albumArtFile.exists() && albumArtFile.length() > 0 -> Uri.fromFile(albumArtFile).toString()
                songArtFile.exists() && songArtFile.length() > 0 -> Uri.fromFile(songArtFile).toString()
                else -> synchronized(downloadIndexLock) {
                    downloadedSongsMap.values.firstOrNull {
                        (!it.albumId.isNullOrBlank() && it.albumId == finalSong.albumId ||
                            it.album.isNotBlank() && it.album.equals(finalSong.album, ignoreCase = true)) &&
                            it.artworkUri?.startsWith("file:") == true
                    }?.artworkUri
                }
            }

            val remoteArtworkUri = finalSong.artworkUri?.takeIf { it.isNotBlank() } ?: when (serviceId) {
                StreamingServiceId.SUBSONIC -> subsonicClient.buildCoverArtUrl(finalSong.albumId?.let { decodeSongId(it)?.second } ?: providerId)
                StreamingServiceId.JELLYFIN -> jellyfinClient.buildImageUrl(finalSong.albumId?.let { decodeSongId(it)?.second } ?: providerId)
                StreamingServiceId.YOUTUBE_MUSIC -> defaultArtworkFallback(songId)
                else -> null
            }

            // Commit the downloaded song immediately so it never stalls at 99% waiting on artwork/lyrics
            // and survives closing/reopening the app right after audio completes.
            val localSongUrl = Uri.fromFile(targetFile).toString()
            val recordedFormat = ResolvedPlaybackFormat.get(songId)
            val cachedRich = songCache[songId] ?: streamingCacheIndex.song(songId)
            val resolvedArtist = finalSong.artist.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                ?: cachedRich?.artist?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                ?: ""
            val resolvedTitle = finalSong.title.takeIf { it.isNotBlank() }
                ?: cachedRich?.title?.takeIf { it.isNotBlank() }
                ?: finalSong.id.substringAfter("::")
            val downloadedSong = finalSong.copy(
                title = resolvedTitle,
                artist = resolvedArtist,
                album = finalSong.album.ifBlank { cachedRich?.album.orEmpty() },
                albumId = finalSong.albumId ?: cachedRich?.albumId,
                artworkUri = existingLocalArt ?: remoteArtworkUri ?: cachedRich?.artworkUri,
                streamingUrl = localSongUrl,
                bitrate = recordedFormat?.bitrate ?: finalSong.bitrate,
                sampleRate = recordedFormat?.sampleRate ?: finalSong.sampleRate,
                codec = recordedFormat?.codec ?: ext.removePrefix(".").uppercase(Locale.ROOT)
            )

            withContext(kotlinx.coroutines.NonCancellable) {
                ensureLocalPlaybackFormat(songId, targetFile)
                chromahub.rhythm.app.infrastructure.service.player.AudioCacheManager.evictTrack(context, songId)
                synchronized(downloadIndexLock) {
                    downloadedSongsMap[songId] = downloadedSong
                }
                songCache[songId] = downloadedSong
                streamingCacheIndex.record(downloadedSong)
                saveDownloadedSongsIndex()
                finalFile = null
                _songMetadataUpdates.tryEmit(downloadedSong)
                publishDownloadProgress(songId, 1.0f)
                streamingNotificationManager.notifyDownloadComplete(
                    songTitle = downloadedSong.title,
                    songKey = songId,
                    artworkUri = downloadedSong.artworkUri ?: existingLocalArt ?: remoteArtworkUri
                )
            }

            repositoryScope.launch {
                if (existingLocalArt == null && !remoteArtworkUri.isNullOrBlank() &&
                    (remoteArtworkUri.startsWith("http://") || remoteArtworkUri.startsWith("https://"))
                ) {
                    try {
                        val artRequest = okhttp3.Request.Builder()
                            .url(remoteArtworkUri)
                            .header("User-Agent", "Rhythm/${chromahub.rhythm.app.BuildConfig.VERSION_NAME} (Android)")
                            .build()
                        artworkDownloadHttpClient.newCall(artRequest).execute().use { responseArt ->
                            if (responseArt.isSuccessful) {
                                val targetArtFile = if (!finalSong.albumId.isNullOrBlank() || finalSong.album.isNotBlank()) {
                                    albumArtFile
                                } else {
                                    songArtFile
                                }
                                responseArt.body.byteStream().use { artInput ->
                                    targetArtFile.outputStream().use { artOutput ->
                                        artInput.copyTo(artOutput)
                                    }
                                }
                                if (targetArtFile.exists() && targetArtFile.length() > 0) {
                                    val offlineArtUri = Uri.fromFile(targetArtFile).toString()
                                    val withOfflineArt = synchronized(downloadIndexLock) {
                                        val current = downloadedSongsMap[songId] ?: downloadedSong
                                        current.copy(artworkUri = offlineArtUri).also {
                                            downloadedSongsMap[songId] = it
                                        }
                                    }
                                    songCache[songId] = withOfflineArt
                                    streamingCacheIndex.record(withOfflineArt)
                                    saveDownloadedSongsIndex()
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w("StreamingMusicRepo", "Offline artwork cache skipped for $songId: ${e.message}")
                    }
                }
                try {
                    val lyricsData: String? = when (serviceId) {
                        StreamingServiceId.YOUTUBE_MUSIC -> {
                            val ytmText = youtubeMusicClient.getLyrics(providerId)
                            if (!ytmText.isNullOrBlank()) ytmText else null
                        }
                        StreamingServiceId.SUBSONIC -> subsonicClient.getLyrics(providerId, finalSong.artist, finalSong.title).getOrNull()?.let {
                            it.getSyncedLyricsOrNull() ?: it.plainLyrics
                        }
                        StreamingServiceId.JELLYFIN -> jellyfinClient.getLyrics(providerId, finalSong.artist, finalSong.title).getOrNull()?.let {
                            it.getSyncedLyricsOrNull() ?: it.plainLyrics
                        }
                        else -> null
                    }

                    val isProviderTimed = !lyricsData.isNullOrBlank() && Regex("\\[\\d{1,3}:\\d{2}").containsMatchIn(lyricsData)
                    val lrcLibLookup: suspend () -> String? = {
                        try {
                            val cleanArtist = finalSong.artist.replace(Regex("(?i)\\s*-\\s*topic\\b"), "").trim()
                            val cleanTitle = finalSong.title.replace(Regex("\\[.*?]|\\(.*?\\)"), "").trim()
                            val encArtist = java.net.URLEncoder.encode(cleanArtist, "UTF-8")
                            val encTitle = java.net.URLEncoder.encode(cleanTitle, "UTF-8")
                            val durationParam = (finalSong.duration / 1000L).takeIf { it in 10..3600 }?.let { "&duration=$it" } ?: ""
                            val lrcUrl = "https://lrclib.net/api/get?artist_name=$encArtist&track_name=$encTitle$durationParam"
                            val lrcReq = okhttp3.Request.Builder().url(lrcUrl).header("User-Agent", "VYBE/1.0.0").build()
                            downloadHttpClient.newCall(lrcReq).execute().use { lrcResp ->
                                if (lrcResp.isSuccessful) {
                                    val jsonStr = lrcResp.body.string()
                                    val lrcJson = org.json.JSONObject(jsonStr)
                                    val synced = lrcJson.optString("syncedLyrics").takeIf { it.isNotBlank() }
                                    val plain = lrcJson.optString("plainLyrics").takeIf { it.isNotBlank() }
                                    synced ?: plain
                                } else null
                            }
                        } catch (_: Exception) { null }
                    }
                    val finalLyrics: String? = if (isProviderTimed) {
                        lyricsData
                    } else {
                        lrcLibLookup()?.takeIf { Regex("\\[\\d{1,3}:\\d{2}").containsMatchIn(it) || lyricsData.isNullOrBlank() }
                            ?: lyricsData
                    }

                    if (!finalLyrics.isNullOrBlank()) {
                        val lrcFile = java.io.File(downloadDirectory, "${safeSongId}.lrc")
                        lrcFile.writeText(finalLyrics, Charsets.UTF_8)
                    }
                } catch (e: Exception) {
                    Log.w("StreamingMusicRepo", "Failed to cache offline lyrics for $songId: ${e.message}")
                }
            }

            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            val reason = e.message ?: e.javaClass.simpleName
            lastDownloadErrors[songId] = reason
            Log.e("StreamingMusicRepo", "Error downloading song $songId", e)
            if (partialFile.exists()) partialFile.delete()
            finalFile?.let { if (it.exists()) it.delete() }
            try {
                streamingNotificationManager.notifyDownloadFailed(finalSong.title, reason, songKey = songId)
            } catch (_: Exception) {}
            false
        }
    }

    override suspend fun removeDownload(songId: String): Boolean = withContext(Dispatchers.IO) {
        val file = getDownloadFile(songId)
        val deletedFile = if (file.exists()) file.delete() else true

        val safeIds = listOf(safeDownloadId(songId), legacySafeDownloadId(songId)).distinct()
        for (safeSongId in safeIds) {
            for (candidateExt in AUDIO_EXTENSIONS) {
                val candidate = java.io.File(downloadDirectory, "$safeSongId$candidateExt")
                if (candidate.exists()) {
                    candidate.delete()
                }
            }
            val songArtFile = java.io.File(downloadDirectory, "${safeSongId}_art.jpg")
            if (songArtFile.exists()) {
                songArtFile.delete()
            }
            val songLrcFile = java.io.File(downloadDirectory, "${safeSongId}.lrc")
            if (songLrcFile.exists()) {
                songLrcFile.delete()
            }
        }
        
        val removedSong = synchronized(downloadIndexLock) { downloadedSongsMap.remove(songId) }
        if (removedSong != null) {
            saveDownloadedSongsIndex()

            val safeAlbumKey = (removedSong.albumId ?: "${removedSong.artist}_${removedSong.album}")
                .replace(":", "_").replace("/", "_").replace("\\", "_").replace(" ", "_").lowercase()
            val anyRemainingInAlbum = synchronized(downloadIndexLock) {
                downloadedSongsMap.values.any { other ->
                    val otherAlbumKey = (other.albumId ?: "${other.artist}_${other.album}")
                        .replace(":", "_").replace("/", "_").replace("\\", "_").replace(" ", "_").lowercase()
                    otherAlbumKey == safeAlbumKey
                }
            }
            if (!anyRemainingInAlbum) {
                val albumArtFile = java.io.File(downloadDirectory, "${safeAlbumKey}_album_art.jpg")
                if (albumArtFile.exists()) {
                    albumArtFile.delete()
                }
            }
        }
        
        deletedFile || (removedSong != null)
    }

    override suspend fun isDownloaded(songId: String): Boolean = withContext(Dispatchers.IO) {
        val file = getDownloadFile(songId)
        val indexed = synchronized(downloadIndexLock) { downloadedSongsMap.containsKey(songId) }
        if (indexed && file.exists() && file.length() > MIN_VALID_DOWNLOAD_BYTES) {
            return@withContext true
        }
        file.exists() && file.length() > MIN_VALID_DOWNLOAD_BYTES && indexed
    }

    override fun getDownloadedSongs(): Flow<List<StreamingSong>> = downloadedSongsFlow.asStateFlow()

    override fun getDownloadProgress(): Flow<Map<String, Float>> = downloadProgressFlow.asStateFlow()

    override fun getCachedSongs(): Flow<List<StreamingSong>> =
        kotlinx.coroutines.flow.combine(
            streamingCacheIndex.songs,
            chromahub.rhythm.app.infrastructure.service.player.AudioCacheManager.cacheVersion
        ) { indexedSongs, _ ->
            indexedSongs.filter { song ->
                chromahub.rhythm.app.infrastructure.service.player.AudioCacheManager
                    .hasAnyFullyCachedAudio(context, song.id)
            }
        }

    override suspend fun getRandomSongs(limit: Int): List<StreamingSong> {
        if (appSettings.offlineMode.value) {
            return downloadedSongsFlow.value.shuffled().take(limit.coerceAtLeast(1))
        }
        val serviceId = activeServiceId()
        if (!isServiceConnected(serviceId)) {
            return emptyList()
        }

        val providerResult: Result<List<ProviderSong>> = when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.getRandomSongs(limit)
            StreamingServiceId.JELLYFIN -> jellyfinClient.getRandomSongs(limit)
            StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.getRandomSongs(limit)
            StreamingServiceId.JIOSAAVN -> Result.success(
                listOf("punjabi", "hindi", "english", "tamil", "telugu")
                    .flatMap { language -> jioSaavnClient.getTrending(language, limit) }
                    .distinctBy { it.id }
                    .shuffled()
                    .take(limit)
                    .map { it.toProviderSong() }
            )
            else -> Result.success(emptyList())
        }

        return providerResult.getOrElse { emptyList() }
            .map { mapProviderSong(serviceId, it) }
    }

    override suspend fun getAlbumList(type: String, limit: Int): List<StreamingAlbum> {
        if (!appSettings.offlineMode.value) {
            val serviceId = activeServiceId()
            if (isServiceConnected(serviceId)) {
                try {
                    val providerResult = when (serviceId) {
                        StreamingServiceId.SUBSONIC -> subsonicClient.getAlbumList(type, limit)
                        StreamingServiceId.JELLYFIN -> jellyfinClient.getAlbumList(type, limit)
                        StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.getNewReleases(limit)
                        else -> Result.success(emptyList())
                    }
                    val albums = providerResult.getOrNull()?.map { mapProviderAlbum(serviceId, it) }
                    if (!albums.isNullOrEmpty()) {
                        return if (serviceId == StreamingServiceId.YOUTUBE_MUSIC) albums else {
                            enrichAlbumsWithTrackCounts(serviceId, albums)
                        }
                    }
                } catch (e: Exception) {
                    Log.w("StreamingMusicRepo", "Network getAlbumList failed, falling back to offline", e)
                }
            }
        }

        // Offline / Failure Fallback:
        return deriveAlbumsFromSongs(downloadedSongsFlow.value, limit)
    }

    private suspend fun enrichAlbumsWithTrackCounts(
        serviceId: String,
        albums: List<StreamingAlbum>
    ): List<StreamingAlbum> {
        return withContext(Dispatchers.IO) {
            albums.map { album ->
                val providerAlbumId = album.externalId
                if (providerAlbumId.isNullOrBlank()) {
                    album
                } else {
                    val providerSongs = when (serviceId) {
                        StreamingServiceId.SUBSONIC -> subsonicClient.getAlbumSongs(providerAlbumId).getOrNull()
                        StreamingServiceId.JELLYFIN -> jellyfinClient.getAlbumSongs(providerAlbumId).getOrNull()
                        else -> null
                    }.orEmpty()

                    val tracks = providerSongs.mapNotNull { providerSong ->
                        try {
                            mapProviderSong(serviceId, providerSong)
                        } catch (_: Exception) {
                            null
                        }
                    }

                    album.copy(
                        songCount = tracks.size,
                        tracks = tracks
                    )
                }
            }
        }
    }

    override suspend fun searchSongs(query: String): List<PlayableItem> {
        if (appSettings.offlineMode.value) {
            val results = downloadedSongsFlow.value.filter {
                it.title.contains(query, ignoreCase = true) ||
                it.artist.contains(query, ignoreCase = true) ||
                it.album.contains(query, ignoreCase = true)
            }
            mergeCatalog(results)
            return results
        }
        val serviceId = activeServiceId()
        if (!isServiceConnected(serviceId)) {
            clearInMemoryCatalog()
            return emptyList()
        }

        val mappedSongs = if (serviceId == StreamingServiceId.JIOSAAVN) {
            // JioSaavn is excellent for licensed regional releases, while niche/slowed titles
            // often exist only on YouTube Music. Query both in parallel so Search never becomes
            // an empty-source dead end, but keep JioSaavn results first for quality matching.
            coroutineScope {
                val jioDeferred = async { jioSaavnClient.searchSongs(query, SEARCH_LIMIT).getOrElse { emptyList() } }
                val youtubeDeferred = async {
                    withTimeoutOrNull(6_000L) {
                        youtubeMusicClient.searchSongs(query, SEARCH_LIMIT).getOrElse { emptyList() }
                    }.orEmpty()
                }
                val jioSongs = jioDeferred.await().map { mapProviderSong(StreamingServiceId.JIOSAAVN, it) }
                val youtubeSongs = youtubeDeferred.await().map { mapProviderSong(StreamingServiceId.YOUTUBE_MUSIC, it) }
                val merged = (jioSongs + youtubeSongs)
                    .distinctBy { song ->
                        normalizeKey(song.title) + "|" + normalizeKey(song.artist)
                    }
                chromahub.rhythm.app.util.SearchResultRanker.rankSongs(
                    rawQuery = query,
                    candidates = merged,
                    titleSelector = { it.title },
                    artistSelector = { it.artist }
                ).take(SEARCH_LIMIT)
            }
        } else if (serviceId == StreamingServiceId.YOUTUBE_MUSIC) {
            // Query YouTube Music and JioSaavn in parallel so regional/exact tracks never go missing
            // when a single provider misses or returns sparse hits.
            val cleanedQuery = chromahub.rhythm.app.util.SearchResultRanker.cleanQuery(query)
            coroutineScope {
                val ytmDeferred = async {
                    youtubeMusicClient.searchSongs(query, SEARCH_LIMIT).getOrElse { emptyList() }
                }
                val jioDeferred = async {
                    withTimeoutOrNull(5_500L) {
                        jioSaavnClient.searchSongs(cleanedQuery, 20).getOrElse { emptyList() }
                    }.orEmpty()
                }
                val ytmSongs = ytmDeferred.await().toMutableList()
                if (ytmSongs.size < 5) {
                    val broadSongs = withTimeoutOrNull(5_000L) {
                        youtubeMusicClient.searchAll(cleanedQuery, SEARCH_LIMIT).getOrNull()?.songs.orEmpty()
                    }.orEmpty()
                    ytmSongs.addAll(broadSongs)
                }
                val mappedYtm = ytmSongs
                    .distinctBy { it.providerId }
                    .map { mapProviderSong(StreamingServiceId.YOUTUBE_MUSIC, it) }
                val mappedJio = jioDeferred.await()
                    .map { mapProviderSong(StreamingServiceId.JIOSAAVN, it) }
                val merged = (mappedYtm + mappedJio)
                    .distinctBy { song ->
                        normalizeKey(song.title) + "|" + normalizeKey(song.artist)
                    }
                chromahub.rhythm.app.util.SearchResultRanker.rankSongs(
                    rawQuery = query,
                    candidates = merged,
                    titleSelector = { it.title },
                    artistSelector = { it.artist }
                ).take(SEARCH_LIMIT)
            }
        } else {
            val providerResult: Result<List<ProviderSong>> = when (serviceId) {
                StreamingServiceId.SUBSONIC -> subsonicClient.searchSongs(query, SEARCH_LIMIT)
                StreamingServiceId.JELLYFIN -> jellyfinClient.searchSongs(query, SEARCH_LIMIT)
                else -> Result.success(emptyList())
            }
            val songs = providerResult.getOrElse { emptyList() }.map { mapProviderSong(serviceId, it) }
            chromahub.rhythm.app.util.SearchResultRanker.rankSongs(
                rawQuery = query,
                candidates = songs,
                titleSelector = { it.title },
                artistSelector = { it.artist }
            )
        }

        if (serviceId == StreamingServiceId.YOUTUBE_MUSIC || serviceId == StreamingServiceId.JIOSAAVN) {
            rememberSongs(mappedSongs)
        } else {
            mergeCatalog(mappedSongs)
        }
        return mappedSongs
    }

    override suspend fun searchAlbums(query: String): List<AlbumItem> {
        if (appSettings.offlineMode.value) {
            return deriveAlbumsFromSongs(downloadedSongsFlow.value, SEARCH_LIMIT).filter {
                it.title.contains(query, ignoreCase = true) ||
                it.artist.contains(query, ignoreCase = true)
            }
        }
        val serviceId = activeServiceId()
        if (!isServiceConnected(serviceId)) {
            return emptyList()
        }
        val providerResult = when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.searchAlbums(query, SEARCH_LIMIT)
            StreamingServiceId.JELLYFIN -> jellyfinClient.searchAlbums(query, SEARCH_LIMIT)
            StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.searchAlbums(query, SEARCH_LIMIT)
            StreamingServiceId.JIOSAAVN -> jioSaavnClient.searchAlbums(query, SEARCH_LIMIT)
            else -> Result.success(emptyList())
        }
        return providerResult.getOrElse { emptyList() }.map { 
            mapProviderAlbum(serviceId, it)
        }
    }

    override suspend fun searchArtists(query: String): List<ArtistItem> {
        if (appSettings.offlineMode.value) {
            val songs = searchSongs(query).filterIsInstance<StreamingSong>()
            return buildDerivedArtistItems(activeServiceId(), songs)
        }
        val serviceId = activeServiceId()
        if (!isServiceConnected(serviceId)) {
            return emptyList()
        }

        val providerArtists = when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.searchArtists(query)
            StreamingServiceId.JELLYFIN -> jellyfinClient.searchArtists(query)
            StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.searchArtists(query)
            StreamingServiceId.JIOSAAVN -> jioSaavnClient.searchArtists(query)
            else -> Result.success(emptyList())
        }.getOrElse { emptyList() }

        if (providerArtists.isNotEmpty()) {
            return mapProviderArtists(serviceId, providerArtists)
        }

        val songs = searchSongs(query).filterIsInstance<StreamingSong>()
        return buildDerivedArtistItems(serviceId, songs)
    }

    override suspend fun searchPlaylists(query: String): List<PlaylistItem> {
        if (appSettings.offlineMode.value) {
            return emptyList()
        }
        val serviceId = activeServiceId()
        if (!isServiceConnected(serviceId)) {
            return emptyList()
        }

        val result = when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.searchPlaylists(query)
            StreamingServiceId.JELLYFIN -> jellyfinClient.searchPlaylists(query)
            StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.searchPlaylists(query)
            StreamingServiceId.JIOSAAVN -> jioSaavnClient.searchPlaylists(query)
            else -> Result.success(emptyList())
        }

        val providerPlaylists = result.getOrElse { emptyList() }
        if (serviceId == StreamingServiceId.YOUTUBE_MUSIC || serviceId == StreamingServiceId.JIOSAAVN) {
            return providerPlaylists.map { mapProviderPlaylist(serviceId, it) }
        }

        return providerPlaylists
            .map { providerPlaylist ->
                val tracks = fetchPlaylistTracks(serviceId, providerPlaylist.providerId)
                mapProviderPlaylist(serviceId, providerPlaylist, tracks)
            }
    }

    override fun getSongs(): Flow<List<PlayableItem>> = songsFlow.asStateFlow()

    override fun getAlbums(): Flow<List<AlbumItem>> = albumsFlow.asStateFlow()

    override fun getArtists(): Flow<List<ArtistItem>> = artistsFlow.asStateFlow()

    override fun getPlaylists(): Flow<List<PlaylistItem>> = playlistsFlow.asStateFlow()

    override suspend fun getSongById(id: String): PlayableItem? = songCache[id] ?: starredSongCache[id]

    fun getCachedSongSnapshot(id: String): StreamingSong? =
        songCache[id] ?: starredSongCache[id] ?: streamingCacheIndex.song(id)

    override suspend fun syncCatalog(
        limit: Int,
        onProgress: ((current: Int, total: Int, songsCount: Int) -> Unit)?
    ): List<StreamingSong> {
        // Never let the cache load finish after (and overwrite) a newly synced catalog.
        initialCatalogLoad.await()
        // Never queue a second sync behind a running one: join it and share its result.
        return catalogSync.run { syncCatalogLocked(limit, onProgress) }
    }

    override suspend fun isCatalogOutdated(): Boolean {
        if (appSettings.offlineMode.value) return false
        // Only Subsonic reports library changes; other services keep using the cache until a
        // manual refresh. A server that cannot vouch for its library (no lastModified, scan
        // running) is treated the same way rather than triggering a full fetch on every start.
        if (activeServiceId() != StreamingServiceId.SUBSONIC || !subsonicClient.isConnected()) return false
        // Once per process: the cached-start path runs on every library screen load, and a
        // sync it starts must not trigger further checks while the marker is still stale.
        if (!coldStartCatalogCheck.tryEnter()) return false
        val serverMarker = subsonicClient.getLibraryMarker() ?: return false
        return serverMarker != catalogLibraryMarker
    }

    private suspend fun syncCatalogLocked(
        limit: Int,
        onProgress: ((current: Int, total: Int, songsCount: Int) -> Unit)?
    ): List<StreamingSong> {
        if (appSettings.offlineMode.value) {
            val downloadedList = downloadedSongsFlow.value
            replaceCatalog(downloadedList)
            return downloadedList
        }
        val serviceId = activeServiceId()
        if (!isServiceConnected(serviceId)) {
            clearInMemoryCatalog()
            return emptyList()
        }

        if (serviceId == StreamingServiceId.YOUTUBE_MUSIC) {
            if (youtubeMusicClient.isSignedIn()) {
                // A signed-in account has a real library: liked songs plus uploads. Its liked
                // list is authoritative and drives account likes across devices.
                val likedProviderSongs = youtubeMusicClient.getLikedSongs(500)
                    .getOrElse { error ->
                        Log.w("StreamingMusicRepo", "YouTube Music liked songs failed", error)
                        emptyList()
                    }
                val libraryProviderSongs = youtubeMusicClient.getLibrarySongs(500)
                    .getOrElse { error ->
                        Log.w("StreamingMusicRepo", "YouTube Music library failed", error)
                        emptyList()
                    }
                val liked = mapProviderSongs(serviceId, likedProviderSongs)
                val library = mapProviderSongs(serviceId, libraryProviderSongs)
                if (liked.isNotEmpty()) {
                    applyStarredSongs(serviceId, liked)
                }
                when {
                    library.isNotEmpty() -> replaceCatalog(library)
                    liked.isNotEmpty() -> replaceCatalog(liked)
                    else -> {
                        // A brand-new account can have an empty library; keep the personalized
                        // home catalog browseable instead of showing a blank library.
                        val mapped = mapProviderSongs(
                            serviceId,
                            youtubeMusicClient.getRecommendations(100).getOrElse { error ->
                                Log.w("StreamingMusicRepo", "YouTube Music home fallback failed", error)
                                emptyList()
                            }
                        )
                        if (mapped.isNotEmpty()) mergeCatalog(mapped)
                    }
                }
                syncPlaylists()
                return songsFlow.value.filterIsInstance<StreamingSong>()
            }

            // Anonymous mode has no library to enumerate. Treat the personalized home feed as
            // the browseable catalog instead of making dozens of player requests or clearing the
            // user's view when YouTube is temporarily unreachable.
            val providerSongs = youtubeMusicClient.getRecommendations(100).getOrElse { error ->
                Log.w("StreamingMusicRepo", "YouTube Music catalog refresh failed", error)
                emptyList()
            }
            val mapped = mapProviderSongs(serviceId, providerSongs)
            if (mapped.isNotEmpty()) {
                mergeCatalog(mapped)
            }
            syncPlaylists()
            return mapped
        }

        // Sync artists directly from provider first so all artists appear immediately
        syncArtists()

        // Subsonic: skip the full album-by-album fetch while the server library is unchanged
        // since the catalog in memory (from the previous sync or the disk cache) was fetched.
        val libraryMarker = if (serviceId == StreamingServiceId.SUBSONIC) subsonicClient.getLibraryMarker() else null
        if (libraryMarker != null && libraryMarker == catalogLibraryMarker && songsFlow.value.isNotEmpty()) {
            Log.d("StreamingMusicRepo", "Server library unchanged; reusing catalog of ${songsFlow.value.size} songs")
            refreshSubsonicStarredSongs()
            syncPlaylists()
            return songsFlow.value.filterIsInstance<StreamingSong>()
        }

        val fetchComplete = java.util.concurrent.atomic.AtomicBoolean(true)
        val providerSongs = when (serviceId) {
            StreamingServiceId.SUBSONIC -> fetchSubsonicLibraryResumable(limit, onProgress) { fetchComplete.set(false) }
            StreamingServiceId.JELLYFIN -> jellyfinClient.fetchLibrarySongs(limit, onProgress)
            else -> Result.success(emptyList())
        }.getOrElse { emptyList() }

        val mappedSongs = mapProviderSongs(serviceId, providerSongs)
        // A partial fetch (skipped albums) is not marked, so the next sync fetches again.
        replaceCatalog(mappedSongs, libraryMarker?.takeIf { fetchComplete.get() && providerSongs.isNotEmpty() })
        if (serviceId == StreamingServiceId.SUBSONIC) {
            refreshSubsonicStarredSongs()
        }
        
        // Also sync playlists
        syncPlaylists()
        
        saveCatalogCache(serviceId)
        return mappedSongs
    }

    /**
     * Liked songs from one getStarred2 request, complete even when the library sync is partial.
     * On failure the liked ids derived from the synced songs are kept.
     */
    private suspend fun refreshSubsonicStarredSongs() {
        val serviceId = StreamingServiceId.SUBSONIC
        val starred = subsonicClient.getStarredSongs().getOrElse { e ->
            Log.w("StreamingMusicRepo", "getStarred2 failed; liked songs limited to the synced catalog", e)
            return
        }.map { mapProviderSong(serviceId, it) }

        applyStarredSongs(serviceId, starred)
        Log.d("StreamingMusicRepo", "Liked songs: ${starred.size} starred, ${starred.count { songCache.containsKey(it.id) }} in the synced catalog")
    }

    /**
     * Replaces one service's liked ids with the provider's authoritative list while keeping
     * other services' likes. The songs themselves are cached so likes outside the synced
     * catalog still resolve.
     */
    private fun applyStarredSongs(serviceId: String, starred: List<StreamingSong>) {
        val merged = StarredSongs.mergeLikedIds(likedSongIds, "$serviceId::", starred)
        likedSongIds.clear()
        likedSongIds.addAll(merged)
        starredSongCache.clear()
        starred.forEach { starredSongCache[it.id] = it }
        updateLikedSongsFlow()
    }

    /**
     * Full Subsonic fetch that checkpoints its progress after every album page, so a sync cut
     * short (app killed, screen left) continues where it stopped on the next sync instead of
     * starting over, as long as the server library is unchanged.
     */
    private suspend fun fetchSubsonicLibraryResumable(
        limit: Int,
        onProgress: ((current: Int, total: Int, songsCount: Int) -> Unit)?,
        onIncomplete: (() -> Unit)? = null
    ): Result<List<ProviderSong>> {
        val fetch = ResumableLibraryFetch(getLibraryFetchCheckpointDir(StreamingServiceId.SUBSONIC), catalogCacheWriter, gson)
        return fetch.fetch(subsonicClient.getLibraryLastModified(), limit, onProgress) { startAlbumOffset, pageLimit, progress, onPage ->
            subsonicClient.fetchLibrarySongs(pageLimit, progress, onIncomplete, startAlbumOffset, onPage)
        }
    }

    private fun syncLikedSongIdsFromProviderSongs(serviceId: String, providerSongs: List<ProviderSong>) {
        val servicePrefix = "$serviceId::"

        likedSongIds.removeIf { it.startsWith(servicePrefix) }

        providerSongs
            .asSequence()
            .filter { it.isFavorite }
            .map { encodeSongId(serviceId, it.providerId) }
            .forEach { likedSongIds.add(it) }
    }

    override suspend fun syncPlaylists(): List<StreamingPlaylist> {
        if (appSettings.offlineMode.value) {
            val custom = loadCustomStreamingPlaylists()
            playlistsFlow.value = custom
            return custom
        }
        val serviceId = activeServiceId()
        if (!isServiceConnected(serviceId)) {
            val custom = loadCustomStreamingPlaylists()
            playlistsFlow.value = custom
            return custom
        }

        if (serviceId == StreamingServiceId.YOUTUBE_MUSIC) {
            val providerPlaylists = if (youtubeMusicClient.isSignedIn()) {
                val library = youtubeMusicClient.getLibraryPlaylists(100).getOrElse { error ->
                    Log.w("StreamingMusicRepo", "YouTube Music library playlists failed", error)
                    emptyList()
                }
                val personalized = youtubeMusicClient.getPersonalizedPlaylists(50).getOrElse { error ->
                    Log.w("StreamingMusicRepo", "YouTube Music personalized playlists failed", error)
                    emptyList()
                }
                (personalized + library).distinctBy { it.providerId }.ifEmpty {
                    youtubeMusicClient.getFeaturedPlaylists(24).getOrElse { error ->
                        Log.w("StreamingMusicRepo", "YouTube Music featured playlists failed", error)
                        emptyList()
                    }
                }
            } else {
                youtubeMusicClient.getFeaturedPlaylists(24).getOrElse { error ->
                    Log.w("StreamingMusicRepo", "YouTube Music playlists failed", error)
                    emptyList()
                }
            }

            val existingByExternalId = playlistsFlow.value
                .filterIsInstance<StreamingPlaylist>()
                .mapNotNull { pl -> pl.externalId?.takeIf { it.isNotBlank() }?.let { ext -> ext to pl } }
                .toMap()
            val hydrationSemaphore = kotlinx.coroutines.sync.Semaphore(4)
            val playlists = coroutineScope {
                providerPlaylists.mapIndexed { index, providerPlaylist ->
                    async {
                        val existing = existingByExternalId[providerPlaylist.providerId]
                        val existingTracks = existing?.getTracks().orEmpty()
                        val needsHydration = (providerPlaylist.songCount <= 0 && existingTracks.isEmpty()) ||
                            (providerPlaylist.artworkUrl.isNullOrBlank() && existing?.artworkUri.isNullOrBlank())
                        val fetchedTracks = if (needsHydration && index < 24) {
                            hydrationSemaphore.acquire()
                            try {
                                withTimeoutOrNull(4_500L) {
                                    fetchPlaylistTracks(serviceId, providerPlaylist.providerId)
                                }.orEmpty()
                            } finally {
                                hydrationSemaphore.release()
                            }
                        } else {
                            existingTracks
                        }
                        val mapped = mapProviderPlaylist(serviceId, providerPlaylist, fetchedTracks)
                        if (mapped.songCount <= 0 && (existing?.songCount ?: 0) > 0) {
                            mapped.copy(songCount = existing!!.songCount)
                        } else {
                            mapped
                        }
                    }
                }.awaitAll()
            }
            val mergedPlaylists = mergeCustomPlaylists(playlists)
            playlistsFlow.value = mergedPlaylists
            // Persist account playlists and dynamic Replay/Mix cards so Library can render the
            // previous successful snapshot immediately on the next cold start.
            saveCatalogCache(serviceId)
            return mergedPlaylists
        }

        val result = when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.getPlaylists()
            StreamingServiceId.JELLYFIN -> jellyfinClient.getPlaylists()
            else -> Result.success(emptyList())
        }

        val playlists = coroutineScope {
            result.getOrElse { emptyList() }
                .map { providerPlaylist ->
                    async {
                        val tracks = fetchPlaylistTracks(serviceId, providerPlaylist.providerId)
                        mapProviderPlaylist(serviceId, providerPlaylist, tracks)
                    }
                }.awaitAll()
        }

        val mergedPlaylists = mergeCustomPlaylists(playlists)
        playlistsFlow.value = mergedPlaylists
        saveCatalogCache(serviceId)
        return mergedPlaylists
    }

    override suspend fun getAlbumById(id: String): AlbumItem? {
        albumsFlow.value.firstOrNull { it.id == id }?.let { return it }

        val decodedId = decodeAlbumId(id) ?: return null
        var providerAlbumId = decodedId.providerAlbumId
        
        val isOnline = NetworkUtils.isNetworkAvailable(context) && !appSettings.offlineMode.value
        if (isOnline) {
            if (providerAlbumId == null) {
                val albumTitle = decodedId.title
                val albumArtist = decodedId.artist
                if (albumTitle.isNotBlank()) {
                    val searchResults = when (decodedId.serviceId) {
                        StreamingServiceId.SUBSONIC -> subsonicClient.searchAlbums(albumTitle).getOrNull()
                        StreamingServiceId.JELLYFIN -> jellyfinClient.searchAlbums(albumTitle).getOrNull()
                        StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.searchAlbums(albumTitle).getOrNull()
                        else -> null
                    }
                    val matchedAlbum = searchResults?.firstOrNull {
                        it.title.equals(albumTitle, ignoreCase = true) &&
                        (albumArtist.isBlank() || it.artist.equals(albumArtist, ignoreCase = true))
                    } ?: searchResults?.firstOrNull()
                    if (matchedAlbum != null) {
                        providerAlbumId = matchedAlbum.providerId
                    }
                }
            }

            if (providerAlbumId != null) {
                try {
                    val providerResult = when (decodedId.serviceId) {
                        StreamingServiceId.SUBSONIC -> subsonicClient.getAlbumById(providerAlbumId)
                        StreamingServiceId.JELLYFIN -> jellyfinClient.getAlbumById(providerAlbumId)
                        StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.getAlbum(providerAlbumId)
                        else -> Result.failure(Exception("Unknown service"))
                    }
                    val mapped = providerResult.getOrNull()?.let {
                        mapProviderAlbum(decodedId.serviceId, it)
                    }
                    if (mapped != null) {
                        return mapped
                    }
                } catch (e: Exception) {
                    Log.w("StreamingMusicRepo", "Network getAlbumById failed, falling back to offline", e)
                }
            }
        }

        // Offline / Failure Fallback:
        val derived = deriveAlbumsFromSongs(downloadedSongsFlow.value, 100)
        derived.firstOrNull { it.id == id }?.let { return it }
        
        return derived.firstOrNull { derivedAlbum ->
            val derivedDecoded = decodeAlbumId(derivedAlbum.id)
            derivedDecoded != null && 
            derivedDecoded.title.equals(decodedId.title, ignoreCase = true) &&
            derivedDecoded.artist.equals(decodedId.artist, ignoreCase = true)
        }
    }

    override suspend fun getArtistById(id: String): ArtistItem? {
        artistsFlow.value.firstOrNull { it.id == id }?.let { return it }

        val artistName = extractArtistNameFromId(id)
        val queries = chromahub.rhythm.app.util.ArtistCollaborationUtils.canonicalArtistQueries(artistName)
        val isOnline = NetworkUtils.isNetworkAvailable(context) && !appSettings.offlineMode.value

        if (!isOnline) {
            if (artistName.isBlank()) return null
            val derivedArtists = buildArtistItems(activeServiceId(), downloadedSongsFlow.value)
            return derivedArtists.firstOrNull { it.id == id }
                ?: derivedArtists.firstOrNull {
                    chromahub.rhythm.app.util.ArtistCollaborationUtils.isEquivalentArtistName(it.name, artistName)
                }
        }

        if (artistName.isBlank()) {
            return null
        }

        val serviceId = id.substringBefore("::", activeServiceId())
        var providerArtist: ProviderArtist? = null
        for (query in queries) {
            val providerArtists = when (serviceId) {
                StreamingServiceId.SUBSONIC -> subsonicClient.searchArtists(query, limit = 20)
                StreamingServiceId.JELLYFIN -> jellyfinClient.searchArtists(query, limit = 20)
                StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.searchArtists(query, limit = 20)
                else -> Result.success(emptyList())
            }.getOrElse { emptyList() }

            providerArtist = providerArtists.firstOrNull {
                it.name.equals(query, ignoreCase = true) ||
                    chromahub.rhythm.app.util.ArtistCollaborationUtils.isEquivalentArtistName(it.name, query) ||
                    chromahub.rhythm.app.util.ArtistCollaborationUtils.isEquivalentArtistName(it.name, artistName)
            } ?: providerArtists.firstOrNull()
            if (providerArtist != null) break
        }

        val resolvedArtist = if (serviceId == StreamingServiceId.YOUTUBE_MUSIC && providerArtist != null) {
            youtubeMusicClient.getArtist(providerArtist.providerId).getOrNull() ?: providerArtist
        } else {
            providerArtist
        }
        return resolvedArtist?.let { mapProviderArtist(serviceId, it) }
            ?: buildArtistItems(serviceId, downloadedSongsFlow.value).firstOrNull {
                it.id == id || chromahub.rhythm.app.util.ArtistCollaborationUtils.isEquivalentArtistName(it.name, artistName)
            }
    }

    override suspend fun getPlaylistById(id: String): PlaylistItem? {
        loadCustomStreamingPlaylists().firstOrNull { it.id == id }?.let { return it }
        val cached = playlistsFlow.value.firstOrNull { it.id == id } as? StreamingPlaylist
        if (cached != null && cached.getTracks().isNotEmpty()) return cached

        val decoded = decodePlaylistId(id) ?: return null
        if (!isServiceConnected(decoded.first)) return cached

        val provider = when (decoded.first) {
            StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.getPlaylist(decoded.second)
            StreamingServiceId.SUBSONIC -> subsonicClient.getPlaylists().map { playlists ->
                playlists.firstOrNull { it.providerId == decoded.second }
            }
            StreamingServiceId.JELLYFIN -> jellyfinClient.getPlaylists().map { playlists ->
                playlists.firstOrNull { it.providerId == decoded.second }
            }
            else -> Result.success(null)
        }.getOrNull() ?: return cached

        // Home/browse responses intentionally contain lightweight playlist cards. Fetch the
        // provider-owned tracks when a card is opened so community collections never render as
        // an empty playlist merely because the card itself did not embed songs.
        val tracks = fetchPlaylistTracks(decoded.first, decoded.second)
        return mapProviderPlaylist(decoded.first, provider, tracks)
    }

    override suspend fun getSongsForAlbum(albumId: String): List<PlayableItem> {
        return getAlbumSongs(albumId)
    }

    override suspend fun getLyrics(songId: String, artist: String?, title: String?): LyricsData? {
        val lrcFile = listOf(safeDownloadId(songId), legacySafeDownloadId(songId))
            .distinct()
            .asSequence()
            .map { java.io.File(downloadDirectory, "${it}.lrc") }
            .firstOrNull { it.exists() && it.length() > 0 }
        if (lrcFile != null) {
            try {
                val content = lrcFile.readText(Charsets.UTF_8)
                val isSynced = Regex("\\[\\d{1,3}:\\d{2}").containsMatchIn(content)
                Log.d("StreamingMusicRepo", "Loaded offline cached lyrics for $songId (isSynced=$isSynced)")
                return LyricsData(
                    plainLyrics = if (!isSynced) content else null,
                    syncedLyrics = if (isSynced) content else null,
                    source = "Offline .lrc"
                )
            } catch (e: Exception) {
                Log.w("StreamingMusicRepo", "Failed reading offline .lrc for $songId", e)
            }
        }

        if (appSettings.offlineMode.value) return null
        val decoded = decodeSongId(songId)
        val serviceId = decoded?.first ?: activeServiceId()
        val providerSongId = decoded?.second ?: songId

        if (!isServiceConnected(serviceId)) return null

        return when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.getLyrics(providerSongId, artist, title).getOrNull()
            StreamingServiceId.JELLYFIN -> jellyfinClient.getLyrics(providerSongId, artist, title).getOrNull()
            StreamingServiceId.YOUTUBE_MUSIC -> {
                val ytmLyrics = youtubeMusicClient.getLyrics(providerSongId)
                if (!ytmLyrics.isNullOrBlank()) {
                    val isSynced = Regex("\\[\\d{1,3}:\\d{2}").containsMatchIn(ytmLyrics)
                    LyricsData(
                        plainLyrics = if (!isSynced) ytmLyrics else null,
                        syncedLyrics = if (isSynced) ytmLyrics else null,
                        source = "YouTube Music"
                    )
                } else null
            }
            else -> null
        }
    }

    /**
     * @param libraryMarker server library marker [songs] were fetched under, if known to be the
     *        complete, current library (see [SubsonicApiClient.getLibraryMarker]).
     */
    private suspend fun replaceCatalog(songs: List<StreamingSong>, libraryMarker: String? = null) {
        val serviceId = activeServiceId()
        catalogLibraryMarker = libraryMarker
        // Only populate albumsFlow with derived albums if no provider albums are cached
        val deriveAlbums = providerAlbumCache.isEmpty()
        // Grouping thousands of songs into albums/artists is CPU work; keep it off the caller's
        // (main) dispatcher. Shared caches are still mutated on the caller's thread below.
        val (derivedAlbums, rawArtists) = withContext(Dispatchers.Default) {
            (if (deriveAlbums) buildAlbumItems(serviceId, songs) else null) to
                buildArtistItems(serviceId, songs)
        }

        songCache.clear()
        songs.forEach { song ->
            songCache[song.id] = song
        }
        restoreDownloadedSongsIntoSongCache()

        songsFlow.value = songs
        // Re-check after the suspension: provider albums may have been cached meanwhile, and
        // derived albums must not overwrite them.
        if (derivedAlbums != null && providerAlbumCache.isEmpty()) {
            albumsFlow.value = derivedAlbums
        }
        if (artistsFlow.value.isEmpty() || rawArtists.size >= artistsFlow.value.size) {
            artistsFlow.value = rawArtists
        }

        updateLikedSongsFlow()
        updateSavedAlbumsFlow()
        updateFollowedArtistsFlow()

        saveCatalogCache(serviceId)

        // Asynchronously enrich with Deezer images in background to avoid blocking.
        // A newer catalog change supersedes a running pass (finished lookups stay cached).
        artistEnrichmentJob?.cancel()
        artistEnrichmentJob = repositoryScope.launch {
            try {
                val enriched = enrichArtistsWithDeezerImages(rawArtists)
                if (artistsFlow.value != enriched) {
                    artistsFlow.value = enriched
                    updateFollowedArtistsFlow()
                    saveCatalogCache(serviceId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("StreamingMusicRepo", "Background Deezer artist enrichment failed", e)
            }
        }
    }

    private suspend fun mergeCatalog(songs: List<StreamingSong>) {
        if (songs.isEmpty()) {
            return
        }

        val serviceId = activeServiceId()
        songs.forEach { song ->
            songCache[song.id] = song
        }
        trimSongCache()

        val currentSongs = songsFlow.value
        // Merging a search result into a catalog of thousands of songs re-groups every album and
        // artist; do that off the caller's (main) dispatcher, as replaceCatalog() does.
        val deriveAlbums = providerAlbumCache.isEmpty()
        val (mergedSongs, derivedAlbums, rawArtists) = withContext(Dispatchers.Default) {
            val merged = (currentSongs.filterIsInstance<StreamingSong>() + songs).distinctBy { it.id }
            Triple(
                merged,
                if (deriveAlbums) buildAlbumItems(serviceId, merged) else null,
                buildArtistItems(serviceId, merged)
            )
        }

        songsFlow.value = mergedSongs
        // Only populate albumsFlow with derived albums if no provider albums are cached
        if (derivedAlbums != null && providerAlbumCache.isEmpty()) {
            albumsFlow.value = derivedAlbums
        }
        artistsFlow.value = rawArtists
        playlistsFlow.value = emptyList()

        updateLikedSongsFlow()
        updateSavedAlbumsFlow()
        updateFollowedArtistsFlow()

        // Asynchronously enrich with Deezer images in background to avoid blocking.
        // A newer catalog change supersedes a running pass (finished lookups stay cached).
        artistEnrichmentJob?.cancel()
        artistEnrichmentJob = repositoryScope.launch {
            try {
                val enriched = enrichArtistsWithDeezerImages(rawArtists)
                if (artistsFlow.value != enriched) {
                    artistsFlow.value = enriched
                    updateFollowedArtistsFlow()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("StreamingMusicRepo", "Background Deezer artist enrichment failed", e)
            }
        }
    }

    private fun restoreDownloadedSongsIntoSongCache() {
        synchronized(downloadIndexLock) {
            downloadedSongsMap.forEach { (id, downloadedSong) ->
                songCache[id] = downloadedSong
            }
        }
    }

    private fun clearInMemoryCatalog() {
        catalogLibraryMarker = null
        songCache.clear()
        restoreDownloadedSongsIntoSongCache()
        followedPlaylistIds.clear()
        songsFlow.value = emptyList()
        albumsFlow.value = emptyList()
        artistsFlow.value = emptyList()
        playlistsFlow.value = emptyList()
    }

    /**
     * Keeps browse/search results addressable by [getSongById] without replacing the library
     * catalog. YouTube Music has no full catalog to sync, so discovery results are cached here.
     */
    override fun rememberSongs(songs: List<StreamingSong>) {
        if (songs.isEmpty()) return
        songs.forEach { song ->
            songCache[song.id] = song
            StreamingPlaybackMetadata.remember(
                songId = song.id,
                title = song.title,
                artist = song.artist,
                durationMs = song.duration
            )
        }
        trimSongCache()
        updateLikedSongsFlow()
    }

    private fun updateLikedSongsFlow() {
        likedSongsFlow.value = StarredSongs.likedSongs(likedSongIds, songCache, starredSongCache)
    }

    private fun updateSavedAlbumsFlow() {
        savedAlbumsFlow.value = savedAlbumIds.mapNotNull { id ->
            albumsFlow.value.firstOrNull { it.id == id } as? StreamingAlbum
        }
    }

    private fun updateFollowedArtistsFlow() {
        followedArtistsFlow.value = followedArtistIds.mapNotNull { id ->
            val artistName = extractArtistNameFromId(id)
            artistsFlow.value.filterIsInstance<StreamingArtist>().firstOrNull {
                it.id == id || it.name.equals(artistName, ignoreCase = true)
            }
        }
    }

    /**
     * Maps a batch of provider songs on [Dispatchers.Default]. Each song builds a signed stream
     * URL (salt + MD5 + URL parse), so a full catalog sync of thousands of songs must not run on
     * the caller's dispatcher: callers are ViewModel coroutines on the main thread, and doing it
     * there blocked input for 20+ seconds ("Input dispatching timed out" ANR).
     */
    private suspend fun mapProviderSongs(
        serviceId: String,
        providerSongs: List<ProviderSong>
    ): List<StreamingSong> {
        if (providerSongs.isEmpty()) return emptyList()
        return withContext(Dispatchers.Default) {
            providerSongs.map { mapProviderSong(serviceId, it) }
        }
    }

    private fun mapProviderSong(serviceId: String, providerSong: ProviderSong): StreamingSong {
        val encodedId = encodeSongId(serviceId, providerSong.providerId)
        val sourceType = serviceToSourceType(serviceId)
        val encodedAlbumId = providerSong.albumId
            ?.takeIf { it.isNotBlank() }
            ?.let { encodeAlbumId(serviceId, it) }
        val streamingUrl = when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.buildStreamUrl(providerSong.providerId, desiredBitrateKbps())
            StreamingServiceId.JELLYFIN -> jellyfinClient.buildStreamUrl(providerSong.providerId, desiredBitrateKbps())
            else -> null
        }

        StreamingPlaybackMetadata.remember(
            songId = encodedId,
            title = providerSong.title,
            artist = providerSong.artist,
            durationMs = providerSong.durationMs
        )

        return StreamingSong(
            id = encodedId,
            title = providerSong.title,
            artist = providerSong.artist,
            album = providerSong.album,
            duration = providerSong.durationMs,
            artworkUri = providerSong.artworkUrl,
            sourceType = sourceType,
            streamingUrl = streamingUrl,
            previewUrl = null,
            isPlayable = true,
            externalId = providerSong.providerId,
            albumId = encodedAlbumId,
            albumArtist = providerSong.albumArtist,
            isFavorite = providerSong.isFavorite,
            trackNumber = providerSong.trackNumber,
            year = providerSong.year,
            genre = providerSong.genre,
            bitrate = providerSong.bitrate,
            sampleRate = providerSong.sampleRate,
            channels = providerSong.channels,
            codec = providerSong.codec,
            artistNames = providerSong.artistNames
        )
    }

    /**
     * Device-local rails: what this listener actually played, plus the instant-replay cache.
     * These are provider independent so they keep working when the user switches catalogues.
     */
    private fun sanitizeSongMetadata(song: StreamingSong): StreamingSong {
        val cached = streamingCacheIndex.song(song.id)
        val cleanArtist = song.artist.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
            ?: cached?.artist?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
            ?: ""
        val cleanArt = song.artworkUri?.takeIf { it.isNotBlank() }
            ?: cached?.artworkUri?.takeIf { it.isNotBlank() }
            ?: defaultArtworkFallback(song.id)
        return if (cleanArtist == song.artist && cleanArt == song.artworkUri) {
            song
        } else {
            song.copy(
                artist = cleanArtist,
                artworkUri = cleanArt
            )
        }
    }

    private fun repairCachedSongsImmediately() {
        val current = streamingCacheIndex.songs.value
        if (current.isEmpty()) return
        current.forEach { song ->
            val cleanArtist = song.artist.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }.orEmpty()
            val cleanArt = song.artworkUri?.takeIf { it.isNotBlank() } ?: defaultArtworkFallback(song.id)
            if (cleanArtist != song.artist || cleanArt != song.artworkUri) {
                val updated = song.copy(artist = cleanArtist, artworkUri = cleanArt)
                songCache[updated.id] = updated
                streamingCacheIndex.record(updated)
            }
        }
        if (cachedHomeSections.isNotEmpty()) {
            cachedHomeSections = cachedHomeSections.map { section ->
                section.copy(songs = section.songs.map(::sanitizeSongMetadata))
            }
        }
    }

    private fun scheduleMissingCacheHydration() {
        val now = System.currentTimeMillis()
        if (now - lastCacheHydrationAtMs < 60_000L) return
        repositoryScope.launch {
            if (!cacheHydrationMutex.tryLock()) return@launch
            try {
                if (System.currentTimeMillis() - lastCacheHydrationAtMs < 60_000L) return@launch
                lastCacheHydrationAtMs = System.currentTimeMillis()

                val counts = appSettings.songPlayCounts.value
                val candidateMap = LinkedHashMap<String, StreamingSong>()
                (streamingCacheIndex.songs.value + cachedHomeSections.flatMap { it.songs }.map(::sanitizeSongMetadata)).forEach { item ->
                    val existing = candidateMap[item.id]
                    if (existing == null || (!LosslessTrackMatcher.isMeaningfulArtist(existing.artist) && LosslessTrackMatcher.isMeaningfulArtist(item.artist))) {
                        candidateMap[item.id] = item
                    }
                }
                val candidates = candidateMap.values
                    .filter { song ->
                        song.artworkUri.isNullOrBlank() ||
                            song.artworkUri.contains("i.ytimg.com/vi/", ignoreCase = true) ||
                            !LosslessTrackMatcher.isMeaningfulArtist(song.artist) ||
                            song.duration <= 0L
                    }
                    .sortedByDescending { counts[it.id] ?: 0 }
                    .take(48)

                if (candidates.isEmpty()) return@launch

                val semaphore = kotlinx.coroutines.sync.Semaphore(4)
                var updatedAny = false
                coroutineScope {
                    candidates.map { song ->
                        async(Dispatchers.IO) {
                            semaphore.acquire()
                            try {
                                val enriched = hydrateSingleCachedSong(song)
                                if (enriched != null) {
                                    songCache[enriched.id] = enriched
                                    streamingCacheIndex.record(enriched)
                                    StreamingPlaybackMetadata.remember(
                                        songId = enriched.id,
                                        title = enriched.title,
                                        artist = enriched.artist,
                                        durationMs = enriched.duration
                                    )
                                    _songMetadataUpdates.tryEmit(enriched)
                                    updatedAny = true
                                }
                            } finally {
                                semaphore.release()
                            }
                        }
                    }.awaitAll()
                }

                if (updatedAny) {
                    val existingSections = cachedHomeSections
                        .filter { it.id != "top_50" && it.id != "music_flow" }
                        .map { section ->
                            section.copy(
                                songs = section.songs.map { sectionSong ->
                                    sanitizeSongMetadata(
                                        streamingCacheIndex.song(sectionSong.id) ?: songCache[sectionSong.id] ?: sectionSong
                                    )
                                }
                            )
                        }
                    val rebuilt = buildPersonalRails() + existingSections
                    cachedHomeSections = rebuilt
                    saveCatalogCache(activeServiceId())
                    _homeSectionsUpdates.tryEmit(rebuilt)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("StreamingMusicRepo", "Background artwork/metadata hydration skipped", e)
            } finally {
                cacheHydrationMutex.unlock()
            }
        }
    }

    private suspend fun hydrateSingleCachedSong(song: StreamingSong): StreamingSong? {
        val decoded = decodeSongId(song.id)
        var resolvedTitle = song.title
        var resolvedArtist = song.artist.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }.orEmpty()
        var resolvedAlbum = song.album
        var resolvedAlbumId = song.albumId
        var resolvedDuration = song.duration
        var resolvedArtwork = song.artworkUri?.takeIf { it.isNotBlank() }

        if (decoded?.first == StreamingServiceId.YOUTUBE_MUSIC &&
            (resolvedArtwork.isNullOrBlank() ||
                resolvedArtwork.contains("i.ytimg.com/vi/", ignoreCase = true) ||
                resolvedArtist.isBlank() ||
                resolvedDuration <= 0L)
        ) {
            youtubeMusicClient.resolveSongDetails(decoded.second)?.let { yt ->
                resolvedTitle = yt.title.ifBlank { resolvedTitle }
                if (LosslessTrackMatcher.isMeaningfulArtist(yt.artist)) {
                    resolvedArtist = yt.artist
                }
                resolvedAlbum = yt.album.ifBlank { resolvedAlbum }
                resolvedAlbumId = yt.albumId?.let { encodeAlbumId(StreamingServiceId.YOUTUBE_MUSIC, it) } ?: resolvedAlbumId
                resolvedDuration = resolvedDuration.takeIf { it > 0L } ?: yt.durationMs
                if (!yt.artworkUrl.isNullOrBlank() &&
                    (!yt.artworkUrl.contains("i.ytimg.com/vi/", ignoreCase = true) || resolvedArtwork.isNullOrBlank())
                ) {
                    resolvedArtwork = yt.artworkUrl
                }
            }
        }

        if ((resolvedArtwork.isNullOrBlank() || resolvedArtwork.contains("i.ytimg.com/vi/", ignoreCase = true)) &&
            resolvedTitle.isNotBlank() &&
            LosslessTrackMatcher.isMeaningfulArtist(resolvedArtist)
        ) {
            val jioMatch = runCatching {
                jioSaavnClient.findMatchingTrack(
                    title = resolvedTitle,
                    artist = resolvedArtist,
                    durationMs = resolvedDuration
                )
            }.getOrNull()
            if (!jioMatch?.artworkUrl.isNullOrBlank()) {
                resolvedArtwork = jioMatch?.artworkUrl
                if (resolvedAlbum.isBlank() && !jioMatch?.album.isNullOrBlank()) {
                    resolvedAlbum = jioMatch?.album.orEmpty()
                }
            } else {
                val ytSearch = youtubeMusicClient.searchSongs("$resolvedTitle $resolvedArtist", limit = 3)
                    .getOrNull()
                    ?.firstOrNull { cand ->
                        cand.artworkUrl?.isNotBlank() == true &&
                            cand.title.equals(resolvedTitle, ignoreCase = true)
                    }
                if (!ytSearch?.artworkUrl.isNullOrBlank()) {
                    resolvedArtwork = ytSearch?.artworkUrl
                }
            }
        }

        val finalArt = resolvedArtwork ?: defaultArtworkFallback(song.id)
        if (resolvedTitle == song.title &&
            resolvedArtist == song.artist &&
            resolvedAlbum == song.album &&
            resolvedDuration == song.duration &&
            finalArt == song.artworkUri
        ) {
            return null
        }

        return song.copy(
            title = resolvedTitle,
            artist = resolvedArtist,
            album = resolvedAlbum,
            albumId = resolvedAlbumId,
            duration = resolvedDuration,
            artworkUri = finalArt
        )
    }

    private fun buildPersonalRails(): List<StreamingHomeSection> {
        val cached = streamingCacheIndex.songs.value.map(::sanitizeSongMetadata)
        if (cached.isEmpty()) return emptyList()

        val counts = appSettings.songPlayCounts.value
        val played = cached.filter { (counts[it.id] ?: 0) > 0 }
        val top = played
            .sortedByDescending { counts[it.id] ?: 0 }
            .take(50)

        val flow = buildMusicFlow(played.ifEmpty { cached }, counts)

        return buildList {
            if (top.isNotEmpty()) {
                add(
                    StreamingHomeSection(
                        id = "top_50",
                        title = "Your Top 50",
                        subtitle = "Most played on this device",
                        songs = top
                    )
                )
            }
            if (flow.isNotEmpty()) {
                add(
                    StreamingHomeSection(
                        id = "music_flow",
                        title = "Music Flow",
                        subtitle = "Endless mix built from your listening",
                        songs = flow
                    )
                )
            }
        }
    }

    /**
     * Round-robin across the artists the listener plays most, so the mix never stacks one
     * artist back to back. Ordered by play count, then recency.
     */
    private fun buildMusicFlow(
        cached: List<StreamingSong>,
        counts: Map<String, Int>
    ): List<StreamingSong> {
        val byArtist = cached.groupBy { it.artist.lowercase().ifBlank { "unknown" } }
        val orderedArtists = byArtist.keys.sortedByDescending { artist ->
            byArtist[artist].orEmpty().sumOf { counts[it.id] ?: 0 }
        }

        val result = mutableListOf<StreamingSong>()
        var round = 0
        while (result.size < 40) {
            var added = false
            for (artist in orderedArtists) {
                val songs = byArtist[artist].orEmpty()
                if (round < songs.size) {
                    result += songs[round]
                    added = true
                }
                if (result.size >= 40) break
            }
            if (!added) break
            round++
        }
        return result
    }

    /**
     * JioSaavn home feed: one trending rail per language. Requests run concurrently so the
     * home screen is not serialized behind ten HTTP calls.
     */
    private suspend fun buildJioSaavnHomeSections(): List<StreamingHomeSection> {        val languages = listOf(
            "punjabi" to "Punjabi Hits",
            "hindi" to "Bollywood & Hindi",
            "english" to "English & International",
            "tamil" to "Tamil Hits",
            "telugu" to "Telugu Hits",
            "marathi" to "Marathi Hits"
        )

        val rails = coroutineScope {
            languages.map { (language, title) ->
                async(Dispatchers.IO) {
                    val tracks = runCatching {
                        jioSaavnClient.getTrending(language, 20)
                    }.getOrNull().orEmpty()
                    if (tracks.isEmpty()) return@async null
                    val songs = mapProviderSongs(
                        StreamingServiceId.JIOSAAVN,
                        tracks.map { it.toProviderSong() }
                    )
                    rememberSongs(songs)
                    StreamingHomeSection(
                        id = "jiosaavn_$language",
                        title = title,
                        subtitle = "Trending on JioSaavn",
                        songs = songs
                    )
                }
            }.awaitAll()
        }

        return rails.filterNotNull().filter { it.isNotEmpty }
    }

    private suspend fun fetchPlaylistTracks(serviceId: String, providerPlaylistId: String): List<StreamingSong> {        val result = when (serviceId) {
            StreamingServiceId.SUBSONIC -> subsonicClient.getPlaylistSongs(providerPlaylistId)
            StreamingServiceId.JELLYFIN -> jellyfinClient.getPlaylistSongs(providerPlaylistId)
            StreamingServiceId.YOUTUBE_MUSIC -> youtubeMusicClient.getPlaylistSongs(providerPlaylistId)
            StreamingServiceId.JIOSAAVN -> Result.success(
                jioSaavnClient.getPlaylistTracks(providerPlaylistId).map { it.toProviderSong() }
            )
            else -> Result.success(emptyList())
        }

        return mapProviderSongs(serviceId, result.getOrElse { emptyList() })
    }

    private fun mapProviderPlaylist(
        serviceId: String,
        providerPlaylist: ProviderPlaylist,
        tracks: List<StreamingSong> = emptyList()
    ): StreamingPlaylist {
        val encodedId = encodePlaylistId(serviceId, providerPlaylist.providerId)
        val resolvedTracks = if (tracks.isNotEmpty()) tracks else emptyList()
        
        return StreamingPlaylist(
            id = encodedId,
            name = providerPlaylist.name,
            description = providerPlaylist.description,
            artworkUri = providerPlaylist.artworkUrl ?: resolvedTracks.firstOrNull()?.artworkUri,
            songCount = providerPlaylist.songCount.takeIf { it > 0 } ?: resolvedTracks.size,
            isEditable = when (serviceId) {
                StreamingServiceId.SUBSONIC -> providerPlaylist.owner?.equals(subsonicClient.getUsername(), ignoreCase = true) == true
                StreamingServiceId.JELLYFIN -> providerPlaylist.owner?.equals(jellyfinClient.getUsername(), ignoreCase = true) == true
                else -> false
            },
            sourceType = serviceToSourceType(serviceId),
            externalId = providerPlaylist.providerId,
            owner = if (providerPlaylist.owner != null) {
                chromahub.rhythm.app.features.streaming.domain.model.PlaylistOwner(
                    id = normalizeKey(providerPlaylist.owner),
                    displayName = providerPlaylist.owner,
                    imageUrl = null,
                    isCurrentUser = false
                )
            } else null,
            isPublic = providerPlaylist.isPublic,
            isCollaborative = false,
            followers = null,
            snapshotId = null,
            tracks = resolvedTracks
        )
    }

    private fun buildAlbumItems(serviceId: String, songs: List<StreamingSong>): List<StreamingAlbum> {
        return songs
            .filter { it.album.isNotBlank() }
            .groupBy { song -> song.albumId ?: buildLegacyAlbumId(serviceId, song.artist, song.album) }
            .map { (albumKey, tracks) ->
                val firstSong = tracks.first()
                StreamingAlbum(
                    id = albumKey,
                    title = firstSong.album,
                    artist = firstSong.albumArtist?.takeIf { it.isNotBlank() } ?: firstSong.artist,
                    artworkUri = tracks.firstNotNullOfOrNull { it.artworkUri },
                    songCount = tracks.size,
                    year = firstSong.releaseDate?.take(4)?.toIntOrNull(),
                    sourceType = serviceToSourceType(serviceId)
                )
            }
            .sortedWith(compareBy<StreamingAlbum> { it.title.lowercase() }.thenBy { it.artist.lowercase() })
    }

    private fun mapProviderAlbum(serviceId: String, providerAlbum: ProviderAlbum): StreamingAlbum {
        return StreamingAlbum(
            id = encodeAlbumId(serviceId, providerAlbum.providerId),
            title = providerAlbum.title,
            artist = providerAlbum.artist,
            artworkUri = providerAlbum.artworkUrl,
            songCount = providerAlbum.songCount,
            year = providerAlbum.year,
            sourceType = serviceToSourceType(serviceId),
            externalId = providerAlbum.providerId,
            releaseDate = null,
            albumType = chromahub.rhythm.app.features.streaming.domain.model.AlbumType.ALBUM,
            genres = emptyList(),
            label = null,
            copyright = null,
            isExplicit = false
        )
    }

    private fun buildArtistItems(serviceId: String, songs: List<StreamingSong>): List<StreamingArtist> {
        // Apply artist separator settings to split collaborations, matching ViewModel behavior
        val separatorEnabled = appSettings.artistSeparatorEnabled.value
        val separatorDelimiters = if (separatorEnabled) {
            appSettings.artistSeparatorDelimiters.value.ifBlank { AppSettings.DEFAULT_ARTIST_SEPARATOR_DELIMITERS }
        } else {
            ""
        }
        
        return songs
            .filter { it.artist.isNotBlank() }
            .flatMap { song ->
                val artistNames = ArtistSeparator.resolveArtistCredits(
                    displayArtist = song.artist,
                    structuredNames = song.artistNames,
                    delimiters = separatorDelimiters,
                    enabled = separatorEnabled
                )
                
                if (artistNames.isEmpty()) {
                    listOf(song to song.artist.trim())
                } else {
                    artistNames.mapNotNull { artistName ->
                        artistName.trim().takeIf { it.isNotBlank() }?.let { trimmedName ->
                            song to trimmedName
                        }
                    }
                }
            }
            .groupBy { (song, artistName) -> "${song.sourceType.name}:${artistName.lowercase()}" }
            .values
            .sortedByDescending { artistSongs -> artistSongs.size }
            .map { artistSongs ->
                val firstSong = artistSongs.first().first
                val artistName = artistSongs.first().second
                val tracks = artistSongs.map { it.first }
                val albumCount = tracks.map { it.album }.distinct().size
                
                // Look up enriched artwork from cache, with fallback to song artwork
                val artworkUri = artistArtworkCache[normalizeKey(artistName)] 
                    ?: tracks.firstNotNullOfOrNull { it.artworkUri }
                
                StreamingArtist(
                    id = buildArtistId(serviceId, artistName),
                    name = artistName,
                    artworkUri = artworkUri,
                    songCount = tracks.size,
                    albumCount = albumCount,
                    sourceType = serviceToSourceType(serviceId)
                )
            }
            .sortedBy { it.name.lowercase() }
    }

    private suspend fun buildDerivedArtistItems(
        serviceId: String,
        songs: List<StreamingSong>
    ): List<StreamingArtist> {
        return enrichArtistsWithDeezerImages(buildArtistItems(serviceId, songs))
    }

    /**
     * Maps a provider artist list on [Dispatchers.Default], resolving cached songs through an
     * [ArtistSongIndex] built once for the batch. Scanning the song cache per artist on the
     * caller's (main) dispatcher cost ~2 s per sync and caused "Input dispatching timed out" ANRs
     * from syncArtists()/searchArtists() on large libraries.
     */
    private suspend fun mapProviderArtists(
        serviceId: String,
        providerArtists: List<ProviderArtist>
    ): List<StreamingArtist> {
        if (providerArtists.isEmpty()) return emptyList()
        val candidateSongs = songsFlow.value.filterIsInstance<StreamingSong>() +
            songCache.values.toList() + downloadedSongsFlow.value
        val separatorEnabled = appSettings.artistSeparatorEnabled.value
        val separatorDelimiters = appSettings.artistSeparatorDelimiters.value
            .ifBlank { AppSettings.DEFAULT_ARTIST_SEPARATOR_DELIMITERS }
        return withContext(Dispatchers.Default) {
            val index = ArtistSongIndex(candidateSongs) { artist ->
                ArtistSeparator.splitArtistNames(artist, delimiters = separatorDelimiters, enabled = separatorEnabled)
            }
            providerArtists.map { mapProviderArtist(serviceId, it, index) }
        }
    }

    private fun mapProviderArtist(
        serviceId: String,
        providerArtist: ProviderArtist,
        artistSongIndex: ArtistSongIndex? = null
    ): StreamingArtist {
        // Only needed when the provider omitted artwork or counts.
        val cachedArtistSongs by lazy {
            artistSongIndex?.songsFor(providerArtist.name) ?: cachedSongsForArtist(providerArtist.name)
        }
        val cachedArtist by lazy {
            buildArtistItems(serviceId, cachedArtistSongs)
                .firstOrNull { it.name.equals(providerArtist.name, ignoreCase = true) }
        }

        return StreamingArtist(
            id = buildArtistId(serviceId, providerArtist.name),
            name = providerArtist.name,
            artworkUri = providerArtist.artworkUrl
                ?: artistArtworkCache[normalizeKey(providerArtist.name)]
                ?: cachedArtist?.artworkUri,
            songCount = providerArtist.songCount.takeIf { it > 0 }
                ?: cachedArtist?.songCount
                ?: cachedArtistSongs.size,
            albumCount = providerArtist.albumCount.takeIf { it > 0 }
                ?: cachedArtist?.albumCount
                ?: cachedArtistSongs.map { it.album }.distinct().size,
            sourceType = serviceToSourceType(serviceId),
            externalId = providerArtist.providerId,
            genres = emptyList(),
            followers = null,
            popularity = null,
            bio = providerArtist.description
        )
    }

    private fun artistIdForSong(song: StreamingSong): String {
        val serviceId = decodeSongId(song.id)?.first ?: activeServiceId()
        return buildArtistId(serviceId, song.artist)
    }

    private fun cachedSongsForArtist(artistName: String): List<StreamingSong> {
        if (artistName.isBlank()) {
            return emptyList()
        }

        return (songsFlow.value.filterIsInstance<StreamingSong>() + songCache.values + downloadedSongsFlow.value)
            .asSequence()
            .filter { song -> artistCreditMatches(song.artist, song.artistNames, artistName) }
            .distinctBy { it.id }
            .toList()
    }

    private fun artistCreditMatches(
        displayArtist: String,
        structuredNames: List<String>,
        expectedArtist: String
    ): Boolean {
        if (expectedArtist.isBlank()) return false
        val candidates = (structuredNames + ArtistSeparator.resolveArtistCredits(
            displayArtist = displayArtist,
            structuredNames = structuredNames,
            delimiters = appSettings.artistSeparatorDelimiters.value.ifBlank {
                AppSettings.DEFAULT_ARTIST_SEPARATOR_DELIMITERS
            },
            enabled = true
        ) + listOf(displayArtist)).filter { it.isNotBlank() }.distinct()
        return candidates.any { credit ->
            credit.equals(expectedArtist, ignoreCase = true) ||
                chromahub.rhythm.app.util.ArtistCollaborationUtils.isEquivalentArtistName(credit, expectedArtist)
        }
    }

    private fun artistIdForAlbum(album: StreamingAlbum): String {
        val serviceId = album.id.substringBefore("::", activeServiceId())
        return buildArtistId(serviceId, album.artist)
    }

    private fun deriveAlbumsFromSongs(
        songs: List<StreamingSong>,
        limit: Int
    ): List<StreamingAlbum> {
        if (songs.isEmpty()) {
            return emptyList()
        }

        return songs
            .filter { it.album.isNotBlank() }
            .groupBy { song -> song.albumId ?: "${song.sourceType.name}:${song.artist.lowercase()}:${song.album.lowercase()}" }
            .values
            .sortedByDescending { albumSongs -> albumSongs.size }
            .take(limit.coerceAtLeast(1))
            .map { albumSongs ->
                val firstSong = albumSongs.first()
                StreamingAlbum(
                    id = firstSong.albumId ?: buildLegacyAlbumId(
                        serviceId = firstSong.sourceType.name,
                        artist = firstSong.artist,
                        album = firstSong.album
                    ),
                    title = firstSong.album,
                    artist = firstSong.albumArtist?.takeIf { it.isNotBlank() } ?: firstSong.artist,
                    artworkUri = albumSongs.firstNotNullOfOrNull { it.artworkUri },
                    songCount = albumSongs.size,
                    year = firstSong.releaseDate?.take(4)?.toIntOrNull(),
                    sourceType = firstSong.sourceType,
                    tracks = albumSongs
                )
            }
    }
    
    /**
     * Legacy matching - kept for backward compatibility with exact ID matching.
     * Use extractArtistNameFromId and match by artist name instead.
     */
    @Deprecated("Use extractArtistNameFromId and match by artist name")
    private fun matchArtistIdByFormat(artistId: String, generatedId: String): Boolean {
        return artistId == generatedId || extractArtistNameFromId(artistId) == extractArtistNameFromId(generatedId)
    }

    override fun buildArtistId(serviceId: String, artist: String): String {
        return "$serviceId::artist::${normalizeKey(artist)}"
    }

    private fun buildLegacyAlbumId(serviceId: String, artist: String, album: String): String {
        return "$serviceId::album::${normalizeKey(artist)}::${normalizeKey(album)}"
    }

    private fun decodeAlbumId(albumId: String): DecodedAlbumId? {
        val marker = "::album::"
        val separatorIndex = albumId.indexOf(marker)
        if (separatorIndex <= 0 || separatorIndex >= albumId.length - marker.length) {
            return null
        }

        val serviceId = albumId.substring(0, separatorIndex)
        val payload = albumId.substring(separatorIndex + marker.length)
        if (payload.isBlank()) {
            return null
        }

        val payloadParts = payload.split("::")
        return if (payloadParts.size >= 2) {
            val artist = payloadParts.first().replace("_", " ").trim()
            val album = payloadParts.drop(1).joinToString("::").replace("_", " ").trim()

            if (artist.isBlank() || album.isBlank()) {
                null
            } else {
                DecodedAlbumId(
                    serviceId = serviceId,
                    providerAlbumId = null,
                    title = album,
                    artist = artist,
                    isLegacy = true
                )
            }
        } else {
            val restoredPayload = payload.replace("_slash_", "/")
            DecodedAlbumId(
                serviceId = serviceId,
                providerAlbumId = restoredPayload,
                title = "",
                artist = "",
                isLegacy = false
            )
        }
    }

    private fun encodeAlbumId(serviceId: String, providerAlbumId: String): String {
        val safeProviderId = providerAlbumId.replace("/", "_slash_")
        return "$serviceId::album::$safeProviderId"
    }

    private fun legacyAlbumIdForSong(song: StreamingSong, fallbackServiceId: String?): String {
        val songServiceId = decodeSongId(song.id)?.first ?: fallbackServiceId ?: activeServiceId()
        return buildLegacyAlbumId(songServiceId, song.artist, song.album)
    }

    private data class DecodedAlbumId(
        val serviceId: String,
        val providerAlbumId: String?,
        val title: String,
        val artist: String,
        val isLegacy: Boolean
    )

    @Deprecated("Use encodeAlbumId(serviceId, providerAlbumId) for streaming album IDs")
    private fun buildAlbumId(serviceId: String, artist: String, album: String): String {
        return buildLegacyAlbumId(serviceId, artist, album)
    }

    @Deprecated("Use decodeAlbumId(albumId) and provider album IDs")
    private fun decodeLegacyAlbumId(albumId: String): Triple<String, String, String>? {
        val decoded = decodeAlbumId(albumId)
        if (decoded == null || !decoded.isLegacy) {
            return null
        }

        return Triple(decoded.serviceId, decoded.title, decoded.artist)
    }

    private fun normalizeKey(value: String): String {
        return value.trim().lowercase().replace(WHITESPACE_REGEX, "_")
    }

    private fun trimSongCache() {
        if (songCache.size <= MAX_CACHE_SIZE) return

        val toRemove = songCache.size - MAX_CACHE_SIZE
        repeat(toRemove) {
            val firstKey = songCache.entries.firstOrNull()?.key ?: return
            songCache.remove(firstKey)
        }
    }

    private fun activeServiceId(): String {
        return normalizeServiceId(appSettings.streamingService.value)
    }

    private fun encodeSongId(serviceId: String, providerId: String): String {
        return "$serviceId::$providerId"
    }

    private fun decodeSongId(songId: String): Pair<String, String>? {
        val separatorIndex = songId.indexOf("::")
        if (separatorIndex <= 0 || separatorIndex >= songId.length - 2) {
            return null
        }

        val serviceId = songId.substring(0, separatorIndex)
        val providerId = songId.substring(separatorIndex + 2)
        return serviceId to providerId
    }

    private fun decodePlaylistId(playlistId: String): Pair<String, String>? {
        val marker = "::playlist::"
        val separatorIndex = playlistId.indexOf(marker)
        if (separatorIndex <= 0 || separatorIndex >= playlistId.length - marker.length) {
            return null
        }

        val serviceId = playlistId.substring(0, separatorIndex)
        val providerId = playlistId.substring(separatorIndex + marker.length)
        if (providerId.isBlank()) {
            return null
        }

        return serviceId to providerId
    }

    private fun encodePlaylistId(serviceId: String, providerId: String): String {
        return "$serviceId::playlist::$providerId"
    }

    /**
     * Attempts to find and resolve genuine lossless FLAC audio via Qobuz using YumaPlayer's
     * authenticated API architecture.
     *
     * Format ID ladder:
     * - 27: 24-bit / up to 192 kHz FLAC (Hi-Res)
     * - 7:  24-bit / up to 96 kHz FLAC (Hi-Res)
     * - 6:  16-bit / 44.1 kHz FLAC (CD Quality)
     *
     * Returns null on any miss or timeout so caller can seamlessly fall back to JioSaavn.
     */
    private suspend fun tryPreferredHiFiSources(
        songId: String,
        requestedQuality: String,
        attempts: MutableList<PlaybackResolutionTrace.Attempt>,
        formatOutcomeSummary: (String) -> String
    ): String? {
        if (requestedQuality != "LOSSLESS" && requestedQuality != "HIGH") return null

        val echoServerUrl = when (requestedQuality) {
            "LOSSLESS" -> appSettings.customEchoLosslessUrl.value.ifBlank { BuildConfig.VYBE_LOSSLESS_AUDIO_SERVICE_URL }
            "HIGH" -> appSettings.customEchoHighUrl.value.ifBlank { BuildConfig.VYBE_HIGH_QUALITY_AUDIO_SERVICE_URL }
            else -> ""
        }.trim()
        if (appSettings.preferAudioExtensions.value && echoServerUrl.isNotBlank()) {
            val echoUrl = resolveUnlessFailed(songId, "Echo Hi-Fi") {
                resolveViaEchoExtension(songId, requestedQuality, echoServerUrl)
            }
            if (!echoUrl.isNullOrBlank()) {
                attempts += PlaybackResolutionTrace.Attempt("Echo Hi-Fi", formatOutcomeSummary("Echo Hi-Fi"), true)
                PlaybackResolutionTrace.record(songId, requestedQuality, "Echo Hi-Fi", attempts)
                return echoUrl
            }
            attempts += PlaybackResolutionTrace.Attempt("Echo Hi-Fi", "Unavailable or no match", false)
        }

        val allowLosslessUpgrade = requestedQuality == "LOSSLESS" ||
            (requestedQuality == "HIGH" && appSettings.autoHiFiLossless.value)

        if (allowLosslessUpgrade) {
            val configuredHiFiPools = HiFiApiClient.parseConfiguredUrls(appSettings.customHiFiApiUrls.value)
            if (configuredHiFiPools.isNotEmpty()) {
                val poolUrl = resolveUnlessFailed(songId, "Hi-Fi Pool") {
                    resolveViaHiFiApi(songId, configuredHiFiPools, preferHiRes = true)
                }
                if (!poolUrl.isNullOrBlank()) {
                    attempts += PlaybackResolutionTrace.Attempt("Hi-Fi Pool", formatOutcomeSummary("Hi-Fi Pool"), true)
                    PlaybackResolutionTrace.record(songId, requestedQuality, "Hi-Fi Pool", attempts)
                    return poolUrl
                }
                attempts += PlaybackResolutionTrace.Attempt("Hi-Fi Pool", "Unavailable or no match", false)
            }
        }

        val preferredQobuzFormat = when (requestedQuality) {
            "LOSSLESS" -> QobuzClient.FORMAT_FLAC_HI_RES_192
            "HIGH" -> QobuzClient.FORMAT_FLAC_CD
            else -> null
        }
        if (preferredQobuzFormat != null && qobuzClient.isConfigured()) {
            val qobuzUrl = resolveUnlessFailed(songId, "Qobuz") {
                resolveViaQobuz(songId, preferredFormatId = preferredQobuzFormat)
            }
            if (!qobuzUrl.isNullOrBlank()) {
                attempts += PlaybackResolutionTrace.Attempt("Qobuz", formatOutcomeSummary("Qobuz"), true)
                PlaybackResolutionTrace.record(songId, requestedQuality, "Qobuz", attempts)
                return qobuzUrl
            }
            attempts += PlaybackResolutionTrace.Attempt("Qobuz", "Unavailable or no match", false)
        }

        if (allowLosslessUpgrade && appSettings.autoHiFiLossless.value) {
            if (arcodHiFiClient.isCoolingDown()) {
                attempts += PlaybackResolutionTrace.Attempt("Hi-Fi FLAC", "Cooldown", false)
            } else {
                val arcodUrl = resolveUnlessFailed(songId, "Hi-Fi FLAC") {
                    resolveViaArcod(songId, preferHiRes = true)
                }
                if (!arcodUrl.isNullOrBlank()) {
                    attempts += PlaybackResolutionTrace.Attempt("Hi-Fi FLAC", formatOutcomeSummary("Hi-Fi FLAC"), true)
                    PlaybackResolutionTrace.record(songId, requestedQuality, "Hi-Fi FLAC", attempts)
                    return arcodUrl
                }
                attempts += PlaybackResolutionTrace.Attempt("Hi-Fi FLAC", "Unavailable or no match", false)
            }
        }

        return null
    }

    private suspend fun resolveTrackMetadataEntry(songId: String): StreamingPlaybackMetadata.Entry? {
        val cachedSong = songCache[songId] ?: streamingCacheIndex.song(songId)
        val remembered = StreamingPlaybackMetadata.get(songId)
        val currentTitle = cachedSong?.title?.takeIf { it.isNotBlank() } ?: remembered?.title.orEmpty()
        val currentArtist = cachedSong?.artist?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
            ?: remembered?.artist?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
            ?: ""
        val currentDuration = cachedSong?.duration?.takeIf { it > 0L } ?: remembered?.durationMs ?: 0L

        if (currentTitle.isNotBlank() && LosslessTrackMatcher.isMeaningfulArtist(currentArtist) && currentDuration > 0L) {
            return StreamingPlaybackMetadata.Entry(
                title = currentTitle,
                artist = currentArtist,
                durationMs = currentDuration
            )
        }

        if (songId.startsWith("${StreamingServiceId.YOUTUBE_MUSIC}::", ignoreCase = true)) {
            val videoId = songId.substringAfter("::")
            val hydrated = withTimeoutOrNull(4_000L) {
                youtubeMusicClient.resolveSongDetails(videoId)
            }
            if (hydrated != null) {
                val baseMapped = mapProviderSong(StreamingServiceId.YOUTUBE_MUSIC, hydrated)
                val mergedArtist = baseMapped.artist.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                    ?: currentArtist
                val enriched = (cachedSong ?: baseMapped).copy(
                    title = baseMapped.title.ifBlank { currentTitle },
                    artist = mergedArtist,
                    artistNames = baseMapped.artistNames.ifEmpty { cachedSong?.artistNames.orEmpty() },
                    album = cachedSong?.album?.takeIf { it.isNotBlank() } ?: baseMapped.album,
                    albumId = cachedSong?.albumId?.takeIf { it.isNotBlank() } ?: baseMapped.albumId,
                    duration = baseMapped.duration.takeIf { it > 0L } ?: currentDuration,
                    artworkUri = cachedSong?.artworkUri?.takeIf { it.isNotBlank() }
                        ?: baseMapped.artworkUri
                        ?: defaultArtworkFallback(songId)
                )
                songCache[songId] = enriched
                streamingCacheIndex.record(enriched)
                StreamingPlaybackMetadata.remember(songId, enriched.title, enriched.artist, enriched.duration)
                _songMetadataUpdates.tryEmit(enriched)
                return StreamingPlaybackMetadata.Entry(enriched.title, enriched.artist, enriched.duration)
            }
        }

        return currentTitle.takeIf { it.isNotBlank() }?.let { title ->
            StreamingPlaybackMetadata.Entry(
                title = title,
                artist = currentArtist,
                durationMs = currentDuration
            )
        }
    }

    private suspend fun resolveExternalTrackMetadataEntry(songId: String): StreamingPlaybackMetadata.Entry? {
        val metadata = resolveTrackMetadataEntry(songId)?.takeIf { it.title.isNotBlank() } ?: return null
        // Never search Qobuz, Hi-Fi Pool, Hi-Fi FLAC, Echo, or JioSaavn without a verified artist
        // name, otherwise generic tracks or placeholder subtitles like "Song" play the wrong track.
        if (!LosslessTrackMatcher.isMeaningfulArtist(metadata.artist)) {
            return null
        }
        return metadata
    }

    private fun buildLookupSong(songId: String, metadata: StreamingPlaybackMetadata.Entry): StreamingSong {
        val cached = songCache[songId] ?: streamingCacheIndex.song(songId)
        val cleanArtist = metadata.artist.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
            ?: cached?.artist?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
            ?: ""
        if (cached != null) {
            return cached.copy(
                title = cached.title.ifBlank { metadata.title },
                artist = cleanArtist,
                duration = cached.duration.takeIf { it > 0L } ?: metadata.durationMs,
                artworkUri = cached.artworkUri?.takeIf { it.isNotBlank() } ?: defaultArtworkFallback(songId)
            )
        }
        return StreamingSong(
            id = songId,
            title = metadata.title,
            artist = cleanArtist,
            album = "",
            duration = metadata.durationMs,
            artworkUri = defaultArtworkFallback(songId),
            sourceType = serviceToSourceType(
                decodeSongId(songId)?.first ?: StreamingServiceId.YOUTUBE_MUSIC
            ),
            streamingUrl = null,
            previewUrl = null
        )
    }

    private fun cacheAndRecordExternalStream(
        songId: String,
        cacheKey: String,
        metadata: StreamingPlaybackMetadata.Entry,
        url: String,
        expiresAtMs: Long,
        bitrate: Int,
        sampleRate: Int,
        bitDepth: Int,
        codec: String,
        provider: String,
        isLossless: Boolean,
        requestUserAgent: String
    ): String {
        externalLosslessUrlCache[cacheKey] = CachedExternalStream(
            url = url,
            expiresAtMs = expiresAtMs,
            bitrate = bitrate,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            codec = codec,
            provider = provider,
            isLossless = isLossless,
            requestUserAgent = requestUserAgent
        )
        ResolvedPlaybackFormat.record(
            songId = songId,
            bitrate = bitrate,
            sampleRate = sampleRate,
            codec = codec,
            bitDepth = bitDepth,
            provider = provider,
            isLossless = isLossless,
            requestUserAgent = requestUserAgent
        )
        val updated = buildLookupSong(songId, metadata).copy(
            streamingUrl = url,
            bitrate = bitrate,
            sampleRate = sampleRate,
            codec = codec
        )
        songCache[songId] = updated
        streamingCacheIndex.record(updated)
        return url
    }

    private fun getCachedExternalStream(
        songId: String,
        cacheKey: String,
        safetyMarginMs: Long
    ): String? {
        val cached = externalLosslessUrlCache[cacheKey] ?: return null
        if (System.currentTimeMillis() + safetyMarginMs < cached.expiresAtMs) {
            ResolvedPlaybackFormat.record(
                songId = songId,
                bitrate = cached.bitrate,
                sampleRate = cached.sampleRate,
                codec = cached.codec,
                bitDepth = cached.bitDepth,
                provider = cached.provider,
                isLossless = cached.isLossless,
                requestUserAgent = cached.requestUserAgent
            )
            return cached.url
        }
        externalLosslessUrlCache.remove(cacheKey)
        return null
    }

    private fun noteMiss(misses: ConcurrentHashMap<String, Long>, songId: String) {
        if (misses.size > 500) misses.clear()
        misses[songId] = System.currentTimeMillis()
    }

    private suspend fun resolveViaEchoExtension(
        songId: String,
        quality: String,
        serverUrl: String
    ): String? {
        val cacheKey = providerUrlKey(songId, "ECHO|$quality|${serverUrl.hashCode()}")
        getCachedExternalStream(songId, cacheKey, safetyMarginMs = 30_000L)?.let { return it }

        val missAt = echoMisses[songId]
        if (missAt != null && System.currentTimeMillis() - missAt < QOBUZ_MISS_TTL_MS) return null

        val metadata = resolveExternalTrackMetadataEntry(songId) ?: return null
        val lookupSong = buildLookupSong(songId, metadata)
        val verified = withTimeoutOrNull(8_000L) {
            runCatching {
                echoAudioExtensionClient.resolve(
                    serverUrl = serverUrl,
                    song = lookupSong,
                    requestedQuality = quality
                )
            }.getOrNull()
        } ?: run {
            noteMiss(echoMisses, songId)
            return null
        }

        echoMisses.remove(songId)
        val isLossless = quality == "LOSSLESS" || verified.codec.uppercase(Locale.ROOT) in setOf("FLAC", "WAV", "ALAC")
        val sampleRate = verified.sampleRate ?: 44_100
        val bitDepth = verified.bitDepth ?: if (isLossless) 16 else 16
        val bitrate = verified.bitrate ?: if (isLossless) {
            (sampleRate.toLong() * bitDepth * 2L * 65L / 100L).toInt().coerceAtLeast(700_000)
        } else {
            320_000
        }
        return cacheAndRecordExternalStream(
            songId = songId,
            cacheKey = cacheKey,
            metadata = metadata,
            url = verified.url,
            expiresAtMs = System.currentTimeMillis() + 5 * 60_000L,
            bitrate = bitrate,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            codec = verified.codec,
            provider = "Echo Hi-Fi",
            isLossless = isLossless,
            requestUserAgent = EchoAudioExtensionClient.ECHO_USER_AGENT
        )
    }

    private suspend fun resolveViaHiFiApi(
        songId: String,
        instanceUrls: List<String>,
        preferHiRes: Boolean
    ): String? {
        val cacheKey = providerUrlKey(songId, "HIFIPOOL|$preferHiRes|${instanceUrls.hashCode()}")
        getCachedExternalStream(songId, cacheKey, safetyMarginMs = 60_000L)?.let { return it }

        val missAt = hifiApiMisses[songId]
        if (missAt != null && System.currentTimeMillis() - missAt < QOBUZ_MISS_TTL_MS) return null

        val metadata = resolveExternalTrackMetadataEntry(songId) ?: return null
        val lookupSong = buildLookupSong(songId, metadata)
        val verified = withTimeoutOrNull(8_000L) {
            runCatching {
                hiFiApiClient.resolveAcrossInstances(
                    instanceUrls = instanceUrls,
                    song = lookupSong,
                    preferHiRes = preferHiRes
                )
            }.getOrNull()
        } ?: run {
            noteMiss(hifiApiMisses, songId)
            return null
        }

        hifiApiMisses.remove(songId)
        return cacheAndRecordExternalStream(
            songId = songId,
            cacheKey = cacheKey,
            metadata = metadata,
            url = verified.url,
            expiresAtMs = verified.expiresAtMs,
            bitrate = verified.bitrate,
            sampleRate = verified.sampleRate,
            bitDepth = verified.bitDepth,
            codec = verified.codec,
            provider = "Hi-Fi Pool",
            isLossless = true,
            requestUserAgent = LosslessMediaProbe.DEFAULT_USER_AGENT
        )
    }

    private suspend fun resolveViaArcod(
        songId: String,
        preferHiRes: Boolean
    ): String? {
        val cacheKey = providerUrlKey(songId, "ARCOD|$preferHiRes")
        getCachedExternalStream(songId, cacheKey, safetyMarginMs = 30_000L)?.let { return it }

        val missAt = arcodMisses[songId]
        if (missAt != null && System.currentTimeMillis() - missAt < QOBUZ_MISS_TTL_MS) return null

        val metadata = resolveExternalTrackMetadataEntry(songId) ?: return null
        val lookupSong = buildLookupSong(songId, metadata)
        val verified = withTimeoutOrNull(14_000L) {
            runCatching {
                arcodHiFiClient.resolve(
                    song = lookupSong,
                    preferHiRes = preferHiRes
                )
            }.getOrNull()
        } ?: run {
            noteMiss(arcodMisses, songId)
            return null
        }

        arcodMisses.remove(songId)
        return cacheAndRecordExternalStream(
            songId = songId,
            cacheKey = cacheKey,
            metadata = metadata,
            url = verified.url,
            expiresAtMs = verified.expiresAtMs,
            bitrate = verified.bitrate,
            sampleRate = verified.sampleRate,
            bitDepth = verified.bitDepth,
            codec = verified.codec,
            provider = "Hi-Fi FLAC",
            isLossless = verified.isLossless,
            requestUserAgent = LosslessMediaProbe.DEFAULT_USER_AGENT
        )
    }

    private suspend fun resolveViaQobuz(songId: String, preferredFormatId: Int = 27): String? {
        if (!qobuzClient.isConfigured()) return null
        val currentFingerprint = qobuzClient.configurationFingerprint()
        if (currentFingerprint != qobuzCredentialFingerprint) {
            synchronized(qobuzMisses) {
                if (currentFingerprint != qobuzCredentialFingerprint) {
                    qobuzMisses.clear()
                    qobuzUrlCache.clear()
                    qobuzCredentialFingerprint = currentFingerprint
                }
            }
        }
        val cacheKey = providerUrlKey(songId, preferredFormatId.toString())
        // 1. Check in-memory URL cache with expiry TTL
        val cached = qobuzUrlCache[cacheKey]
        if (cached != null) {
            if (System.currentTimeMillis() + 60_000L < cached.expiresAtMs) {
                ResolvedPlaybackFormat.record(
                    songId = songId,
                    bitrate = cached.bitrate,
                    sampleRate = cached.sampleRate,
                    codec = cached.codec,
                    bitDepth = cached.bitDepth,
                    provider = "Qobuz",
                    isLossless = cached.isLossless,
                    requestUserAgent = cached.requestUserAgent
                )
                return cached.url
            } else {
                qobuzUrlCache.remove(cacheKey)
            }
        }

        // 2. Check negative cache
        val missAt = qobuzMisses[songId]
        if (missAt != null && System.currentTimeMillis() - missAt < QOBUZ_MISS_TTL_MS) {
            return null
        }

        // 3. Extract metadata
        val metadata = resolveExternalTrackMetadataEntry(songId) ?: return null

        // 4. Find the exact Qobuz candidate. A healthy call normally completes well below this;
        // the wider ceiling prevents a slow network from silently forcing lossy playback.
        val searchResult = try {
            withTimeoutOrNull(6500L) {
                Result.success(
                    qobuzClient.findMatchingTrack(
                        title = metadata.title,
                        artist = metadata.artist,
                        durationMs = metadata.durationMs,
                        isrc = null
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
        if (searchResult == null || searchResult.isFailure) {
            return null
        }
        val match = searchResult.getOrNull() ?: run {
            noteQobuzMiss(songId)
            return null
        }

        // 5. Resolve the signed FLAC URL using the same credential that found the track.
        val streamResult = withTimeoutOrNull(6500L) {
            runCatching {
                qobuzClient.resolveStreamUrl(
                    trackId = match.id,
                    preferredFormatId = preferredFormatId
                )
            }.getOrNull()
        } ?: run {
            noteQobuzMiss(songId)
            return null
        }

        val url = streamResult.url
        if (url.isBlank()) {
            noteQobuzMiss(songId)
            return null
        }

        // 6. Record cache and format
        qobuzMisses.remove(songId)
        val bitDepth = streamResult.bitDepth
        val sampleRate = streamResult.sampleRateHz
        val estimatedBitrate = (sampleRate * bitDepth * 2 * 0.65).toInt().coerceAtLeast(700_000)

        qobuzUrlCache[cacheKey] = CachedQobuzStream(
            url = url,
            expiresAtMs = streamResult.expiresAtMs,
            bitrate = estimatedBitrate,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            codec = streamResult.codec,
            isLossless = streamResult.isLossless
        )

        ResolvedPlaybackFormat.record(
            songId = songId,
            bitrate = estimatedBitrate,
            sampleRate = sampleRate,
            codec = "FLAC",
            bitDepth = bitDepth,
            provider = "Qobuz",
            isLossless = streamResult.isLossless,
            requestUserAgent = QobuzClient.USER_AGENT
        )

        val existing = songCache[songId] ?: streamingCacheIndex.song(songId)
        val updated = buildLookupSong(songId, metadata).copy(
            album = existing?.album?.takeIf { it.isNotBlank() } ?: match.album ?: "",
            streamingUrl = url,
            bitrate = estimatedBitrate,
            sampleRate = sampleRate,
            codec = "FLAC"
        )
        songCache[songId] = updated
        streamingCacheIndex.record(updated)

        Log.i("StreamingMusicRepo", "Resolved ${metadata.title} via Qobuz: FLAC ${bitDepth}-bit/${sampleRate}Hz (Lossless: ${streamResult.isLossless})")
        return url
    }

    private fun noteQobuzMiss(songId: String) {
        if (qobuzMisses.size > 500) qobuzMisses.clear()
        qobuzMisses[songId] = System.currentTimeMillis()
    }

    /**
     * Resolves fallback lossy stream from YouTube Music and records accurate telemetry.
     */
    private suspend fun resolveViaYouTubeMusic(
        songId: String,
        videoId: String,
        quality: String,
        excludeClientKeys: Set<String> = emptySet()
    ): String? {
        val resolvedUrl = youtubeMusicClient.resolveStreamUrl(
            videoId = videoId,
            quality = quality,
            excludeClientKeys = excludeClientKeys
        )
        if (!resolvedUrl.isNullOrBlank()) {
            val format = YouTubeMusicClient.getCachedFormat(videoId)
            val bitrate = format?.bitrate ?: if (quality == "LOW") 64_000 else 160_000
            val sampleRate = format?.sampleRate ?: 44_100
            val codec = format?.codec ?: "Opus"

            ResolvedPlaybackFormat.record(
                songId = songId,
                bitrate = bitrate,
                sampleRate = sampleRate,
                codec = codec,
                bitDepth = 16,
                provider = "YouTube Music",
                isLossless = false,
                requestUserAgent = format?.userAgent ?: YouTubeClient.USER_AGENT_VISIONOS,
                clientName = format?.clientName
            )

            val existing = songCache[songId] ?: streamingCacheIndex.song(songId)
            val updated = (existing ?: buildLookupSong(
                songId,
                StreamingPlaybackMetadata.get(songId) ?: StreamingPlaybackMetadata.Entry("", "", 0L)
            )).copy(
                streamingUrl = resolvedUrl,
                bitrate = bitrate,
                sampleRate = sampleRate,
                codec = codec
            )
            songCache[songId] = updated
            streamingCacheIndex.record(updated)
        }
        return resolvedUrl
    }

    /**
     * Finds the same song in JioSaavn and returns a verified 320 kbps stream when the match is
     * confident. Returns null on any doubt so the caller can fall back to YouTube Music.
     */
    private suspend fun resolveViaJioSaavn(songId: String, targetQuality: String = "HIGH"): String? {
        val quality = targetQuality.uppercase(Locale.ROOT)
        val qualityKey = providerUrlKey(songId, quality)
        jioSaavnUrlCache[qualityKey]?.let { cached ->
            recordJioSaavnFormat(songId, cached)
            songCache[songId]?.let { existing ->
                val refreshed = existing.copy(
                    streamingUrl = cached.url,
                    bitrate = cached.bitrate,
                    sampleRate = cached.sampleRate,
                    codec = cached.codec
                )
                songCache[songId] = refreshed
                streamingCacheIndex.record(refreshed)
            }
            return cached.url
        }

        val missAt = jioSaavnMisses[songId]
        if (missAt != null && System.currentTimeMillis() - missAt < JIO_SAAVN_MISS_TTL_MS) {
            return null
        }

        val metadata = resolveExternalTrackMetadataEntry(songId) ?: return null

        val searchResult = try {
            withTimeoutOrNull(5500L) {
                Result.success(
                    jioSaavnClient.findMatchingTrack(
                        title = metadata.title,
                        artist = metadata.artist,
                        durationMs = metadata.durationMs
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
        if (searchResult == null || searchResult.isFailure) {
            return null
        }
        val match = searchResult.getOrNull() ?: run {
            noteJioSaavnMiss(songId)
            return null
        }

        val url = withTimeoutOrNull(5000L) {
            runCatching {
                jioSaavnClient.resolveStreamUrl(match.id, targetQuality)
            }.getOrNull()
        } ?: return null

        jioSaavnMisses.remove(songId)

        val format = JioSaavnClient.getCachedFormat(match.id)
        val bitrate = format?.bitrate ?: if (targetQuality == "LOW") 96_000 else if (targetQuality == "NORMAL") 160_000 else 320_000
        val sampleRate = format?.sampleRate ?: 44_100
        val codec = format?.codec ?: "AAC"

        jioSaavnUrlCache[qualityKey] = ResolvedProviderAudio(
            url = url,
            bitrate = bitrate,
            sampleRate = sampleRate,
            codec = codec,
            requestUserAgent = JioSaavnClient.USER_AGENT
        )

        ResolvedPlaybackFormat.record(
            songId = songId,
            bitrate = bitrate,
            sampleRate = sampleRate,
            codec = codec,
            bitDepth = 16,
            provider = "JioSaavn",
            isLossless = false,
            requestUserAgent = JioSaavnClient.USER_AGENT
        )

        val existing = songCache[songId] ?: streamingCacheIndex.song(songId)
        val resolvedArt = existing?.artworkUri?.takeIf { it.isNotBlank() }
            ?: match.artworkUrl?.takeIf { it.isNotBlank() }
            ?: defaultArtworkFallback(songId)
        val updated = buildLookupSong(songId, metadata).copy(
            album = existing?.album?.takeIf { it.isNotBlank() } ?: match.album ?: "",
            artworkUri = resolvedArt,
            streamingUrl = url,
            bitrate = bitrate,
            sampleRate = sampleRate,
            codec = codec
        )
        songCache[songId] = updated
        streamingCacheIndex.record(updated)
        return url
    }

    private fun providerUrlKey(songId: String, quality: String): String =
        "$songId|${quality.uppercase(Locale.ROOT)}"

    private fun recordJioSaavnFormat(songId: String, cached: ResolvedProviderAudio) {
        ResolvedPlaybackFormat.record(
            songId = songId,
            bitrate = cached.bitrate,
            sampleRate = cached.sampleRate,
            codec = cached.codec,
            bitDepth = 16,
            provider = "JioSaavn",
            isLossless = false,
            requestUserAgent = cached.requestUserAgent
        )
    }

    private suspend fun resolveUnlessFailed(
        songId: String,
        provider: String,
        resolver: suspend () -> String?
    ): String? {
        val songFailures = providerFailures[songId]
        val key = provider.lowercase(Locale.ROOT)
        val expiresAt = songFailures?.get(key)
        if (expiresAt != null) {
            if (System.currentTimeMillis() >= expiresAt) {
                songFailures.remove(key)
            } else {
                return null
            }
        }
        return resolver()
    }

    /**
     * Remembers a failed JioSaavn lookup for half an hour. The fallback to YouTube Music stays
     * instantaneous for the rest of the session instead of repeating the search on every play.
     */
    private fun noteJioSaavnMiss(songId: String) {
        if (jioSaavnMisses.size > 500) jioSaavnMisses.clear()
        jioSaavnMisses[songId] = System.currentTimeMillis()
    }

    private fun desiredBitrateKbps(): Int {
        return when (effectiveStreamingQuality()) {
            "LOW" -> 96
            "NORMAL" -> 160
            "HIGH" -> 320
            "LOSSLESS" -> 0   // No cap — server streams the original file at native quality
            else -> 320        // Invalid/future values safely fall back to the documented default
        }
    }

    /**
     * Data Saver is a real transport policy, not a display flag. It caps High/Lossless requests
     * at the mid-tier 160 kbps profile while preserving an explicitly selected Low profile.
     * Preloading is independently disabled by PreloadController while this flag is enabled.
     */
    private fun effectiveStreamingQuality(): String {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val capabilities = connectivityManager
            ?.activeNetwork
            ?.let(connectivityManager::getNetworkCapabilities)
        val selectedProfile = if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) {
            appSettings.mobileStreamingQuality.value
        } else {
            appSettings.wifiStreamingQuality.value
        }
        val selected = selectedProfile.uppercase()
            .takeIf { it in setOf("LOW", "NORMAL", "HIGH", "LOSSLESS") }
            ?: "HIGH"
        return if (appSettings.dataSaverEnabled.value && selected in setOf("HIGH", "LOSSLESS")) {
            "NORMAL"
        } else {
            selected
        }
    }
    
    /**
     * Validate if the requested quality is supported by the provider.
     * Some providers may not support all quality levels.
     */
    private fun isSupportedQuality(quality: String): Boolean {
        // All major providers (Subsonic/Navidrome, Jellyfin) support these quality levels
        return quality.uppercase() in listOf("LOW", "NORMAL", "HIGH", "LOSSLESS")
    }
    
    /**
     * Get the fallback quality if the requested one is not supported.
     */
    private fun getFallbackQuality(unsupportedQuality: String): String {
        return when (unsupportedQuality.uppercase()) {
            else -> "HIGH" // Default fallback
        }
    }
    private fun resolveCookieInput(username: String, password: String): String {
        return when {
            looksLikeCookieBlob(password) -> password
            looksLikeCookieBlob(username) -> username
            else -> password
        }
    }

    private fun looksLikeCookieBlob(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.startsWith("{") || trimmed.contains('=')
    }

    private fun serviceToSourceType(serviceId: String): SourceType {
        return when (serviceId) {
            StreamingServiceId.SUBSONIC -> SourceType.SUBSONIC
            StreamingServiceId.JELLYFIN -> SourceType.JELLYFIN
            StreamingServiceId.YOUTUBE_MUSIC -> SourceType.YOUTUBE_MUSIC
            StreamingServiceId.JIOSAAVN -> SourceType.JIOSAAVN
            else -> SourceType.UNKNOWN
        }
    }

    private fun normalizeServiceId(serviceId: String): String {
        val normalized = serviceId.uppercase()
        return if (StreamingServiceId.all.contains(normalized)) {
            normalized
        } else {
            StreamingServiceId.SUBSONIC
        }
    }

    /**
     * Enrich streaming artists with artwork from Deezer API
     * Call this when loading artists to fill in missing artwork
     */
    suspend fun enrichArtistsWithDeezerImages(artists: List<StreamingArtist>): List<StreamingArtist> {
        return withContext(Dispatchers.IO) {
            try {
                // Check if Deezer API is available and enabled in settings
                val deezerService = NetworkClient.deezerApiService
                if (deezerService == null || !NetworkClient.isDeezerApiEnabled()) {
                    Log.d("StreamingMusicRepo", "Deezer API service not available or disabled in settings, skipping enrichment")
                    return@withContext artists // Return unchanged if API not available/enabled
                }

                val enriched = mutableListOf<StreamingArtist>()
                var lookups = 0

                deezerEnrichmentMutex.withLock {
                    try {
                        for (artist in artists) {
                            // Skip unknown/blank artists
                            if (artist.name.isBlank() || artist.name.equals("Unknown", ignoreCase = true)) {
                                enriched.add(artist)
                                continue
                            }

                            // Prefer the Deezer artist image over album art; look each artist up
                            // at most once per cache TTL.
                            val key = normalizeKey(artist.name)
                            val cached = deezerArtistImageCache.get(key)
                            val imageUrl = if (cached != null) {
                                cached.imageUrl
                            } else {
                                lookups++
                                lookUpDeezerArtistImage(deezerService, artist.name, key)
                            }
                            val enrichedArtist = if (imageUrl != null) artist.copy(artworkUri = imageUrl) else artist

                            // Cache the final artwork (Deezer or original)
                            enrichedArtist.artworkUri?.takeIf { it.isNotBlank() }?.let { cachedUri ->
                                artistArtworkCache[key] = cachedUri
                            }
                            enriched.add(enrichedArtist)
                        }
                    } finally {
                        // Persist finished lookups even if a newer catalog change cancelled this pass.
                        deezerArtistImageCache.flush()
                    }
                }

                if (lookups > 0) {
                    Log.d("StreamingMusicRepo", "Deezer artist enrichment: $lookups lookups for ${artists.size} artists")
                }
                enriched
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("StreamingMusicRepo", "Error enriching artists with Deezer images", e)
                artists // Return unchanged on error
            }
        }
    }

    /** Searches Deezer for [artistName]; caches the image URL (or its absence) under [key]. */
    private suspend fun lookUpDeezerArtistImage(
        deezerService: DeezerApiService,
        artistName: String,
        key: String
    ): String? {
        return try {
            val searchResponse = deezerService.searchArtists(artistName, limit = 5)
            val deezerArtist = searchResponse.data.firstOrNull {
                it.name.equals(artistName, ignoreCase = true)
            } ?: searchResponse.data.firstOrNull() // Fallback to best match

            val imageUrl = deezerArtist?.let {
                // Choose best quality image available
                listOf(it.pictureXl, it.pictureBig, it.pictureMedium, it.picture)
                    .firstOrNull { url -> !url.isNullOrEmpty() }
            }
            deezerArtistImageCache.put(key, imageUrl)
            imageUrl
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("StreamingMusicRepo", "Failed to fetch Deezer image for $artistName: ${e.message}")
            deezerArtistImageCache.markFailed(key)
            null
        }
    }

    /**
     * Update the repository's artistsFlow with enriched artists.
     * This ensures enriched artwork persists across recompositions and navigations.
     */
    fun updateArtistsFlow(enrichedArtists: List<StreamingArtist>) {
        artistsFlow.value = enrichedArtists
    }

    override suspend fun syncArtists(): List<StreamingArtist> {
        val serviceId = activeServiceId()
        if (!isServiceConnected(serviceId)) return emptyList()

        return try {
            // The provider clients parse the response (and sign a cover-art URL per artist) in
            // the calling coroutine, so fetch on IO rather than the caller's main dispatcher.
            val providerArtists = withContext(Dispatchers.IO) {
                when (serviceId) {
                    StreamingServiceId.SUBSONIC -> subsonicClient.getArtists().getOrNull()
                    StreamingServiceId.JELLYFIN -> jellyfinClient.getArtists().getOrNull()
                    else -> null
                }
            }
            providerArtists?.forEach { artist ->
                if (!artist.artworkUrl.isNullOrBlank()) {
                    artistArtworkCache[normalizeKey(artist.name)] = artist.artworkUrl
                }
            }
            if (!providerArtists.isNullOrEmpty()) {
                val directArtists = mapProviderArtists(serviceId, providerArtists)
                artistsFlow.value = directArtists
                updateFollowedArtistsFlow()
                Log.d("StreamingMusicRepo", "Synced ${directArtists.size} artists directly from provider")
                directArtists
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            Log.w("StreamingMusicRepo", "Failed to sync artists from provider", e)
            emptyList()
        }
    }

    private suspend fun syncArtistArtworkCache(serviceId: String) {
        syncArtists()
    }

    private companion object {
        private val AUDIO_EXTENSIONS = listOf(".mp3", ".flac", ".m4a", ".mp4", ".aac", ".ogg", ".opus", ".wav", ".wma", ".webm")
        private const val SEARCH_LIMIT = 100
        private const val MAX_CACHE_SIZE = 4000
        private const val MIN_VALID_DOWNLOAD_BYTES = 8192L

        /** How long a failed JioSaavn match is trusted before retrying the catalogue. */
        private const val JIO_SAAVN_MISS_TTL_MS = 30 * 60 * 1000L

        /** Briefly bypass a provider whose URL failed so the automatic retry uses the next one. */
        private const val PROVIDER_FAILURE_COOLDOWN_MS = 2 * 60 * 1000L

        /** Compiled once; normalizeKey() runs per artist during catalog mapping. */
        private val WHITESPACE_REGEX = "\\s+".toRegex()
    }
}
