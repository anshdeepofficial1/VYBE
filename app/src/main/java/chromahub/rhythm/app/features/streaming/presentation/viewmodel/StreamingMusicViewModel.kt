/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.presentation.viewmodel

import chromahub.rhythm.app.BuildConfig

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import chromahub.rhythm.app.core.domain.model.SourceType
import chromahub.rhythm.app.core.domain.model.StreamingConfig
import chromahub.rhythm.app.core.domain.model.StreamingQuality
import chromahub.rhythm.app.core.utils.NetworkUtils
import chromahub.rhythm.app.features.streaming.data.repository.StreamingMusicRepositoryImpl
import chromahub.rhythm.app.features.streaming.data.repository.StreamingServiceSession
import chromahub.rhythm.app.features.streaming.data.repository.StreamingServiceSessionRepository
import chromahub.rhythm.app.features.streaming.data.provider.YouTubeMusicAccount
import chromahub.rhythm.app.features.streaming.di.StreamingMusicModule
import chromahub.rhythm.app.features.streaming.domain.model.BrowseCategory
import chromahub.rhythm.app.features.streaming.domain.model.StreamingAlbum
import chromahub.rhythm.app.features.streaming.domain.model.StreamingHomeSection
import chromahub.rhythm.app.features.streaming.domain.model.StreamingExploreBundle
import chromahub.rhythm.app.features.streaming.domain.model.StreamingArtist
import chromahub.rhythm.app.features.streaming.domain.model.StreamingPlaylist
import chromahub.rhythm.app.features.streaming.domain.model.StreamingServiceId
import chromahub.rhythm.app.features.streaming.domain.model.StreamingServiceRules
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import chromahub.rhythm.app.features.streaming.domain.repository.StreamingMusicRepository
import chromahub.rhythm.app.features.streaming.infrastructure.notification.StreamingNotificationManager
import chromahub.rhythm.app.features.streaming.infrastructure.notification.SyncProgressThrottle
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeEffectTrigger
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeGlitchAction
import chromahub.rhythm.app.util.ArtistSeparator
import chromahub.rhythm.app.util.resize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import android.net.Uri
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.features.local.presentation.viewmodel.MusicViewModel
import chromahub.rhythm.app.R
import android.util.Log
import androidx.core.net.toUri
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * ViewModel for managing streaming music playback and library.
 * Handles authentication, browsing, and playback for streaming services.
 */
class StreamingMusicViewModel(application: Application) : AndroidViewModel(application) {
    private val appSettings = AppSettings.getInstance(application)

    companion object {
        private const val AUTH_PING_RETRIES = 3
        private const val AUTH_PING_RETRY_DELAY_MS = 800L
        private const val SEARCH_DEBOUNCE_MS = 225L
        private const val SEARCH_TIMEOUT_MS = 12_000L
        private const val SEARCH_CACHE_TTL_MS = 5 * 60 * 1000L
        private const val SEARCH_CACHE_MAX_ENTRIES = 30
        val albumTrackCountCache = java.util.concurrent.ConcurrentHashMap<String, Int>()
    }

    private data class CachedSearchResult(
        val result: StreamingSearchResults,
        val timestampMs: Long
    )

    private val searchCache = object : LinkedHashMap<String, CachedSearchResult>(
        SEARCH_CACHE_MAX_ENTRIES,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, CachedSearchResult>?
        ): Boolean = size > SEARCH_CACHE_MAX_ENTRIES
    }
    private val serviceSessionRepository = StreamingServiceSessionRepository(application)
    val repository = StreamingMusicModule.provideStreamingMusicRepository(application)
    private val providerRepository = repository as? StreamingMusicRepositoryImpl
    private val notificationManager = StreamingNotificationManager(application)
    private var playbackHandler: ((List<StreamingSong>, Int) -> Unit)? = null
    private var pendingPlayback: Pair<List<StreamingSong>, Int>? = null
    private var appendQueueHandler: ((String, List<StreamingSong>) -> Unit)? = null
    private var seekProgressHandler: ((Float) -> Unit)? = null
    private var seekPositionHandler: ((Long) -> Unit)? = null
    private var wasOffline: Boolean? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var networkLostJob: Job? = null
    private var networkAvailableJob: Job? = null
    private var searchJob: Job? = null
    private var pendingStartPosition: Pair<String, Long>? = null
    private val authMutex = Mutex()
    private val playRequestSequence = java.util.concurrent.atomic.AtomicLong(0L)
    private var lastSuccessfulAuthTimestamp = 0L
    private val prefetchedArtworkUrls = java.util.Collections.synchronizedSet(HashSet<String>())

    private fun prefetchArtworkUrls(urls: Iterable<String?>, limit: Int = 64) {
        val uniqueUrls = urls.asSequence()
            .filterNotNull()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { it.resize(600, 600) ?: it }
            .distinct()
            .filter { prefetchedArtworkUrls.add(it) }
            .take(limit)
            .toList()
        if (uniqueUrls.isEmpty()) return

        val appContext = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val loader = coil.Coil.imageLoader(appContext)
            uniqueUrls.forEach { artworkUrl ->
                val request = coil.request.ImageRequest.Builder(appContext)
                    .data(artworkUrl)
                    .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                    .diskCachePolicy(coil.request.CachePolicy.ENABLED)
                    .build()
                loader.enqueue(request)
            }
        }
    }

    private fun prefetchSectionArtwork(
        sections: List<StreamingHomeSection> = emptyList(),
        songs: List<StreamingSong> = emptyList(),
        albums: List<StreamingAlbum> = emptyList(),
        playlists: List<StreamingPlaylist> = emptyList(),
        artists: List<StreamingArtist> = emptyList()
    ) {
        val urls = buildList {
            sections.forEach { section ->
                section.songs.take(12).forEach { add(it.artworkUri) }
                section.albums.take(10).forEach { add(it.artworkUri) }
                section.playlists.take(8).forEach { add(it.artworkUri) }
                section.artists.take(8).forEach { add(it.artworkUri) }
            }
            songs.take(32).forEach { add(it.artworkUri) }
            albums.take(24).forEach { add(it.artworkUri) }
            playlists.take(16).forEach { add(it.artworkUri) }
            artists.take(20).forEach { add(it.artworkUri) }
        }
        prefetchArtworkUrls(urls, limit = 72)
    }

    /** The explicit YouTube Music choice (none / anonymous / signed in). */
    val youtubeAccount: StateFlow<YouTubeMusicAccount> =
        providerRepository?.youtubeAccount ?: MutableStateFlow(YouTubeMusicAccount())

    /** Live metadata updates (hydrated artists, album, artwork) emitted during playback or cache repair. */
    val songMetadataUpdates = providerRepository?.songMetadataUpdates

    private val _isYouTubeSigningIn = MutableStateFlow(false)
    val isYouTubeSigningIn: StateFlow<Boolean> = _isYouTubeSigningIn.asStateFlow()

    private val _youtubeSignInError = MutableStateFlow<String?>(null)
    val youtubeSignInError: StateFlow<String?> = _youtubeSignInError.asStateFlow()

    fun showToast(message: String, duration: Int = Toast.LENGTH_SHORT) {
        viewModelScope.launch(Dispatchers.Main) {
            Toast.makeText(getApplication(), message, duration).show()
        }
    }

    fun showToast(resId: Int, duration: Int = Toast.LENGTH_SHORT) {
        viewModelScope.launch(Dispatchers.Main) {
            Toast.makeText(getApplication(), resId, duration).show()
        }
    }

    private fun showStatusToast(resId: Int) {
        if (appSettings.appMode.value != "STREAMING") return
        viewModelScope.launch(Dispatchers.Main) {
            Toast.makeText(getApplication(), resId, Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateOnlineStatus(isOnline: Boolean) {
        val previous = wasOffline
        if (previous == null) {
            wasOffline = !isOnline
            return
        }
        if (previous && isOnline) {
            wasOffline = false
            showStatusToast(R.string.rhythm_go_online_toast)
        } else if (!previous && !isOnline) {
            wasOffline = true
            showStatusToast(R.string.rhythm_go_offline_toast)
        }
    }

    fun switchToDownloadedMode() {
        _isAuthenticated.value = false
        notificationManager.cancelSyncNotification()
        val downloaded = _downloadedSongs.value
        val downloadedAlb = if (_downloadedAlbums.value.isNotEmpty()) _downloadedAlbums.value else deriveAlbumsFromSongs(downloaded, limit = 500)
        val downloadedArt = if (_downloadedArtists.value.isNotEmpty()) _downloadedArtists.value else deriveArtistsFromSongs(downloaded, limit = 500)
        
        _downloadedSongs.value = downloaded
        _downloadedAlbums.value = downloadedAlb
        _downloadedArtists.value = downloadedArt
        _allSongs.value = downloaded
        _savedAlbums.value = downloadedAlb
        _newReleases.value = downloadedAlb
        _followedArtists.value = downloadedArt
        _recommendations.value = downloaded.shuffled().take(24)
        _savedPlaylists.value = emptyList()
        _likedSongs.value = emptyList()
        _isLoading.value = false
        _syncProgress.value = StreamingSyncProgress(isSyncing = false, stage = StreamingSyncStage.Idle)
    }

    private fun registerNetworkCallback() {
        try {
            val connectivityManager = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    networkLostJob?.cancel()
                    networkAvailableJob?.cancel()
                    _isOnline.value = true
                    updateOnlineStatus(true)
                    if (appSettings.appMode.value != "STREAMING" || appSettings.offlineMode.value) return

                    networkAvailableJob = viewModelScope.launch {
                        delay(1000)
                        if (!NetworkUtils.isNetworkAvailable(getApplication())) return@launch
                        val serviceId = appSettings.streamingService.value
                        if (serviceSessionRepository.isConnected(serviceId)) {
                            val connected = checkAndSyncAuthentication(serviceId, forceCheck = true)
                            if (connected) {
                                loadHomeContent()
                                loadLibrary()
                            }
                        }
                    }
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    if (hasInternet) {
                        networkLostJob?.cancel()
                        if (!_isOnline.value) {
                            _isOnline.value = true
                            updateOnlineStatus(true)
                        }
                    } else {
                        networkAvailableJob?.cancel()
                        _isOnline.value = false
                        updateOnlineStatus(false)
                        switchToDownloadedMode()
                    }
                }

                override fun onLost(network: Network) {
                    networkAvailableJob?.cancel()
                    if (NetworkUtils.isNetworkAvailable(getApplication())) {
                        return
                    }
                    _isOnline.value = false
                    updateOnlineStatus(false)
                    switchToDownloadedMode()
                }
            }
            networkCallback = callback
            connectivityManager?.registerDefaultNetworkCallback(callback)
        } catch (e: Exception) {
            Log.w("StreamingMusicViewModel", "Failed to register network callback", e)
        }
    }

    override fun onCleared() {
        super.onCleared()
        try {
            networkCallback?.let {
                val connectivityManager = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                connectivityManager?.unregisterNetworkCallback(it)
            }
        } catch (e: Exception) {
            // Ignore callback unregister error
        }
    }

    
    // Network & Authentication state
    private val _isOnline = MutableStateFlow(NetworkUtils.isNetworkAvailable(application))
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _isAuthenticated = MutableStateFlow(false)
    val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    val serviceSessions: StateFlow<Map<String, StreamingServiceSession>> = serviceSessionRepository.sessions
    
    private val _currentService = MutableStateFlow(SourceType.YOUTUBE_MUSIC)
    val currentService: StateFlow<SourceType> = _currentService.asStateFlow()
    
    private val _streamingConfig = MutableStateFlow(
        StreamingConfig(
            streamingQuality = runCatching {
                StreamingQuality.valueOf(appSettings.streamingQuality.value.uppercase())
            }.getOrDefault(StreamingQuality.HIGH)
        )
    )
    val streamingConfig: StateFlow<StreamingConfig> = _streamingConfig.asStateFlow()
    
    // Loading state
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _syncProgress = MutableStateFlow(StreamingSyncProgress())
    val syncProgress: StateFlow<StreamingSyncProgress> = _syncProgress.asStateFlow()

    private val _hasLoadedHomeContent = MutableStateFlow(false)
    val hasLoadedHomeContent: StateFlow<Boolean> = _hasLoadedHomeContent.asStateFlow()

    private val _hasLoadedLibrary = MutableStateFlow(false)
    val hasLoadedLibrary: StateFlow<Boolean> = _hasLoadedLibrary.asStateFlow()
    
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    
    // Home content
    private val _homeSections = MutableStateFlow<List<StreamingHomeSection>>(emptyList())
    val homeSections: StateFlow<List<StreamingHomeSection>> = _homeSections.asStateFlow()

    private val _exploreBundle = MutableStateFlow<StreamingExploreBundle?>(null)
    val exploreBundle: StateFlow<StreamingExploreBundle?> = _exploreBundle.asStateFlow()

    private val _recommendations = MutableStateFlow<List<StreamingSong>>(emptyList())
    val recommendations: StateFlow<List<StreamingSong>> = _recommendations.asStateFlow()
    
    private val _newReleases = MutableStateFlow<List<StreamingAlbum>>(emptyList())
    val newReleases: StateFlow<List<StreamingAlbum>> = _newReleases.asStateFlow()
    
    private val _featuredPlaylists = MutableStateFlow<List<StreamingPlaylist>>(emptyList())
    val featuredPlaylists: StateFlow<List<StreamingPlaylist>> = _featuredPlaylists.asStateFlow()
    
    // Browse content
    private val _browseCategories = MutableStateFlow<List<BrowseCategory>>(emptyList())
    val browseCategories: StateFlow<List<BrowseCategory>> = _browseCategories.asStateFlow()
    
    private val _topCharts = MutableStateFlow<List<StreamingSong>>(emptyList())
    val topCharts: StateFlow<List<StreamingSong>> = _topCharts.asStateFlow()
    
    // Library content
    private val _likedSongs = MutableStateFlow<List<StreamingSong>>(emptyList())
    val likedSongs: StateFlow<List<StreamingSong>> = _likedSongs.asStateFlow()
    
    private val _savedAlbums = MutableStateFlow<List<StreamingAlbum>>(emptyList())
    val savedAlbums: StateFlow<List<StreamingAlbum>> = _savedAlbums.asStateFlow()
    
    private val _followedArtists = MutableStateFlow<List<StreamingArtist>>(emptyList())
    val followedArtists: StateFlow<List<StreamingArtist>> = _followedArtists.asStateFlow()
    private val _artistProfilesByName = MutableStateFlow<Map<String, StreamingArtist>>(emptyMap())
    val artistProfilesByName: StateFlow<Map<String, StreamingArtist>> = _artistProfilesByName.asStateFlow()
    private val artistProfileLookups = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val _artistFollowRequests = MutableStateFlow<Set<String>>(emptySet())
    val artistFollowRequests: StateFlow<Set<String>> = _artistFollowRequests.asStateFlow()
    
    private val _savedPlaylists = MutableStateFlow<List<StreamingPlaylist>>(emptyList())
    val savedPlaylists: StateFlow<List<StreamingPlaylist>> = _savedPlaylists.asStateFlow()
    
    private val _downloadedSongs = MutableStateFlow(
        (repository.getDownloadedSongs() as? StateFlow<List<StreamingSong>>)?.value.orEmpty()
    )
    val downloadedSongs: StateFlow<List<StreamingSong>> = _downloadedSongs.asStateFlow()

    /** Cached offline file sizes (in bytes) keyed by `StreamingSong.id`, resolved on Dispatchers.IO. */
    private val _downloadedSongSizesById = MutableStateFlow<Map<String, Long>>(emptyMap())
    val downloadedSongSizesById: StateFlow<Map<String, Long>> = _downloadedSongSizesById.asStateFlow()

    /** Songs already fetched once, so a second play can start without touching the network. */
    val cachedSongs: Flow<List<StreamingSong>> = repository.getCachedSongs()

    private val _downloadedAlbums = MutableStateFlow(
        deriveAlbumsFromSongs(_downloadedSongs.value, limit = 500)
    )
    val downloadedAlbums: StateFlow<List<StreamingAlbum>> = _downloadedAlbums.asStateFlow()

    private val _downloadedArtists = MutableStateFlow(
        deriveArtistsFromSongs(_downloadedSongs.value, limit = 500)
    )
    val downloadedArtists: StateFlow<List<StreamingArtist>> = _downloadedArtists.asStateFlow()

    private val _downloadProgressById = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgressById: StateFlow<Map<String, Float>> = _downloadProgressById.asStateFlow()

    private val vmDownloadingSongIds = MutableStateFlow<Set<String>>(emptySet())
    private val _downloadingSongIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadingSongIds: StateFlow<Set<String>> = _downloadingSongIds.asStateFlow()

    // All provider songs (full catalog exposed by repository)
    private val _allSongs = MutableStateFlow<List<StreamingSong>>(emptyList())
    val allSongs: StateFlow<List<StreamingSong>> = _allSongs.asStateFlow()
    
    // Current playback state
    private val _currentSong = MutableStateFlow<StreamingSong?>(null)
    val currentSong: StateFlow<StreamingSong?> = _currentSong.asStateFlow()
    
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()
    
    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()
    
    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()
    
    // Queue
    private val _queue = MutableStateFlow<List<StreamingSong>>(emptyList())
    val queue: StateFlow<List<StreamingSong>> = _queue.asStateFlow()

    private val _aiCuratedFeed = MutableStateFlow<chromahub.rhythm.app.infrastructure.network.VybeAiEngine.AiCuratedFeedPlan?>(
        chromahub.rhythm.app.infrastructure.network.VybeAiEngine.getCachedFeedPlan(application)
    )
    val aiCuratedFeed: StateFlow<chromahub.rhythm.app.infrastructure.network.VybeAiEngine.AiCuratedFeedPlan?> = _aiCuratedFeed.asStateFlow()

    private val _aiCuratedSongs = MutableStateFlow<List<StreamingSong>>(emptyList())
    val aiCuratedSongs: StateFlow<List<StreamingSong>> = _aiCuratedSongs.asStateFlow()

    private val _isCuratingAiFeed = MutableStateFlow(false)
    val isCuratingAiFeed: StateFlow<Boolean> = _isCuratingAiFeed.asStateFlow()

    private var aiFeedJob: Job? = null
    
    // Search state
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    
    private val _searchResults = MutableStateFlow<StreamingSearchResults>(StreamingSearchResults())
    val searchResults: StateFlow<StreamingSearchResults> = _searchResults.asStateFlow()
    
    init {
        observeSelectedService()
        registerNetworkCallback()
        // Refresh signed-in Google account photo/metadata if previously persisted without avatarUrl
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { providerRepository?.refreshYouTubeAccountProfileIfMissing() }
        }
        // Pre-warm disk catalog early, but defer bulk artwork prefetch until UI opening settles
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                repository.awaitCatalogCacheLoaded()
                kotlinx.coroutines.delay(1400)
                prefetchSectionArtwork(
                    sections = repository.getCachedHomeSections(),
                    songs = repository.getSongs().first().filterIsInstance<StreamingSong>(),
                    albums = repository.getAlbums().first().filterIsInstance<StreamingAlbum>(),
                    playlists = repository.getPlaylists().first().filterIsInstance<StreamingPlaylist>(),
                    artists = repository.getArtists().first().filterIsInstance<StreamingArtist>()
                )
            }
        }
        // Keep an updated view of the provider catalog exposed by the repository
        viewModelScope.launch {
            repository.getSongs().collect { items ->
                val catalogSongs = items.filterIsInstance<StreamingSong>()
                _allSongs.value = catalogSongs
            }
        }
        // Keep an updated view of provider artists
        viewModelScope.launch {
            repository.getArtists().collect { items ->
                val artists = items.filterIsInstance<StreamingArtist>()
                if (artists.isNotEmpty() && _followedArtists.value.isEmpty()) {
                    _followedArtists.value = artists
                }
            }
        }
        // Keep an updated view of provider albums
        viewModelScope.launch {
            repository.getAlbums().collect { items ->
                val albums = items.filterIsInstance<StreamingAlbum>()
                if (albums.isNotEmpty() && _savedAlbums.value.isEmpty()) {
                    _savedAlbums.value = albums
                }
            }
        }
        // Keep an updated view of downloaded songs (derive albums/artists & file sizes off Main thread)
        viewModelScope.launch {
            repository.getDownloadedSongs().collect { items ->
                val downloaded = items.filterIsInstance<StreamingSong>()
                _downloadedSongs.value = downloaded
                val (derivedAlbums, derivedArtists) = withContext(Dispatchers.Default) {
                    deriveAlbumsFromSongs(downloaded, limit = 500) to
                        deriveArtistsFromSongs(downloaded, limit = 500)
                }
                _downloadedAlbums.value = derivedAlbums
                _downloadedArtists.value = derivedArtists
                val resolvedSizes = computeDownloadedFileSizes(downloaded)
                _downloadedSongSizesById.value = resolvedSizes
                if (!_isAuthenticated.value || appSettings.offlineMode.value || !NetworkUtils.isNetworkAvailable(getApplication())) {
                    switchToDownloadedMode()
                }
            }
        }
        // Refresh Home shelves when background artwork/metadata hydration repairs personal rails
        providerRepository?.let { repo ->
            viewModelScope.launch {
                repo.homeSectionsUpdates.collect { updatedSections ->
                    if (updatedSections.isNotEmpty()) {
                        _homeSections.value = updatedSections
                        prefetchSectionArtwork(sections = updatedSections)
                    }
                }
            }
            viewModelScope.launch {
                repo.songMetadataUpdates.collect { updated ->
                    _currentSong.value?.let { cur ->
                        if (cur.id == updated.id) {
                            _currentSong.value = updated
                        }
                    }
                    if (_queue.value.any { it.id == updated.id }) {
                        _queue.value = _queue.value.map { if (it.id == updated.id) updated else it }
                    }
                    if (_homeSections.value.any { sec -> sec.songs.any { it.id == updated.id } }) {
                        _homeSections.value = _homeSections.value.map { sec ->
                            if (sec.songs.any { it.id == updated.id }) {
                                sec.copy(songs = sec.songs.map { if (it.id == updated.id) updated else it })
                            } else sec
                        }
                    }
                }
            }
        }
        // Keep unified download progress across UI triggers (Library, Home, Search, Player)
        viewModelScope.launch {
            repository.getDownloadProgress().collect { repoProgress ->
                _downloadProgressById.value = repoProgress
                _downloadingSongIds.value = vmDownloadingSongIds.value + repoProgress.keys
            }
        }
        // React immediately to offline mode toggles
        viewModelScope.launch {
            appSettings.offlineMode.drop(1).collect { isOffline ->
                if (isOffline) {
                    switchToDownloadedMode()
                } else {
                    if (NetworkUtils.isNetworkAvailable(getApplication())) {
                        val serviceId = appSettings.streamingService.value
                        if (serviceSessionRepository.isConnected(serviceId)) {
                            val connected = checkAndSyncAuthentication(serviceId, forceCheck = true)
                            if (connected) {
                                loadHomeContent()
                                loadLibrary()
                            }
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            appSettings.appMode.drop(1).collect { mode ->
                if (mode == "STREAMING") {
                    if (NetworkUtils.isNetworkAvailable(getApplication()) && !appSettings.offlineMode.value) {
                        val serviceId = appSettings.streamingService.value
                        if (serviceSessionRepository.isConnected(serviceId)) {
                            val connected = checkAndSyncAuthentication(serviceId, forceCheck = true)
                            if (connected) {
                                loadHomeContent()
                                loadLibrary()
                            } else {
                                switchToDownloadedMode()
                            }
                        } else {
                            switchToDownloadedMode()
                        }
                    } else {
                        switchToDownloadedMode()
                    }
                } else {
                    notificationManager.cancelSyncNotification()
                }
            }
        }

        viewModelScope.launch {
            appSettings.streamingQuality.drop(1).collect { qualityName ->
                val quality = try {
                    StreamingQuality.valueOf(qualityName.uppercase())
                } catch (_: Exception) {
                    StreamingQuality.HIGH
                }
                if (_streamingConfig.value.streamingQuality != quality) {
                    _streamingConfig.value = _streamingConfig.value.copy(streamingQuality = quality)
                    refreshCurrentSession()
                    refreshCurrentPlaybackQueue()
                }
            }
        }
    }

    private fun observeSelectedService() {
        viewModelScope.launch {
            appSettings.streamingService.collect { serviceId ->
                val normalizedServiceId = normalizeServiceId(serviceId)
                if (normalizedServiceId != serviceId) {
                    appSettings.setStreamingService(normalizedServiceId)
                    return@collect
                }

                _currentService.value = sourceTypeFromServiceId(normalizedServiceId)

                if (appSettings.appMode.value == "STREAMING" && !appSettings.offlineMode.value && NetworkUtils.isNetworkAvailable(getApplication())) {
                    val connected = checkAndSyncAuthentication(normalizedServiceId)
                    if (connected) {
                        loadHomeContent()
                        loadLibrary()
                    } else {
                        switchToDownloadedMode()
                    }
                } else {
                    switchToDownloadedMode()
                }
            }
        }
    }
    
    /**
     * Check if user is authenticated with the current service.
     */
    private fun checkAuthenticationStatus() {
        viewModelScope.launch {
            checkAndSyncAuthentication()
        }
    }
    
    /**
     * Select a streaming service.
     */
    fun selectService(service: SourceType) {
        viewModelScope.launch {
            val serviceId = serviceIdFromSourceType(service)
            _currentService.value = service
            if (appSettings.streamingService.value != serviceId) {
                appSettings.setStreamingService(serviceId)
            }
            checkAndSyncAuthentication(serviceId)
        }
    }
    
    /**
     * Authenticate with the current streaming service.
     */
    fun authenticate() {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            
            try {
                checkAndSyncAuthentication()
                if (!_isAuthenticated.value) {
                    _error.value = "Open service setup and connect an account first"
                }
            } catch (e: Exception) {
                _error.value = "Authentication failed: ${e.message}"
            } finally {
                _isLoading.value = false
            }
        }
    }
    
    /**
     * Log out from the current streaming service.
     */
    fun logout() {
        val selectedService = appSettings.streamingService.value
        disconnectService(selectedService)
    }

    fun connectService(serviceId: String, serverUrl: String, username: String, password: String) {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null

            try {
                val normalizedServiceId = normalizeServiceId(serviceId)
                validateCredentials(normalizedServiceId, serverUrl, username, password)

                val connection = providerRepository?.connect(
                    serviceId = normalizedServiceId,
                    serverUrl = serverUrl,
                    username = username,
                    password = password,
                    saveCredentials = appSettings.rememberStreamingPasswords.value
                ) ?: throw IllegalStateException("Streaming repository is not initialized")

                serviceSessionRepository.connect(
                    serviceId = normalizedServiceId,
                    serverUrl = connection.serverUrl.trim(),
                    username = connection.displayName.trim()
                )
                if (appSettings.streamingService.value != normalizedServiceId) {
                    appSettings.setStreamingService(normalizedServiceId)
                }
                checkAndSyncAuthentication(normalizedServiceId)
                loadHomeContent()
                loadLibrary(forceSync = true)

                if (normalizedServiceId == StreamingServiceId.YOUTUBE_MUSIC) {
                    showToast(R.string.youtube_music_anonymous_connected_toast)
                }
                
                // Show success notification
                notificationManager.notifyAuthenticationSuccess(getSourceTypeName(sourceTypeFromServiceId(normalizedServiceId)))
            } catch (e: Exception) {
                val userMessage = when {
                    e is java.net.ConnectException ||
                    e is java.net.SocketTimeoutException ||
                    (e is java.io.IOException && (e.message?.contains("connect", ignoreCase = true) == true ||
                                                  e.message?.contains("timeout", ignoreCase = true) == true)) ||
                    e.cause is java.net.ConnectException ||
                    e.cause is java.net.SocketTimeoutException ->
                        "Cannot reach server. Please check that the server address and port are correct and that the server is online and reachable from this device."
                    e is java.net.UnknownHostException ||
                    e.cause is java.net.UnknownHostException ->
                        "Server not found. Please check the server URL."
                    e is javax.net.ssl.SSLException ||
                    e.cause is javax.net.ssl.SSLException ->
                        "Secure connection failed. The server's certificate may not be trusted."
                    e.message?.contains("HTTP 401", ignoreCase = true) == true ||
                    e.message?.contains("401", ignoreCase = true) == true ->
                        "Incorrect username or password."
                    e.message?.contains("HTTP 4", ignoreCase = true) == true ->
                        "Server rejected the connection (${e.message}). Check credentials and server version."
                    else -> "Connection failed: ${e.message}"
                }
                _error.value = userMessage
                notificationManager.notifyAuthenticationFailed(getSourceTypeName(_currentService.value))
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun disconnectService(serviceId: String) {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null

            try {
                val normalizedServiceId = normalizeServiceId(serviceId)
                providerRepository?.disconnect(normalizedServiceId)

                serviceSessionRepository.disconnect(normalizedServiceId)
                if (appSettings.streamingService.value == normalizedServiceId) {
                    checkAndSyncAuthentication(normalizedServiceId)
                    clearContent()
                }
            } catch (e: Exception) {
                _error.value = "Disconnect failed: ${e.message}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    /** Explicit public-catalog choice: never inferred from a leftover visitor id. */
    fun connectYouTubeAnonymous() {
        connectService(
            serviceId = StreamingServiceId.YOUTUBE_MUSIC,
            serverUrl = "",
            username = "",
            password = ""
        )
    }

    /**
     * Finish the Google WebView sign-in. The cookie was captured from Google's own page and is
     * verified by the provider before the account is persisted. The session, home feed, and
     * library are only refreshed after verification succeeds.
     */
    fun signInYouTube(cookie: String, visitorData: String?) {
        viewModelScope.launch {
            _isYouTubeSigningIn.value = true
            _youtubeSignInError.value = null
            _error.value = null
            try {
                val repository = providerRepository
                    ?: throw IllegalStateException("Streaming repository is not initialized")
                val account = repository.signInYouTube(cookie, visitorData).getOrThrow()
                val displayName = account.displayName
                    ?.takeIf { it.isNotBlank() }
                    ?: account.email?.takeIf { it.isNotBlank() }
                    ?: "VYBE Account"

                serviceSessionRepository.connect(
                    serviceId = StreamingServiceId.YOUTUBE_MUSIC,
                    serverUrl = "https://music.youtube.com",
                    username = displayName
                )
                if (appSettings.streamingService.value != StreamingServiceId.YOUTUBE_MUSIC) {
                    appSettings.setStreamingService(StreamingServiceId.YOUTUBE_MUSIC)
                }
                checkAndSyncAuthentication(StreamingServiceId.YOUTUBE_MUSIC, forceCheck = true)
                loadHomeContent()
                loadLibrary(forceSync = true)

                showToast(
                    getApplication<Application>().getString(
                        R.string.youtube_music_connected_toast,
                        displayName
                    )
                )
                notificationManager.notifyAuthenticationSuccess(
                    getSourceTypeName(SourceType.YOUTUBE_MUSIC)
                )
            } catch (e: Exception) {
                Log.w("StreamingMusicViewModel", "YouTube Music sign-in failed", e)
                _youtubeSignInError.value = e.message
                    ?.takeIf { it.isNotBlank() }
                    ?: getApplication<Application>().getString(R.string.youtube_music_login_error)
            } finally {
                _isYouTubeSigningIn.value = false
            }
        }
    }

    /**
     * Forget the Google session and return to the explicit account choice. This does not start
     * anonymous mode; the user decides that separately.
     */
    fun signOutYouTube() {
        viewModelScope.launch {
            _youtubeSignInError.value = null
            providerRepository?.signOutYouTube()
            serviceSessionRepository.disconnect(StreamingServiceId.YOUTUBE_MUSIC)
            if (appSettings.streamingService.value == StreamingServiceId.YOUTUBE_MUSIC) {
                checkAndSyncAuthentication(StreamingServiceId.YOUTUBE_MUSIC)
                clearContent()
                // Returning to the account choice is a deliberate state, not an error.
                _error.value = null
            }
        }
    }

    fun clearYouTubeSignInError() {
        _youtubeSignInError.value = null
    }

    fun getServiceSession(serviceId: String): StreamingServiceSession {
        return serviceSessionRepository.getSession(serviceId)
    }

    fun setPlaybackHandler(handler: (List<StreamingSong>, Int) -> Unit) {
        playbackHandler = handler
        pendingPlayback?.let { (pendingQueue, pendingIndex) ->
            pendingPlayback = null
            handler(pendingQueue, pendingIndex)
        }
    }

    fun setAppendQueueHandler(handler: ((String, List<StreamingSong>) -> Unit)?) {
        appendQueueHandler = handler
    }

    fun setSeekHandlers(
        progressHandler: (Float) -> Unit,
        positionHandler: (Long) -> Unit
    ) {
        seekProgressHandler = progressHandler
        seekPositionHandler = positionHandler
    }
    
    /**
     * Report an error to the user.
     */
    fun reportError(message: String) {
        _error.value = message
    }
    
    /**
     * Report a warning (stored in error state for display).
     */
    fun reportWarning(message: String) {
        _error.value = message
    }
    
    /**
     * Refresh the current service session connection status.
     */
    fun refreshCurrentSession() {
        viewModelScope.launch {
            val currentServiceId = appSettings.streamingService.value
            checkAndSyncAuthentication(currentServiceId)
        }
    }
    
    /**
     * Load home screen content.
     */
    fun loadHomeContent() {
        viewModelScope.launch {
            _isLoading.value = true
            // Keep the last good Home on screen while it refreshes. Clearing this flag collapses
            // all personalised shelves and makes the static Explore block jump to the top.
            val alreadyHadHome = _homeSections.value.isNotEmpty() ||
                _recommendations.value.isNotEmpty() || _newReleases.value.isNotEmpty()
            if (!alreadyHadHome) _hasLoadedHomeContent.value = false
            
            try {
                // The catalog cache is loaded from disk during app start. Hydrate Home from it
                // before doing authentication or any network request so the first frame is useful.
                repository.awaitCatalogCacheLoaded()
                if (repository.hasCachedCatalog()) {
                    val cachedSongs = runCatching {
                        repository.getSongs().first().filterIsInstance<StreamingSong>()
                    }.getOrDefault(emptyList())
                    val cachedAlbums = runCatching {
                        repository.getAlbums().first().filterIsInstance<StreamingAlbum>()
                    }.getOrDefault(emptyList())
                    val cachedPlaylists = runCatching {
                        repository.getPlaylists().first().filterIsInstance<StreamingPlaylist>()
                    }.getOrDefault(emptyList())
                    val cachedSections = repository.getCachedHomeSections()

                    if (_allSongs.value.isEmpty() && cachedSongs.isNotEmpty()) _allSongs.value = cachedSongs
                    if (_recommendations.value.isEmpty() && cachedSongs.isNotEmpty()) {
                        _recommendations.value = cachedSongs.take(24)
                    }
                    if (_newReleases.value.isEmpty() && cachedAlbums.isNotEmpty()) {
                        _newReleases.value = cachedAlbums.take(24)
                    }
                    if (_featuredPlaylists.value.isEmpty() && cachedPlaylists.isNotEmpty()) {
                        _featuredPlaylists.value = cachedPlaylists.take(24)
                    }
                    if (_homeSections.value.isEmpty() && cachedSections.isNotEmpty()) {
                        _homeSections.value = cachedSections
                    }
                    if (cachedSongs.isNotEmpty() || cachedAlbums.isNotEmpty() || cachedSections.isNotEmpty()) {
                        _hasLoadedHomeContent.value = true
                        prefetchSectionArtwork(
                            sections = cachedSections,
                            songs = cachedSongs,
                            albums = cachedAlbums,
                            playlists = cachedPlaylists
                        )
                    }
                }

                if (!checkAndSyncAuthentication()) {
                    switchToDownloadedMode()
                    return@launch
                }
                
                // Check network constraints
                if (!NetworkUtils.canStream(getApplication(), appSettings.allowCellularStreaming.value)) {
                    switchToDownloadedMode()
                    _error.value = "Streaming not allowed on current network"
                    return@launch
                }
                
                if (appSettings.offlineMode.value) {
                    switchToDownloadedMode()
                    _error.value = null
                    return@launch
                }

                // Independent provider calls run together. Whichever completes first updates its
                // shelf without holding the whole Home behind playlist sync or Explore.
                val newReleases = coroutineScope {
                    val recommendationsDeferred = async {
                        repository.getRecommendations(limit = 24).ifEmpty {
                            repository.getRandomSongs(limit = 24)
                        }
                    }
                    val releasesDeferred = async { repository.getNewReleases(limit = 24) }
                    val playlistsDeferred = async {
                        repository.syncPlaylists().ifEmpty {
                            repository.getFeaturedPlaylists(limit = 24)
                        }
                    }
                    val sectionsDeferred = async { repository.getHomeSections() }
                    val exploreDeferred = async { runCatching { repository.getExplore() }.getOrNull() }

                    val sections = sectionsDeferred.await()
                    if (sections.isNotEmpty()) {
                        _homeSections.value = sections
                        prefetchSectionArtwork(sections = sections)
                    }
                    _hasLoadedHomeContent.value = true

                    val recommendations = recommendationsDeferred.await()
                    if (recommendations.isNotEmpty()) {
                        _recommendations.value = recommendations
                        prefetchSectionArtwork(songs = recommendations)
                    }
                    val releases = releasesDeferred.await()
                    if (releases.isNotEmpty()) {
                        _newReleases.value = releases
                        prefetchSectionArtwork(albums = releases)
                    }
                    val featuredPlaylists = playlistsDeferred.await()
                    if (featuredPlaylists.isNotEmpty()) {
                        _featuredPlaylists.value = featuredPlaylists
                        prefetchSectionArtwork(playlists = featuredPlaylists)
                    }
                    exploreDeferred.await()?.let { bundle ->
                        _exploreBundle.value = bundle
                        prefetchSectionArtwork(
                            songs = bundle.charts,
                            albums = bundle.newReleases,
                            playlists = bundle.podcasts
                        )
                    }
                    releases
                }

                try {
                    val artistSeeds = buildList {
                        appSettings.getLastPlayedSong()?.let(::add)
                        (_likedSongs.value + _downloadedSongs.value)
                            .distinctBy { it.id }
                            .take(60)
                            .forEach { s ->
                                add(
                                    chromahub.rhythm.app.shared.data.model.Song(
                                        id = s.id,
                                        title = s.title,
                                        artist = s.artist,
                                        album = s.album,
                                        duration = s.duration,
                                        uri = android.net.Uri.EMPTY
                                    )
                                )
                            }
                    }
                    val playedArtistNames = withContext(Dispatchers.IO) {
                        chromahub.rhythm.app.shared.data.repository.PlaybackStatsRepository
                            .getInstance(getApplication())
                            .getRecentlyPlayedArtistNames(daysBack = 30, limit = 40)
                    }
                    val releaseCandidates = _exploreBundle.value?.newReleases?.takeIf { it.isNotEmpty() }
                        ?: newReleases.filter { it.year != null || !it.releaseDate.isNullOrBlank() }
                    chromahub.rhythm.app.util.ArtistReleaseNotificationManager.checkAndNotify(
                        context = getApplication(),
                        newReleases = releaseCandidates,
                        recentSongs = artistSeeds,
                        followedArtists = _followedArtists.value,
                        listenedArtistNames = playedArtistNames
                    )
                } catch (e: Exception) {
                    Log.w("StreamingMusicViewModel", "Failed checking new release notifications", e)
                }
                refreshAiCuratedFeed(forceRefresh = false)
            } catch (e: Exception) {
                Log.e("StreamingMusicViewModel", "loadHomeContent failed", e)
                val isNetworkDown = !NetworkUtils.isNetworkAvailable(getApplication())
                if (isNetworkDown) {
                    switchToDownloadedMode()
                    updateOnlineStatus(false)
                    _error.value = "Connection lost. Switched to downloaded content."
                } else {
                    _error.value = "Failed to load content: ${e.message}"
                }
            } finally {
                _hasLoadedHomeContent.value = true
                _isLoading.value = false
            }
        }
    }
    
    /**
     * Refresh home screen and library content.
     */
    fun refreshHome() {
        viewModelScope.launch {
            checkAndSyncAuthentication(forceCheck = true)
            loadHomeContent()
            loadLibrary(forceSync = true)
        }
    }

    /**
     * Refresh library content.
     */
    fun refreshLibrary() {
        loadLibrary(forceSync = true)
    }
    
    /**
     * Load browse categories.
     */
    fun loadBrowseCategories() {
        viewModelScope.launch {
            _isLoading.value = true
            
            try {
                if (!checkAndSyncAuthentication()) {
                    _browseCategories.value = emptyList()
                    return@launch
                }

                _browseCategories.value = repository.getBrowseCategories()
            } catch (e: Exception) {
                _error.value = "Failed to load categories: ${e.message}"
            } finally {
                _isLoading.value = false
            }
        }
    }
    
    /**
     * Load top charts.
     */
    fun loadTopCharts() {
        viewModelScope.launch {
            _isLoading.value = true
            
            try {
                if (!checkAndSyncAuthentication()) {
                    _topCharts.value = emptyList()
                    return@launch
                }

                _topCharts.value = repository.getTopCharts()
            } catch (e: Exception) {
                _error.value = "Failed to load charts: ${e.message}"
            } finally {
                _isLoading.value = false
            }
        }
    }
    
    /**
     * The disk cache may predate a server-side library change: check cheaply in the background
     * and run the full sync only if the library did change. The repository runs the check once
     * per process, so repeated cached loads (e.g. while that sync runs) do not start more syncs.
     */
    private fun checkCachedCatalogInBackground() {
        viewModelScope.launch {
            val outdated = try { repository.isCatalogOutdated() } catch (e: Exception) { false }
            if (outdated) {
                Log.d("StreamingMusicViewModel", "Server library changed since the cached catalog; syncing")
                loadLibrary(forceSync = true)
            }
        }
    }

    /**
     * Load user's library content.
     * @param forceSync If true, performs a full network sync and shows notifications.
     *                  If false, loads quickly from disk/memory cache without notifications or server overhead.
     */
    fun loadLibrary(forceSync: Boolean = false) {
        viewModelScope.launch {
            _isLoading.value = true
            val serviceName = getSourceTypeName(_currentService.value)

            // The cache loads in the background at start-up; wait for it (showing the loading state).
            repository.awaitCatalogCacheLoaded()

            // Fast path: if not forced and cache exists, load immediately from disk without network sync or notifications
            if (!forceSync && repository.hasCachedCatalog()) {
                try {
                    val likedSongs = try { repository.getLikedSongs().first() } catch (e: Exception) { emptyList() }
                    val followedArtists = try { repository.getFollowedArtists().first() } catch (e: Exception) { emptyList() }
                    val downloadedSongs = try { repository.getDownloadedSongs().first() } catch (e: Exception) { emptyList() }
                    val savedPlaylists = try {
                        repository.getPlaylists().first().filterIsInstance<StreamingPlaylist>()
                    } catch (e: Exception) {
                        emptyList()
                    }
                    val savedAlbums = try { repository.getSavedAlbums().first() } catch (e: Exception) { emptyList() }
                    val catalogSongs = try {
                        repository.getSongs().first().filterIsInstance<StreamingSong>()
                    } catch (e: Exception) {
                        emptyList()
                    }
                    val catalogArtists = try {
                        repository.getArtists().first()
                            .filterIsInstance<StreamingArtist>()
                            .distinctBy { it.id }
                    } catch (e: Exception) {
                        emptyList()
                    }

                    val latestDownloadedSongs = try {
                        repository.getDownloadedSongs().first()
                    } catch (_: Exception) {
                        _downloadedSongs.value
                    }
                    _likedSongs.value = likedSongs
                    _savedAlbums.value = savedAlbums
                    _followedArtists.value = catalogArtists.ifEmpty { followedArtists }
                    _savedPlaylists.value = savedPlaylists
                    _downloadedSongs.value = latestDownloadedSongs
                    _downloadedAlbums.value = deriveAlbumsFromSongs(latestDownloadedSongs, limit = 500)
                    _downloadedArtists.value = deriveArtistsFromSongs(latestDownloadedSongs, limit = 500)
                    if (catalogSongs.isNotEmpty()) {
                        _allSongs.value = catalogSongs
                    }
                    if (_featuredPlaylists.value.isEmpty()) {
                        _featuredPlaylists.value = savedPlaylists
                    }
                    _syncProgress.value = StreamingSyncProgress(
                        isSyncing = false,
                        songsCount = _allSongs.value.size,
                        stage = StreamingSyncStage.Complete
                    )
                    _hasLoadedLibrary.value = true
                    _isLoading.value = false
                    Log.d("StreamingMusicViewModel", "Loaded library instantly from disk cache: ${_allSongs.value.size} songs")
                    checkCachedCatalogInBackground()
                    return@launch
                } catch (e: Exception) {
                    Log.w("StreamingMusicViewModel", "Fast cache load failed, falling back to network sync", e)
                }
            }

            _hasLoadedLibrary.value = false
            var syncSuccess = false
            
            try {
                if (!checkAndSyncAuthentication()) {
                    switchToDownloadedMode()
                    return@launch
                }

                _syncProgress.value = StreamingSyncProgress(isSyncing = true, stage = StreamingSyncStage.Syncing)
                notificationManager.notifySyncStarted(serviceName)

                // 1. First fetch artists directly from provider so they are available immediately
                try {
                    repository.syncArtists()
                } catch (e: Exception) {
                    Log.e("StreamingMusicViewModel", "syncArtists failed", e)
                }

                // 2. Pull the provider catalog with live progress callbacks
                // Throttle notification updates to prevent system rate-limiting
                val notificationThrottle = SyncProgressThrottle()
                try {
                    repository.syncCatalog(limit = StreamingMusicRepository.MAX_LIBRARY_SONGS) { current, total, songCount ->
                        _syncProgress.value = StreamingSyncProgress(
                            isSyncing = true,
                            current = current,
                            total = total,
                            songsCount = songCount,
                            stage = StreamingSyncStage.Syncing
                        )
                        if (!notificationThrottle.tryAcquire()) return@syncCatalog
                        notificationManager.updateSyncProgress(
                            songCount = songCount,
                            albumCount = current,
                            artistCount = total,
                            current = current,
                            total = total
                        )
                    }
                } catch (e: Exception) {
                    Log.e("StreamingMusicViewModel", "syncCatalog failed", e)
                }

                val likedSongs = try { repository.getLikedSongs().first() } catch (e: Exception) { emptyList() }
                val followedArtists = try { repository.getFollowedArtists().first() } catch (e: Exception) { emptyList() }
                val downloadedSongs = try { repository.getDownloadedSongs().first() } catch (e: Exception) { emptyList() }
                
                var syncedPlaylists = emptyList<StreamingPlaylist>()
                try {
                    syncedPlaylists = repository.syncPlaylists()
                } catch (e: Exception) {
                    Log.e("StreamingMusicViewModel", "syncPlaylists failed", e)
                }

                val savedPlaylists = try {
                    repository.getPlaylists().first().filterIsInstance<StreamingPlaylist>()
                } catch (e: Exception) {
                    emptyList()
                }

                val savedAlbums = try { repository.getSavedAlbums().first() } catch (e: Exception) { emptyList() }
                val newReleases = try { repository.getNewReleases(limit = 100) } catch (e: Exception) { emptyList() }

                val catalogAlbums = if (savedAlbums.isNotEmpty()) {
                    savedAlbums
                } else {
                    newReleases
                }
                val catalogArtists = try {
                    repository.getArtists().first()
                        .filterIsInstance<StreamingArtist>()
                        .distinctBy { it.id }
                } catch (e: Exception) {
                    emptyList()
                }

                val hasExplicitLibraryData = likedSongs.isNotEmpty() ||
                    savedAlbums.isNotEmpty() ||
                    followedArtists.isNotEmpty() ||
                    downloadedSongs.isNotEmpty() ||
                    savedPlaylists.isNotEmpty()

                // Use provider-native methods instead of inefficient seeding/derivation
                val resolvedAlbums = catalogAlbums

                val resolvedArtists = if (followedArtists.isNotEmpty()) {
                    val catalogArtistsByName = catalogArtists.associateBy { it.name.lowercase() }
                    val separatorEnabled = appSettings.artistSeparatorEnabled.value
                    val separatorDelimiters = appSettings.artistSeparatorDelimiters.value.ifBlank { AppSettings.DEFAULT_ARTIST_SEPARATOR_DELIMITERS }
                    followedArtists
                        .flatMap { followedArtist ->
                            val splitNames = ArtistSeparator.splitArtistNames(
                                followedArtist.name,
                                delimiters = separatorDelimiters,
                                enabled = separatorEnabled
                            )
                            if (splitNames.isEmpty()) {
                                listOf(
                                    catalogArtistsByName[followedArtist.name.lowercase()]
                                        ?: catalogArtists.firstOrNull { it.id == followedArtist.id }
                                        ?: followedArtist
                                )
                            } else {
                                splitNames.map { name ->
                                    catalogArtistsByName[name.lowercase()]
                                        ?: catalogArtists.firstOrNull { it.id == repository.buildArtistId(followedArtist.sourceType.name, name) }
                                        ?: followedArtist.copy(
                                            id = repository.buildArtistId(followedArtist.sourceType.name, name),
                                            name = name,
                                            artworkUri = followedArtist.artworkUri
                                        )
                                }
                            }
                        }
                        .distinctBy { it.id }
                } else if (catalogArtists.isNotEmpty()) {
                    catalogArtists
                } else {
                    val directArtists = try {
                        repository.syncArtists()
                    } catch (_: Exception) {
                        emptyList()
                    }
                    if (directArtists.isNotEmpty()) {
                        directArtists
                    } else {
                        repository.searchArtists("")
                            .filterIsInstance<StreamingArtist>()
                            .distinctBy { it.id }
                    }
                }

                val resolvedPlaylists = when {
                    savedPlaylists.isNotEmpty() -> (savedPlaylists + syncedPlaylists).distinctBy { it.id }
                    syncedPlaylists.isNotEmpty() -> syncedPlaylists
                    else -> {
                        // Try featured playlists from the provider cache
                        val featuredPlaylists = repository.getFeaturedPlaylists(limit = 24)
                        if (featuredPlaylists.isNotEmpty()) {
                            featuredPlaylists
                        } else {
                            // Don't derive playlists in streaming context - show empty list instead
                            // Only show actual streaming provider playlists
                            emptyList()
                        }
                    }
                }

                _likedSongs.value = likedSongs
                _savedAlbums.value = resolvedAlbums
                _newReleases.value = newReleases
                _followedArtists.value = resolvedArtists
                _savedPlaylists.value = resolvedPlaylists
                val latestDownloadedSongs = try {
                    repository.getDownloadedSongs().first()
                } catch (_: Exception) {
                    _downloadedSongs.value
                }
                _downloadedSongs.value = latestDownloadedSongs
                _downloadedAlbums.value = deriveAlbumsFromSongs(latestDownloadedSongs, limit = 500)
                _downloadedArtists.value = deriveArtistsFromSongs(latestDownloadedSongs, limit = 500)

                val catalogSongs = try {
                    repository.getSongs().first().filterIsInstance<StreamingSong>()
                } catch (e: Exception) {
                    emptyList()
                }
                if (catalogSongs.isNotEmpty()) {
                    _allSongs.value = catalogSongs
                }

                if (_featuredPlaylists.value.isEmpty()) {
                    _featuredPlaylists.value = resolvedPlaylists
                }
                syncSuccess = true
            } catch (e: Exception) {
                Log.e("StreamingMusicViewModel", "loadLibrary failed", e)
                _error.value = "Failed to load library: ${e.message}"
                notificationManager.notifySyncFailed(e.message)
                val isNetworkDown = !NetworkUtils.isNetworkAvailable(getApplication())
                if (isNetworkDown) {
                    switchToDownloadedMode()
                    updateOnlineStatus(false)
                }
            } finally {
                val finalSongsCount = if (syncSuccess) {
                    _allSongs.value.size.takeIf { it > 0 } ?: _syncProgress.value.songsCount
                } else {
                    0
                }
                _syncProgress.value = StreamingSyncProgress(
                    isSyncing = false,
                    current = if (syncSuccess) _syncProgress.value.total else 0,
                    total = if (syncSuccess) _syncProgress.value.total else 0,
                    songsCount = finalSongsCount,
                    stage = if (syncSuccess) StreamingSyncStage.Complete else if (_error.value != null) StreamingSyncStage.Error else StreamingSyncStage.Idle
                )
                if (syncSuccess) {
                    notificationManager.notifySyncComplete(finalSongsCount, serviceName)
                } else {
                    notificationManager.cancelSyncNotification()
                }
                _hasLoadedLibrary.value = true
                _isLoading.value = false
            }
        }
    }
    
    /**
     * Search across the streaming service.
     */
    fun search(query: String) {
        _searchQuery.value = query
        searchJob?.cancel()

        if (query.isBlank()) {
            _searchResults.value = StreamingSearchResults()
            _isLoading.value = false
            return
        }

        val normalizedQuery = query.trim()
        val cacheKey = normalizedQuery.lowercase()
        val localResult = buildLocalSearchResult(normalizedQuery)
        val cachedResult = synchronized(searchCache) {
            searchCache[cacheKey]?.takeIf {
                System.currentTimeMillis() - it.timestampMs < SEARCH_CACHE_TTL_MS
            }?.result
        }

        // Never leave the screen empty while a slow network request is running. Exact cached
        // results win; otherwise the user's library/recently loaded catalog is filtered instantly.
        _searchResults.value = cachedResult ?: localResult
        if (cachedResult != null) {
            _isLoading.value = false
            return
        }

        searchJob = viewModelScope.launch {
            // Debounce typing and cancel the previous provider request. This prevents a
            // separate network search for every character the user enters.
            delay(SEARCH_DEBOUNCE_MS)
            _isLoading.value = true

            try {
                if (!checkAndSyncAuthentication()) {
                    _searchResults.value = StreamingSearchResults()
                    showToast("Connect to a streaming service first")
                    return@launch
                }
                
                // Check network and offline constraints
                if (!NetworkUtils.canStream(getApplication(), appSettings.allowCellularStreaming.value)) {
                    _searchResults.value = StreamingSearchResults()
                    showToast("Streaming not allowed on current network")
                    return@launch
                }
                
                if (appSettings.offlineMode.value) {
                    _searchResults.value = StreamingSearchResults()
                    showToast("Search not available in offline mode")
                    return@launch
                }

                val remoteResult = withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                    coroutineScope {
                        val songs = async(Dispatchers.IO) {
                            runCatching {
                                repository.searchSongs(normalizedQuery).filterIsInstance<StreamingSong>()
                            }.getOrDefault(emptyList())
                        }
                        val artists = async(Dispatchers.IO) {
                            runCatching {
                                repository.searchArtists(normalizedQuery).filterIsInstance<StreamingArtist>()
                            }.getOrDefault(emptyList())
                        }
                        val albums = async(Dispatchers.IO) {
                            runCatching {
                                repository.searchAlbums(normalizedQuery).filterIsInstance<StreamingAlbum>()
                            }.getOrDefault(emptyList())
                        }
                        val playlists = async(Dispatchers.IO) {
                            runCatching {
                                repository.searchPlaylists(normalizedQuery).filterIsInstance<StreamingPlaylist>()
                            }.getOrDefault(emptyList())
                        }
                        StreamingSearchResults(
                            songs = songs.await(),
                            albums = albums.await(),
                            artists = artists.await(),
                            playlists = playlists.await()
                        )
                    }
                }

                val merged = remoteResult?.mergeWith(localResult) ?: localResult

                if (_searchQuery.value.trim() == normalizedQuery) {
                    _searchResults.value = merged
                    synchronized(searchCache) {
                        searchCache[cacheKey] = CachedSearchResult(merged, System.currentTimeMillis())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast("Search failed: ${e.message}")
            } finally {
                if (_searchQuery.value.trim() == normalizedQuery) {
                    _isLoading.value = false
                }
            }
        }
    }

    /**
     * Play a streaming song.
     */

    suspend fun searchSongsDirectly(query: String): List<StreamingSong> = withContext(Dispatchers.IO) {
        val normalized = query.trim()
        if (normalized.isBlank()) return@withContext emptyList()
        val cached = synchronized(searchCache) {
            searchCache[normalized.lowercase()]?.takeIf {
                System.currentTimeMillis() - it.timestampMs < SEARCH_CACHE_TTL_MS
            }?.result?.songs
        }
        cached ?: withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
            runCatching {
                repository.searchSongs(normalized).filterIsInstance<StreamingSong>()
            }.getOrDefault(emptyList())
        }.orEmpty()
    }

    private fun buildLocalSearchResult(query: String): StreamingSearchResults {
        val needle = query.trim()
        if (needle.isBlank()) return StreamingSearchResults()

        val songs = (_downloadedSongs.value + _likedSongs.value + _allSongs.value +
            _recommendations.value + _queue.value)
            .asSequence()
            .distinctBy { it.id }
            .filter {
                it.title.contains(needle, ignoreCase = true) ||
                    it.artist.contains(needle, ignoreCase = true) ||
                    it.album.contains(needle, ignoreCase = true)
            }
            .take(60)
            .toList()
        val albums = (_downloadedAlbums.value + _savedAlbums.value)
            .asSequence()
            .distinctBy { it.id }
            .filter {
                it.title.contains(needle, ignoreCase = true) ||
                    it.artist.contains(needle, ignoreCase = true)
            }
            .take(40)
            .toList()
        val artists = (_downloadedArtists.value + _followedArtists.value)
            .asSequence()
            .distinctBy { it.id }
            .filter { it.name.contains(needle, ignoreCase = true) }
            .take(40)
            .toList()
        val playlists = _savedPlaylists.value
            .asSequence()
            .distinctBy { it.id }
            .filter {
                it.name.contains(needle, ignoreCase = true) ||
                    it.description.orEmpty().contains(needle, ignoreCase = true)
            }
            .take(40)
            .toList()
        return StreamingSearchResults(songs, albums, artists, playlists)
    }

    fun playSong(song: StreamingSong) {
        pendingStartPosition = null
        chromahub.rhythm.app.infrastructure.service.player.PlaybackStartSeekStore.clear()
        RhythmThemeEffectTrigger.onPlaybackAction(RhythmThemeGlitchAction.PLAY_TRACK)
        playSongInternal(song)
    }

    /**
     * Resolve provider-owned artist portraits for artists derived from the user's songs.
     * Song artwork remains a final offline fallback, but is never treated as the artist portrait
     * once the provider returns an exact artist match.
     */
    fun hydrateArtistProfiles(artistNames: List<String>, limit: Int = 30) {
        val known = _artistProfilesByName.value.keys
        val candidates = artistNames
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinctBy(String::lowercase)
            .filter { it.lowercase() !in known }
            .take(limit.coerceAtLeast(1))
            .filter { artistProfileLookups.add(it.lowercase()) }

        if (candidates.isEmpty()) return

        viewModelScope.launch {
            candidates.forEach { artistName ->
                val key = artistName.lowercase()
                try {
                    val matches = repository.searchArtists(artistName)
                        .filterIsInstance<StreamingArtist>()
                    val profile = matches.firstOrNull {
                        it.name.equals(artistName, ignoreCase = true) && !it.artworkUri.isNullOrBlank()
                    } ?: matches.firstOrNull { !it.artworkUri.isNullOrBlank() }

                    if (profile != null) {
                        _artistProfilesByName.value = _artistProfilesByName.value + (key to profile)
                    } else {
                        artistProfileLookups.remove(key)
                    }
                } catch (_: Exception) {
                    artistProfileLookups.remove(key)
                }
            }
        }
    }

    fun playSongAt(song: StreamingSong, positionMs: Long) {
        val safePositionMs = positionMs.coerceAtLeast(0L)
        pendingStartPosition = song.id to safePositionMs
        if (safePositionMs > 0L) {
            chromahub.rhythm.app.infrastructure.service.player.PlaybackStartSeekStore.set(
                mediaId = song.id,
                positionMs = safePositionMs
            )
        } else {
            chromahub.rhythm.app.infrastructure.service.player.PlaybackStartSeekStore.clear()
        }
        playSongInternal(song)
    }

    private fun interleaveSimilarAndPreferenceTracks(
        seed: StreamingSong,
        similar: List<StreamingSong>,
        candidates: List<StreamingSong>,
        limit: Int = 35
    ): List<StreamingSong> {
        fun isPhonkTrack(s: StreamingSong): Boolean {
            val t = "${s.title} ${s.album} ${s.genre.orEmpty()}".lowercase()
            return t.contains("phonk") || t.contains("montagem") || t.contains("brazilian funk") || t.contains("drift funk")
        }
        val seedIsPhonk = isPhonkTrack(seed)
        val likedIds = _likedSongs.value.map { it.id }.toSet()
        val downloadedIds = _downloadedSongs.value.map { it.id }.toSet()
        val recIds = _recommendations.value.map { it.id }.toSet()

        fun isEligible(s: StreamingSong): Boolean {
            if (s.id == seed.id || !s.isPlayable) return false
            if (appSettings.hasBlockedArtistInCredit(s.artist, s.artistNames)) return false
            if (!seedIsPhonk && isPhonkTrack(s)) return false
            if (chromahub.rhythm.app.util.RelatedTrackFilter.isDuplicateTitle(seed.title, s.title)) return false
            return true
        }

        val cleanSimilar = similar.filter(::isEligible).distinctBy { it.id }
        val similarIds = cleanSimilar.map { it.id }.toSet()

        val preferGenreFirst = appSettings.contextQueuePreference.value == "GENRE_FIRST"
        val scoredPreferences = candidates
            .asSequence()
            .filter { isEligible(it) && it.id !in similarIds }
            .distinctBy { it.id }
            .sortedByDescending { cand ->
                var score = 0
                val isSameArtist = chromahub.rhythm.app.util.ArtistCollaborationUtils.isEquivalentArtistName(cand.artist, seed.artist)
                val isSameGenre = !seed.genre.isNullOrBlank() && cand.genre.equals(seed.genre, ignoreCase = true)
                if (preferGenreFirst) {
                    if (isSameGenre) score += 8
                    if (isSameArtist) score += 3
                } else {
                    if (isSameArtist) score += 6
                    if (isSameGenre) score += 3
                }
                if (cand.id in likedIds) score += 4
                if (cand.id in downloadedIds) score += 2
                if (cand.id in recIds) score += 2
                score
            }
            .toList()

        val interleaved = ArrayList<StreamingSong>(limit)
        val seenIds = HashSet<String>()
        val seenTitles = HashSet<String>()
        seenIds.add(seed.id)
        val seedTitleKey = chromahub.rhythm.app.util.RelatedTrackFilter.normalizeBaseTitle(seed.title)
        if (seedTitleKey.isNotBlank()) seenTitles.add(seedTitleKey)
        var simIdx = 0
        var prefIdx = 0

        fun tryAddUnique(item: StreamingSong): Boolean {
            val titleKey = chromahub.rhythm.app.util.RelatedTrackFilter.normalizeBaseTitle(item.title)
            if (item.id in seenIds) return false
            if (titleKey.isNotBlank() && titleKey in seenTitles) return false
            seenIds.add(item.id)
            if (titleKey.isNotBlank()) seenTitles.add(titleKey)
            interleaved.add(item)
            return true
        }

        while (interleaved.size < limit && (simIdx < cleanSimilar.size || prefIdx < scoredPreferences.size)) {
            var addedSim = 0
            while (addedSim < 2 && simIdx < cleanSimilar.size && interleaved.size < limit) {
                if (tryAddUnique(cleanSimilar[simIdx++])) {
                    addedSim++
                }
            }
            while (prefIdx < scoredPreferences.size && interleaved.size < limit) {
                if (tryAddUnique(scoredPreferences[prefIdx++])) break
            }
        }
        return interleaved
    }

    private fun playSongInternal(song: StreamingSong) {
        val requestId = playRequestSequence.incrementAndGet()
        // Immediately start playback with the chosen song as head of queue
        val singleSongList = listOf(song)
        _queue.value = singleSongList
        playQueue(singleSongList, startIndex = 0, shuffle = false, pinStartIndex = false)

        try {
            chromahub.rhythm.app.util.BadgesManager.onSongPlayed(
                context = getApplication(),
                songTitle = song.title,
                artist = song.artist,
                genre = song.genre,
                isHighQuality = true
            )
        } catch (e: Exception) {
            Log.w("StreamingMusicVM", "Failed updating badges", e)
        }

        // Asynchronously build a personalized Up Next mix: similar vibe tracks interleaved with
        // user preference songs (excluding blocked artists & mismatched phonk), guarded against races.
        viewModelScope.launch {
            try {
                val similar = repository.getRelatedTracks(song.id, limit = 30)
                if (requestId != playRequestSequence.get()) return@launch

                val preferencePool = (_likedSongs.value + _recommendations.value + _downloadedSongs.value + _allSongs.value)
                    .distinctBy { it.id }
                val curatedMix = interleaveSimilarAndPreferenceTracks(
                    seed = song,
                    similar = similar,
                    candidates = preferencePool,
                    limit = 35
                )

                if (requestId == playRequestSequence.get() && curatedMix.isNotEmpty()) {
                    val currentHead = _queue.value.firstOrNull() ?: song
                    _queue.value = (listOf(currentHead) + curatedMix).distinctBy { it.id }
                    appendQueueHandler?.invoke(song.id, curatedMix)
                }
            } catch (e: Exception) {
                Log.w("StreamingMusicVM", "Failed to build smart Up Next queue for ${song.id}", e)
            }
        }
    }

    fun refreshAiCuratedFeed(forceRefresh: Boolean = false) {
        val apiKey = appSettings.geminiLyricsApiKey.value.trim()
        if (!appSettings.geminiLyricsEnabled.value || !appSettings.geminiFeedCuratorEnabled.value || apiKey.isEmpty()) {
            _aiCuratedFeed.value = null
            _aiCuratedSongs.value = emptyList()
            return
        }
        if (aiFeedJob?.isActive == true && !forceRefresh) return
        aiFeedJob?.cancel()
        aiFeedJob = viewModelScope.launch(Dispatchers.IO) {
            _isCuratingAiFeed.value = true
            try {
                val tasteSongs = (_likedSongs.value + _downloadedSongs.value + _allSongs.value + _recommendations.value)
                    .filterNot { appSettings.hasBlockedArtistInCredit(it.artist, it.artistNames) }
                    .distinctBy { it.id }
                val topArtists = tasteSongs
                    .flatMap { song ->
                        song.artistNames.ifEmpty { listOf(song.artist) }
                    }
                    .map(String::trim)
                    .filter { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }
                    .groupingBy { it }
                    .eachCount()
                    .entries
                    .sortedByDescending { it.value }
                    .take(10)
                    .map { it.key }
                val recentTracks = tasteSongs
                    .take(12)
                    .map { "${it.title} - ${it.artist}".trim() }
                val sectionTitles = _homeSections.value.map { it.title }.filter { it.isNotBlank() }

                val plan = chromahub.rhythm.app.infrastructure.network.VybeAiEngine.curatePersonalizedFeed(
                    context = getApplication(),
                    topArtists = topArtists,
                    recentTracks = recentTracks,
                    availableSectionTitles = sectionTitles,
                    apiKey = apiKey,
                    forceRefresh = forceRefresh
                ).getOrNull() ?: return@launch

                _aiCuratedFeed.value = plan
                val resolved = ArrayList<StreamingSong>()
                for (query in plan.queries.take(4)) {
                    val hits = runCatching { repository.searchSongs(query) }
                        .getOrDefault(emptyList())
                        .filterIsInstance<StreamingSong>()
                        .filterNot { appSettings.hasBlockedArtistInCredit(it.artist, it.artistNames) }
                        .take(5)
                    resolved.addAll(hits)
                }
                val fallback = tasteSongs.take(12)
                val distinctCurated = chromahub.rhythm.app.util.RelatedTrackFilter.filterDistinctRelated(
                    seedTitle = null,
                    candidates = resolved + fallback,
                    titleSelector = { it.title },
                    idSelector = { it.id }
                ).take(16)
                _aiCuratedSongs.value = distinctCurated
            } catch (e: Exception) {
                Log.w("StreamingMusicViewModel", "AI feed curation skipped: ${e.message}")
            } finally {
                _isCuratingAiFeed.value = false
            }
        }
    }

    /**
     * Play the current recommendation list.
     */
    fun playRecommendations(shuffle: Boolean = false) {
        playQueue(_recommendations.value, startIndex = 0, shuffle = shuffle)
    }

    /**
     * Play a specific queue and start index.
     */
    fun playQueue(queue: List<StreamingSong>, startIndex: Int = 0, shuffle: Boolean = false, pinStartIndex: Boolean = false) {
        val playableQueue = queue.filter { it.isPlayable }
        if (playableQueue.isEmpty()) {
            showToast("No playable tracks available")
            return
        }
        RhythmThemeEffectTrigger.onPlaybackAction(RhythmThemeGlitchAction.PLAY_TRACK)

        viewModelScope.launch {
            val safeStartIndex = startIndex.coerceIn(0, playableQueue.lastIndex)
            val selectedTargetSong = playableQueue[safeStartIndex]
            val isTargetPlayableOffline = isSongDownloaded(selectedTargetSong.id) ||
                chromahub.rhythm.app.infrastructure.service.player.AudioCacheManager
                    .hasAnyFullyCachedAudio(getApplication(), selectedTargetSong.id)

            val isOffline = !_isOnline.value || !NetworkUtils.isNetworkAvailable(getApplication()) || appSettings.offlineMode.value
            if (isOffline && !isTargetPlayableOffline) {
                showToast(if (appSettings.offlineMode.value) "Offline mode: Song is not downloaded" else "Device is offline: Song is not downloaded")
                return@launch
            }

            val normalizedServiceId = normalizeServiceId(appSettings.streamingService.value)
            val sessionMarkedConnected = serviceSessionRepository.isConnected(normalizedServiceId)
            val credentialsExist = providerRepository?.isServiceConnected(normalizedServiceId) ?: sessionMarkedConnected

            if (!credentialsExist && !isTargetPlayableOffline && _downloadedSongs.value.isEmpty()) {
                showToast("Connect to a streaming service first")
                return@launch
            }
            val shouldPinStart = pinStartIndex || (shuffle && safeStartIndex > 0)
            val queueToPlay = if (shuffle && playableQueue.size > 1) {
                if (shouldPinStart) {
                    val startSong = playableQueue[safeStartIndex]
                    val tail = playableQueue.toMutableList().apply {
                        removeAt(safeStartIndex)
                        shuffle()
                    }
                    listOf(startSong) + tail
                } else {
                    playableQueue.shuffled()
                }
            } else {
                playableQueue
            }

            val selectedIndex = if (shuffle && queueToPlay.size > 1) {
                0
            } else {
                safeStartIndex
            }

            val selectedSong = queueToPlay[selectedIndex]

            // Publish the selected track immediately. The shared player already uses a
            // ResolvingDataSource for streaming://track/<id>, so resolving here first only made
            // every tap wait on a duplicate provider request before the mini-player appeared.
            // Media3 now owns the loading/buffering state and resolves exactly when playback
            // needs the item.
            _queue.value = queueToPlay
            _currentSong.value = selectedSong
            _isPlaying.value = true

            if (pendingStartPosition?.first != selectedSong.id) {
                chromahub.rhythm.app.infrastructure.service.player.PlaybackStartSeekStore.clearIfNot(selectedSong.id)
            } else {
                pendingStartPosition = null
            }

            val handler = playbackHandler
            if (handler != null) {
                handler(queueToPlay, selectedIndex)
            } else {
                pendingPlayback = queueToPlay to selectedIndex
            }
            }
    }

    /**
     * Play an album.
     */
    fun playAlbum(album: StreamingAlbum) {
        viewModelScope.launch {
            val tracks = getAlbumSongs(album)
            if (tracks.isNotEmpty()) {
                playQueue(tracks, startIndex = 0, shuffle = false)
            }
        }
    }

    /**
     * Play a playlist.
     */
    fun playPlaylistById(playlistId: String) {
        viewModelScope.launch {
            val playlist = getPlaylistDetails(playlistId)
            val tracks = playlist?.getTracks().orEmpty()
            if (tracks.isNotEmpty()) {
                playQueue(tracks, startIndex = 0, shuffle = false)
            } else {
                showToast("Unable to load playlist tracks")
            }
        }
    }

    fun playPlaylist(playlist: StreamingPlaylist) {
        viewModelScope.launch {
            val tracks = playlist.getTracks()
            if (tracks.isNotEmpty()) {
                playQueue(tracks, startIndex = 0, shuffle = false)
            }
        }
    }

    /**
     * Resolve songs for an album with repository-first lookup and local fallback.
     */
    suspend fun getAlbumSongs(album: StreamingAlbum): List<StreamingSong> {
        // 1. If the album already contains tracks (derived from songs or downloaded), return immediately
        if (album.tracks.isNotEmpty()) {
            albumTrackCountCache[album.id] = album.tracks.size
            if (album.title.isNotBlank()) albumTrackCountCache[album.title.lowercase().trim()] = album.tracks.size
            return album.tracks
        }

        // 2. Check downloaded songs matching this album (by albumId or by title and artist)
        val downloadedMatches = _downloadedSongs.value.filter { song ->
            (song.albumId != null && song.albumId == album.id) ||
            (song.album.equals(album.title, ignoreCase = true) &&
                (album.artist.isBlank() || song.artist.equals(album.artist, ignoreCase = true)))
        }
        if (downloadedMatches.isNotEmpty()) {
            return downloadedMatches
        }

        // 3. Query repository
        try {
            val songs = repository.getAlbumSongs(album.id)
            if (songs.isNotEmpty()) {
                albumTrackCountCache[album.id] = songs.size
                if (album.title.isNotBlank()) albumTrackCountCache[album.title.lowercase().trim()] = songs.size
                return songs
            }
        } catch (e: Exception) {
            Log.w("StreamingMusicVM", "Failed to get album songs from repository for ${album.id}", e)
        }

        // 4. Fallback to all loaded songs in memory
        val memoryMatches = _allSongs.value.filter { song ->
            (song.albumId != null && song.albumId == album.id) ||
            (song.album.equals(album.title, ignoreCase = true) &&
                (album.artist.isBlank() || song.artist.equals(album.artist, ignoreCase = true)))
        }
        if (memoryMatches.isNotEmpty()) {
            return memoryMatches
        }

        return emptyList()
    }

    /**
     * Resolve top songs for an artist with repository-first lookup and local fallback.
     */
    suspend fun getArtistTopSongs(
        artistId: String,
        artistNameHint: String? = null,
        limit: Int = 40
    ): List<StreamingSong> {
        val safeLimit = limit.coerceAtLeast(1)
        val normalizedHint = artistNameHint?.trim().orEmpty()
        val cachedArtist = (_downloadedArtists.value + _followedArtists.value + _searchResults.value.artists)
            .distinctBy { it.id }
            .firstOrNull { it.id == artistId || (artistNameHint != null && it.name.equals(artistNameHint, ignoreCase = true)) }

        val embeddedTracks = cachedArtist
            ?.getTopTracks()
            .orEmpty()
            .filter { it.isPlayable }
            .distinctBy { it.id }
        // Check downloaded songs matching this artist
        val downloadedMatches = _downloadedSongs.value.filter { song ->
            when {
                normalizedHint.isNotBlank() -> songCreditsContain(song, normalizedHint)
                cachedArtist != null -> songCreditsContain(song, cachedArtist.name)
                else -> artistIdMatchesSongArtist(artistId = artistId, songArtist = song.artist)
            }
        }

        // If service is connected and online, fetch full artist catalog and merge with local matches
        if (serviceSessionRepository.isConnected(appSettings.streamingService.value) &&
            !_syncProgress.value.isSyncing &&
            _isOnline.value
        ) {
            try {
                val rawRepositoryTracks = repository.getArtistTopTracks(artistId, safeLimit)
                    .filter { it.isPlayable }
                    .distinctBy { it.id }
                val expected = normalizedHint.ifBlank { cachedArtist?.name.orEmpty() }
                val matchedTracks = if (expected.isBlank()) {
                    rawRepositoryTracks
                } else {
                    rawRepositoryTracks.filter { songCreditsContain(it, expected) }
                }
                val resolvedRepositoryTracks = matchedTracks.ifEmpty { rawRepositoryTracks }
                val combined = (downloadedMatches + embeddedTracks + resolvedRepositoryTracks)
                    .distinctBy { it.id }
                    .take(safeLimit)
                if (combined.isNotEmpty()) {
                    return combined
                }
            } catch (e: Exception) {
                Log.w("StreamingMusicVM", "getArtistTopTracks repository lookup failed for $artistId", e)
            }
        }

        if (embeddedTracks.isNotEmpty() || downloadedMatches.isNotEmpty()) {
            return (downloadedMatches + embeddedTracks)
                .distinctBy { it.id }
                .take(safeLimit)
        }

        // Fallback: match songs by artist name
        val allAvailableSongs = _likedSongs.value +
            _downloadedSongs.value +
            _allSongs.value +
            _recommendations.value +
            _searchResults.value.songs +
            _queue.value

        return allAvailableSongs
            .asSequence()
            .filter {
                when {
                    normalizedHint.isNotBlank() -> songCreditsContain(it, normalizedHint)
                    cachedArtist != null -> songCreditsContain(it, cachedArtist.name)
                    else -> artistIdMatchesSongArtist(artistId = artistId, songArtist = it.artist)
                }
            }
            .filter { it.isPlayable }
            .distinctBy { it.id }
            .take(safeLimit)
            .toList()
    }

    /**
     * Resolve albums for an artist with repository-first lookup and local fallback.
     */
    suspend fun getArtistAlbums(
        artistId: String,
        artistNameHint: String? = null
    ): List<StreamingAlbum> {
        val normalizedHint = artistNameHint?.trim().orEmpty()
        val downloadedArtistAlbums = _downloadedAlbums.value.filter {
            artistCreditContains(it.artist, normalizedHint)
        }

        // If connected and not syncing, try repository
        if (serviceSessionRepository.isConnected(appSettings.streamingService.value) && !_syncProgress.value.isSyncing) {
            try {
                val resolvedArtistId = if (normalizedHint.isNotBlank()) {
                    val serviceName = artistId.substringBefore("::", _currentService.value.name)
                    repository.buildArtistId(serviceName, normalizedHint)
                } else {
                    artistId
                }
                val repoAlbums = repository.getArtistAlbums(resolvedArtistId)
                if (repoAlbums.isNotEmpty()) {
                    return (downloadedArtistAlbums + repoAlbums).distinctBy { it.id }
                }
            } catch (e: Exception) {
                Log.w("StreamingMusicVM", "getArtistAlbums repository lookup failed for $artistId", e)
            }
        }

        if (downloadedArtistAlbums.isNotEmpty()) {
            return downloadedArtistAlbums
        }

        // Derive from matching downloaded or cached songs
        val matchingSongs = (_downloadedSongs.value + _allSongs.value).filter {
            songCreditsContain(it, normalizedHint)
        }
        if (matchingSongs.isNotEmpty()) {
            return deriveAlbumsFromSongs(matchingSongs, 100)
        }

        return emptyList()
    }

    /**
     * Fetch full artist info (including artwork) from the repository.
     * Returns null if the artist cannot be resolved.
     */
    suspend fun getArtistInfo(
        artistId: String,
        artistNameHint: String? = null
    ): StreamingArtist? {
        // Check memory caches first including downloaded artists
        val cached = (_downloadedArtists.value + _followedArtists.value + _searchResults.value.artists)
            .distinctBy { it.id }
            .firstOrNull { it.id == artistId || (artistNameHint != null && it.name.equals(artistNameHint, ignoreCase = true)) }
        if (cached?.artworkUri != null) return cached

        return try {
            val item = repository.getArtistById(artistId)
            item as? StreamingArtist
                ?: item?.let { artistItem ->
                    // Map generic ArtistItem -> StreamingArtist using name hint
                    val name = artistItem.name.ifBlank { artistNameHint ?: artistId }
                    StreamingArtist(
                        id = artistItem.id,
                        name = name,
                        artworkUri = artistItem.artworkUri ?: cached?.artworkUri,
                        songCount = if (artistItem.songCount > 0) artistItem.songCount else (cached?.songCount ?: 0),
                        albumCount = if (artistItem.albumCount > 0) artistItem.albumCount else (cached?.albumCount ?: 0),
                        sourceType = _currentService.value
                    )
                } ?: cached
        } catch (e: Exception) {
            cached
        }
    }

    /**
     * Toggle play/pause.
     */
    fun togglePlayPause() {
        _isPlaying.value = !_isPlaying.value
        RhythmThemeEffectTrigger.onPlaybackAction(RhythmThemeGlitchAction.PLAY_PAUSE)
        // TODO: Connect to MediaPlaybackService
    }

    /**
     * Skip to next song.
     */
    private var lastSkipTime = 0L
    private val SKIP_DEBOUNCE_MS = 400L

    fun skipToNext() {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastSkipTime < SKIP_DEBOUNCE_MS) return
        lastSkipTime = currentTime

        val currentIndex = _queue.value.indexOf(_currentSong.value)
        if (currentIndex >= 0 && currentIndex < _queue.value.size - 1) {
            RhythmThemeEffectTrigger.onPlaybackAction(RhythmThemeGlitchAction.SKIP_NEXT)
            playSong(_queue.value[currentIndex + 1])
        }
    }

    /**
     * Skip to previous song.
     */
    fun skipToPrevious() {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastSkipTime < SKIP_DEBOUNCE_MS) return
        lastSkipTime = currentTime

        val currentIndex = _queue.value.indexOf(_currentSong.value)
        if (currentIndex > 0) {
            RhythmThemeEffectTrigger.onPlaybackAction(RhythmThemeGlitchAction.SKIP_PREVIOUS)
            playSong(_queue.value[currentIndex - 1])
        }
    }

    /**
     * Seek to a position.
     */
    fun seekTo(progress: Float) {
        _progress.value = progress
        seekProgressHandler?.invoke(progress)
    }

    fun seekTo(positionMs: Long, autoPlayIfPaused: Boolean = false) {
        seekPositionHandler?.invoke(positionMs)
        if (autoPlayIfPaused && _isPlaying.value != true) {
            togglePlayPause()
        }
    }

    /**
     * Like/save a song.
     */
    fun likeSong(song: StreamingSong) {
        val current = _likedSongs.value
        if (current.none { it.id == song.id }) {
            _likedSongs.value = current + song
        }
        viewModelScope.launch {
            try {
                repository.likeSong(song.id)
                _likedSongs.value = repository.getLikedSongs().first()
                notificationManager.notifyLikeSong(getSourceTypeName(_currentService.value))
            } catch (e: Exception) {
                _likedSongs.value = current
                showToast("Failed to save song: ${e.message}")
            }
        }
    }

    /**
     * Unlike/unsave a song.
     */
    fun unlikeSong(song: StreamingSong) {
        val current = _likedSongs.value
        _likedSongs.value = current.filter { it.id != song.id }
        viewModelScope.launch {
            try {
                repository.unlikeSong(song.id)
                _likedSongs.value = repository.getLikedSongs().first()
                notificationManager.notifyUnlikeSong(getSourceTypeName(_currentService.value))
            } catch (e: Exception) {
                _likedSongs.value = current
                showToast("Failed to remove song: ${e.message}")
            }
        }
    }

    /**
     * Like a song by its ID. Looks up the song from known library content.
     */
    fun likeSongById(songId: String) {
        viewModelScope.launch {
            try {
                repository.likeSong(songId)
                _likedSongs.value = repository.getLikedSongs().first()
                notificationManager.notifyLikeSong(getSourceTypeName(_currentService.value))
            } catch (e: Exception) {
                showToast("Failed to save song: ${e.message}")
            }
        }
    }

    fun updatePlaylistArtwork(
        playlistId: String,
        newUri: Uri?,
        onComplete: (Uri?) -> Unit = {}
    ) {
        viewModelScope.launch {
            val savedUri = withContext(Dispatchers.IO) {
                try {
                    val fileName = "stream_${playlistId}.jpg".replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    val imageDir = java.io.File(getApplication<Application>().filesDir, "playlist_images").apply {
                        if (!exists()) mkdirs()
                    }
                    val targetFile = java.io.File(imageDir, fileName)
                    if (newUri == null) {
                        if (targetFile.exists()) targetFile.delete()
                        appSettings.setCustomPlaylistArtwork(playlistId, null)
                        null
                    } else {
                        getApplication<Application>().contentResolver.openInputStream(newUri)?.use { input ->
                            targetFile.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        if (targetFile.exists() && targetFile.length() > 0L) {
                            val persistedUri = Uri.fromFile(targetFile)
                                .buildUpon()
                                .appendQueryParameter("t", System.currentTimeMillis().toString())
                                .build()
                            appSettings.setCustomPlaylistArtwork(playlistId, persistedUri.toString())
                            persistedUri
                        } else {
                            null
                        }
                    }
                } catch (e: Exception) {
                    Log.e("StreamingMusicViewModel", "Failed to save playlist artwork for $playlistId", e)
                    null
                }
            }
            onComplete(savedUri)
        }
    }

    /**
     * Download a song for offline playback.
     */
    fun downloadSong(song: StreamingSong) {
        if (!_isOnline.value || !NetworkUtils.isNetworkAvailable(getApplication()) || appSettings.offlineMode.value) {
            showToast("Cannot download while offline")
            return
        }
        viewModelScope.launch {
            if (_downloadingSongIds.value.contains(song.id)) return@launch
            vmDownloadingSongIds.value = vmDownloadingSongIds.value + song.id
            _downloadingSongIds.value = vmDownloadingSongIds.value + _downloadProgressById.value.keys
            showToast("Downloading ${song.title}...")
            try {
                val success = repository.downloadSong(song)
                if (success) {
                    val downloaded = repository.getDownloadedSongs().first()
                    _downloadedSongs.value = downloaded
                    _downloadedAlbums.value = deriveAlbumsFromSongs(downloaded, limit = 500)
                    _downloadedArtists.value = deriveArtistsFromSongs(downloaded, limit = 500)
                    showToast("Downloaded ${song.title}")
                    if (!_isAuthenticated.value || appSettings.offlineMode.value || !NetworkUtils.isNetworkAvailable(getApplication())) {
                        switchToDownloadedMode()
                    }
                } else {
                    val reason = repository.getLastDownloadError(song.id)
                    val msg = if (!reason.isNullOrBlank()) {
                        "Failed to download ${song.title}: $reason"
                    } else {
                        "Failed to download ${song.title}"
                    }
                    showToast(msg)
                }
            } catch (e: Exception) {
                showToast("Download failed: ${e.message ?: "Server error"}")
            } finally {
                vmDownloadingSongIds.value = vmDownloadingSongIds.value - song.id
                _downloadingSongIds.value = vmDownloadingSongIds.value + _downloadProgressById.value.keys
            }
        }
    }

    /**
     * Download a song by ID for offline playback.
     */
    fun downloadSongById(songId: String) {
        if (!_isOnline.value || !NetworkUtils.isNetworkAvailable(getApplication()) || appSettings.offlineMode.value) {
            showToast("Cannot download while offline")
            return
        }
        val song = _allSongs.value.firstOrNull { it.id == songId }
            ?: _likedSongs.value.firstOrNull { it.id == songId }
            ?: _recommendations.value.firstOrNull { it.id == songId }
            ?: _queue.value.firstOrNull { it.id == songId }
        if (song != null) {
            downloadSong(song)
        } else {
            viewModelScope.launch {
                if (_downloadingSongIds.value.contains(songId)) return@launch
                vmDownloadingSongIds.value = vmDownloadingSongIds.value + songId
                _downloadingSongIds.value = vmDownloadingSongIds.value + _downloadProgressById.value.keys
                showToast("Downloading track...")
                try {
                    val success = repository.downloadSong(songId)
                    if (success) {
                        val downloaded = repository.getDownloadedSongs().first()
                        _downloadedSongs.value = downloaded
                        _downloadedAlbums.value = deriveAlbumsFromSongs(downloaded, limit = 500)
                        _downloadedArtists.value = deriveArtistsFromSongs(downloaded, limit = 500)
                        showToast("Track downloaded")
                        if (!_isAuthenticated.value || appSettings.offlineMode.value || !NetworkUtils.isNetworkAvailable(getApplication())) {
                            switchToDownloadedMode()
                        }
                    } else {
                        val reason = repository.getLastDownloadError(songId)
                        val msg = if (!reason.isNullOrBlank()) {
                            "Failed to download track: $reason"
                        } else {
                            "Failed to download track"
                        }
                        showToast(msg)
                    }
                } catch (e: Exception) {
                    showToast("Download failed: ${e.message ?: "Server error"}")
                } finally {
                    vmDownloadingSongIds.value = vmDownloadingSongIds.value - songId
                    _downloadingSongIds.value = vmDownloadingSongIds.value + _downloadProgressById.value.keys
                }
            }
        }
    }

    private suspend fun computeDownloadedFileSizes(songs: List<StreamingSong>): Map<String, Long> =
        withContext(Dispatchers.IO) {
            if (songs.isEmpty()) return@withContext emptyMap()
            val result = LinkedHashMap<String, Long>(songs.size)
            for (song in songs) {
                val url = song.streamingUrl ?: continue
                val path = when {
                    url.startsWith("file:", ignoreCase = true) -> runCatching { android.net.Uri.parse(url).path }.getOrNull()
                    url.startsWith("/") -> url
                    else -> null
                } ?: continue
                val size = runCatching {
                    val file = java.io.File(path)
                    if (file.isFile && file.length() > 0L) file.length() else 0L
                }.getOrDefault(0L)
                if (size > 0L) {
                    result[song.id] = size
                }
            }
            result
        }

    /**
     * Remove a downloaded song.
     */
    fun removeDownload(songId: String) {
        removeDownloads(listOf(songId))
    }

    /**
     * Remove one or more downloaded songs in a single refresh pass.
     */
    fun removeDownloads(songIds: Collection<String>) {
        val uniqueIds = songIds.distinct().filter { it.isNotBlank() }
        if (uniqueIds.isEmpty()) return
        viewModelScope.launch {
            try {
                var removedCount = 0
                for (id in uniqueIds) {
                    if (repository.removeDownload(id)) {
                        removedCount++
                    }
                }
                if (removedCount > 0) {
                    val downloaded = repository.getDownloadedSongs().first()
                    _downloadedSongs.value = downloaded
                    _downloadedAlbums.value = deriveAlbumsFromSongs(downloaded, limit = 500)
                    _downloadedArtists.value = deriveArtistsFromSongs(downloaded, limit = 500)
                    _downloadedSongSizesById.value = computeDownloadedFileSizes(downloaded)
                    showToast(
                        if (removedCount == 1) "Download removed"
                        else "Removed $removedCount downloads"
                    )
                    if (!_isAuthenticated.value || appSettings.offlineMode.value || !NetworkUtils.isNetworkAvailable(getApplication())) {
                        switchToDownloadedMode()
                    }
                } else {
                    showToast("Failed to remove download")
                }
            } catch (e: Exception) {
                showToast("Failed to remove download: ${e.message}")
            }
        }
    }

    /**
     * Download multiple songs for offline playback (batch).
     */
    fun downloadSongs(songs: List<StreamingSong>) {
        if (!_isOnline.value || !NetworkUtils.isNetworkAvailable(getApplication()) || appSettings.offlineMode.value) {
            showToast("Cannot download while offline")
            return
        }
        val pending = songs.filter { !isSongDownloaded(it.id) && !_downloadingSongIds.value.contains(it.id) }
        if (pending.isEmpty()) return
        showToast("Downloading ${pending.size} tracks...")
        viewModelScope.launch {
            val semaphore = kotlinx.coroutines.sync.Semaphore(3)
            pending.forEach { song ->
                launch {
                    semaphore.acquire()
                    try {
                        downloadSong(song)
                    } finally {
                        semaphore.release()
                    }
                }
            }
        }
    }

    /**
     * Check if a song is downloaded locally.
     */
    fun isSongDownloaded(songId: String): Boolean {
        return _downloadedSongs.value.any { it.id == songId }
    }

    /**
     * Check if a song is currently downloading.
     */
    fun isSongDownloading(songId: String): Boolean {
        return _downloadingSongIds.value.contains(songId)
    }

    /**
     * Create a new playlist.
     */
    fun createPlaylist(name: String, songsToAdd: List<StreamingSong> = emptyList(), onCreated: ((StreamingPlaylist) -> Unit)? = null) {
        viewModelScope.launch {
            try {
                val newPlaylist = repository.createPlaylist(name)
                if (newPlaylist != null) {
                    if (songsToAdd.isNotEmpty()) {
                        repository.rememberSongs(songsToAdd)
                        repository.addSongsToPlaylist(newPlaylist.id, songsToAdd.map { it.id })
                    }
                    val playlistsList = repository.getPlaylists().first().filterIsInstance<StreamingPlaylist>()
                    _savedPlaylists.value = playlistsList
                    notificationManager.notifyPlaylistCreated(name, getSourceTypeName(_currentService.value))
                    
                    val updatedPlaylist = playlistsList.firstOrNull { it.id == newPlaylist.id } ?: newPlaylist
                    onCreated?.invoke(updatedPlaylist)
                } else {
                    showToast("Failed to create playlist: received null playlist from repository")
                }
            } catch (e: Exception) {
                showToast("Failed to create playlist: ${e.message}")
            }
        }
    }

    fun importCustomPlaylist(
        name: String,
        ownerName: String? = null,
        artworkUri: String? = null,
        tracks: List<StreamingSong> = emptyList(),
        onCreated: ((StreamingPlaylist?) -> Unit)? = null
    ) {
        viewModelScope.launch {
            try {
                val created = repository.importCustomPlaylist(
                    name = name,
                    ownerName = ownerName,
                    artworkUri = artworkUri,
                    tracks = tracks
                )
                if (created != null) {
                    val playlistsList = repository.getPlaylists().first().filterIsInstance<StreamingPlaylist>()
                    _savedPlaylists.value = playlistsList
                    onCreated?.invoke(created)
                } else {
                    onCreated?.invoke(null)
                }
            } catch (e: Exception) {
                showToast("Failed to import playlist: ${e.message}")
                onCreated?.invoke(null)
            }
        }
    }

    fun isArtistBlocked(artistName: String): Boolean = appSettings.isArtistBlocked(artistName)

    fun toggleArtistBlocked(artistName: String): Boolean {
        val wasBlocked = appSettings.isArtistBlocked(artistName)
        if (wasBlocked) {
            appSettings.unblockArtist(artistName)
        } else {
            appSettings.blockArtist(artistName)
            _recommendations.value = _recommendations.value.filterNot {
                appSettings.hasBlockedArtistInCredit(it.artist, it.artistNames)
            }
            _allSongs.value = _allSongs.value.filterNot {
                appSettings.hasBlockedArtistInCredit(it.artist, it.artistNames)
            }
            _newReleases.value = _newReleases.value.filterNot {
                appSettings.isArtistBlocked(it.artist)
            }
            _homeSections.value = _homeSections.value.map { sec ->
                sec.copy(
                    songs = sec.songs.filterNot { appSettings.hasBlockedArtistInCredit(it.artist, it.artistNames) },
                    albums = sec.albums.filterNot { appSettings.isArtistBlocked(it.artist) },
                    artists = sec.artists.filterNot { appSettings.isArtistBlocked(it.name) }
                )
            }
        }
        return !wasBlocked
    }

    /**
     * Rename a playlist on the streaming service.
     */
    fun renamePlaylist(playlist: StreamingPlaylist, newName: String) {
        if (newName.isBlank() || playlist.name == newName) return

        viewModelScope.launch {
            try {
                val success = repository.renamePlaylist(playlist.id, newName)
                if (success) {
                    _savedPlaylists.value = repository.getPlaylists().first().filterIsInstance<StreamingPlaylist>()
                    notificationManager.notifyPlaylistUpdated(newName, getSourceTypeName(_currentService.value))
                } else {
                    showToast("Failed to rename playlist")
                }
            } catch (e: Exception) {
                showToast("Failed to rename playlist: ${e.message}")
            }
        }
    }

    /**
     * Add a song to a playlist.
     */
    fun addSongToPlaylist(playlistId: String, song: StreamingSong, onComplete: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch {
            try {
                repository.rememberSongs(listOf(song))
                val success = repository.addSongsToPlaylist(playlistId, listOf(song.id))
                if (success) {
                    _savedPlaylists.value = repository.getPlaylists().first().filterIsInstance<StreamingPlaylist>()
                    showToast("Added \"${song.title}\" to playlist")
                } else {
                    showToast("Could not add song to playlist")
                }
                onComplete?.invoke(success)
            } catch (e: Exception) {
                showToast("Failed to add song to playlist: ${e.message}")
                onComplete?.invoke(false)
            }
        }
    }

    /**
     * Add multiple songs to a playlist.
     */
    fun addSongsToPlaylist(
        playlistId: String,
        songs: List<StreamingSong>,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        if (songs.isEmpty()) return

        viewModelScope.launch {
            try {
                repository.rememberSongs(songs)
                val success = repository.addSongsToPlaylist(playlistId, songs.map { it.id })
                if (success) {
                    _savedPlaylists.value = repository.getPlaylists().first().filterIsInstance<StreamingPlaylist>()
                    val label = if (songs.size == 1) "\"${songs.first().title}\"" else "${songs.size} songs"
                    showToast("Added $label to playlist")
                } else {
                    showToast("Could not add songs to playlist")
                }
                onComplete?.invoke(success)
            } catch (e: Exception) {
                showToast("Failed to add songs to playlist: ${e.message}")
                onComplete?.invoke(false)
            }
        }
    }

    fun resolveStreamingSongFromLocal(song: chromahub.rhythm.app.shared.data.model.Song): StreamingSong {
        val pool = _likedSongs.value +
            _recommendations.value +
            _allSongs.value +
            _topCharts.value +
            _downloadedSongs.value +
            _homeSections.value.flatMap { it.songs }
        pool.firstOrNull { it.id == song.id }?.let { return it }

        val rawId = song.id
        val sourceType = when {
            rawId.startsWith("YOUTUBE_MUSIC::", ignoreCase = true) -> chromahub.rhythm.app.core.domain.model.SourceType.YOUTUBE_MUSIC
            rawId.startsWith("JIOSAAVN::", ignoreCase = true) -> chromahub.rhythm.app.core.domain.model.SourceType.JIOSAAVN
            rawId.startsWith("SUBSONIC::", ignoreCase = true) -> chromahub.rhythm.app.core.domain.model.SourceType.SUBSONIC
            rawId.startsWith("JELLYFIN::", ignoreCase = true) -> chromahub.rhythm.app.core.domain.model.SourceType.JELLYFIN
            else -> _currentService.value
        }
        val rawUri = song.uri.toString()
        return StreamingSong(
            id = rawId,
            title = song.title,
            artist = song.artist,
            album = song.album,
            duration = song.duration,
            artworkUri = song.artworkUri?.toString(),
            sourceType = sourceType,
            streamingUrl = rawUri.takeUnless { it.startsWith("streaming://", ignoreCase = true) },
            previewUrl = null,
            albumId = song.albumId.takeIf { it.isNotBlank() },
            albumArtist = song.albumArtist,
            trackNumber = song.trackNumber.takeIf { it > 0 },
            year = song.year.takeIf { it > 0 },
            genre = song.genre,
            bitrate = song.bitrate,
            sampleRate = song.sampleRate,
            channels = song.channels,
            codec = song.codec,
            artistNames = song.artistNames
        )
    }

    fun getListenedSongsPoolForPicker(): List<StreamingSong> {
        val merged = (
            _likedSongs.value +
                _recommendations.value +
                _homeSections.value.flatMap { it.songs } +
                _allSongs.value +
                _topCharts.value +
                _downloadedSongs.value
            )
            .distinctBy { it.id }
        return merged.shuffled()
    }

    suspend fun getSimilarSongsForPlaylist(
        seedSongs: List<StreamingSong>,
        existingSongIds: Set<String>,
        limit: Int = 10
    ): List<StreamingSong> {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            val activeSeeds = (seedSongs.reversed() + _likedSongs.value + _recommendations.value)
                .distinctBy { it.id }
                .take(2)
            val related = mutableListOf<StreamingSong>()
            for (seed in activeSeeds) {
                runCatching { repository.getRelatedTracks(seed.id, limit = 15) }
                    .onSuccess { related.addAll(it) }
            }
            val seedArtistNames = seedSongs.flatMap { song ->
                song.artistNames.ifEmpty { listOf(song.artist) }
            }.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
            val seedGenres = seedSongs.mapNotNull { it.genre?.trim()?.lowercase() }
                .filter { it.isNotBlank() }.toSet()
            val relatedIds = related.map { it.id }.toSet()
            val likedIds = _likedSongs.value.map { it.id }.toSet()
            val existingTitles = seedSongs
                .map { chromahub.rhythm.app.util.RelatedTrackFilter.normalizeBaseTitle(it.title) }
                .filter { it.isNotBlank() }
                .toSet()

            val pool = (related + _recommendations.value + _likedSongs.value + _topCharts.value + _downloadedSongs.value + _allSongs.value)
                .filter { song ->
                    song.isPlayable &&
                        song.id !in existingSongIds &&
                        !appSettings.hasBlockedArtistInCredit(song.artist, song.artistNames)
                }
                .distinctBy { it.id }

            val scored = pool.sortedByDescending { song ->
                var score = 0
                if (song.id in relatedIds) score += 10
                val songArtists = song.artistNames.ifEmpty { listOf(song.artist) }
                    .map { it.trim().lowercase() }
                if (songArtists.any { it in seedArtistNames }) score += 5
                val songGenre = song.genre?.trim()?.lowercase()
                if (!songGenre.isNullOrBlank() && songGenre in seedGenres) score += 4
                if (song.id in likedIds) score += 3
                score
            }

            val result = ArrayList<StreamingSong>(limit)
            val seenTitles = HashSet(existingTitles)
            for (candidate in scored) {
                if (result.size >= limit) break
                val titleKey = chromahub.rhythm.app.util.RelatedTrackFilter.normalizeBaseTitle(candidate.title)
                if (titleKey.isNotBlank() && titleKey in seenTitles) continue
                if (titleKey.isNotBlank()) seenTitles.add(titleKey)
                result.add(candidate)
            }
            result
        }
    }

    /**
     * Remove a song from a playlist.
     */
    fun removeSongFromPlaylist(playlistId: String, songId: String) {
        viewModelScope.launch {
            try {
                repository.removeSongsFromPlaylist(playlistId, listOf(songId))
                _savedPlaylists.value = repository.getPlaylists().first().filterIsInstance<StreamingPlaylist>()
            } catch (e: Exception) {
                showToast("Failed to remove song from playlist: ${e.message}")
            }
        }
    }

    /**
     * Unfollow/delete a playlist.
     */
    fun unfollowPlaylist(playlist: StreamingPlaylist) {
        deletePlaylist(playlist)
    }

    /**
     * Delete a playlist on the streaming service.
     */
    fun deletePlaylist(playlist: StreamingPlaylist, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            try {
                val success = repository.deletePlaylist(playlist.id)
                if (success) {
                    _savedPlaylists.value = repository.getPlaylists().first().filterIsInstance<StreamingPlaylist>()
                    notificationManager.notifyPlaylistDeleted(playlist.name, getSourceTypeName(_currentService.value))
                } else {
                    showToast("Failed to remove playlist")
                }
                onComplete(success)
            } catch (e: Exception) {
                showToast("Failed to remove playlist: ${e.message}")
                onComplete(false)
            }
        }
    }

    /**
     * Follow an artist.
     */
    fun followArtist(artist: StreamingArtist) {
        viewModelScope.launch {
            if (artist.id in _artistFollowRequests.value) return@launch
            _artistFollowRequests.value += artist.id
            try {
                val success = repository.followArtist(artist.id)
                if (success) {
                    _followedArtists.value = repository.getFollowedArtists().first()
                } else {
                    showToast("Could not follow ${artist.name}. Sign in or check the provider connection.")
                }
            } catch (e: Exception) {
                showToast("Failed to follow artist: ${e.message}")
            } finally {
                _artistFollowRequests.value -= artist.id
            }
        }
    }

    /** Loads a lightweight home/browse playlist card together with its provider tracks. */
    suspend fun getPlaylistDetails(playlistId: String): StreamingPlaylist? =
        repository.getPlaylistById(playlistId) as? StreamingPlaylist

    fun unfollowArtist(artist: StreamingArtist) {
        viewModelScope.launch {
            if (artist.id in _artistFollowRequests.value) return@launch
            _artistFollowRequests.value += artist.id
            try {
                val success = repository.unfollowArtist(artist.id)
                if (success) {
                    _followedArtists.value = repository.getFollowedArtists().first()
                } else {
                    showToast("Could not unfollow ${artist.name}. Check the provider connection.")
                }
            } catch (e: Exception) {
                showToast("Failed to unfollow artist: ${e.message}")
            } finally {
                _artistFollowRequests.value -= artist.id
            }
        }
    }

    /**
     * Save an album.
     */
    fun saveAlbum(album: StreamingAlbum) {
        // Album logic intentionally disabled for streaming mode cleanup.
    }
    
    /**
     * Set streaming quality.
     */
    fun setStreamingQuality(quality: StreamingQuality) {
        viewModelScope.launch {
            _streamingConfig.value = _streamingConfig.value.copy(streamingQuality = quality)
            appSettings.setStreamingQuality(quality.name)
            refreshCurrentSession()
            refreshCurrentPlaybackQueue()
        }
    }

    /** Re-resolve the current track from the highest-priority provider and discard its old bytes. */
    fun forceRefreshCurrentAudioSource() {
        val context = getApplication<Application>()
        context.startService(
            Intent(context, chromahub.rhythm.app.infrastructure.service.MediaPlaybackService::class.java).apply {
                action = chromahub.rhythm.app.infrastructure.service.MediaPlaybackService.ACTION_FORCE_REFRESH_STREAM
            }
        )
    }

    suspend fun testQobuzConnection(
        appId: String,
        appSecret: String,
        userAuthToken: String
    ): Result<String> = repository.testQobuzConnection(appId, appSecret, userAuthToken)

    fun setDataSaverEnabled(enabled: Boolean) {
        appSettings.setDataSaverEnabled(enabled)
        // Re-resolve the active queue so enabling Data Saver immediately drops network bitrate,
        // and disabling it immediately restores the user's selected quality.
        refreshCurrentPlaybackQueue()
    }

    private fun refreshCurrentPlaybackQueue() {
        viewModelScope.launch {
            val currentQueue = _queue.value
            if (currentQueue.isEmpty()) {
                return@launch
            }

            if (!checkAndSyncAuthentication()) {
                return@launch
            }

            // Preserve current playback position and playing state so we can re-seek
            val savedProgress = _progress.value
            val savedDuration = _duration.value
            val savedPositionMs = if (savedDuration > 0L) {
                (savedProgress.coerceIn(0f, 1f) * savedDuration).toLong()
            } else {
                0L
            }
            val wasPlaying = _isPlaying.value

            val refreshedQueue = currentQueue.map { song ->
                val resolvedUrl = repository.getStreamingUrl(song.id)
                    ?: song.streamingUrl
                    ?: song.previewUrl

                if (resolvedUrl.isNullOrBlank()) {
                    song
                } else {
                    song.copy(streamingUrl = resolvedUrl)
                }
            }

            val currentSongId = _currentSong.value?.id
            val currentIndex = refreshedQueue.indexOfFirst { it.id == currentSongId }
                .takeIf { it >= 0 }
                ?: 0

            _queue.value = refreshedQueue
            _currentSong.value = refreshedQueue[currentIndex]

            // Tell the playback handler to re-prepare the queue at the same index
            playbackHandler?.invoke(refreshedQueue, currentIndex)

            // Attempt to restore playback position immediately after re-preparing
            // The handler should be ready to accept a seek command; call the seek handler
            // which wiring normally forwards into the active player controller.
            if (savedPositionMs > 0L) {
                delay(350L)
                seekPositionHandler?.invoke(savedPositionMs)
            }

            // If playback was active before the change, ensure playing state is preserved
            if (wasPlaying) {
                _isPlaying.value = true
            }
        }
    }
    
    /**
     * Clear all loaded content.
     */
    private fun clearContent() {
        _homeSections.value = emptyList()
        _exploreBundle.value = null
        _recommendations.value = emptyList()
        _newReleases.value = emptyList()
        _featuredPlaylists.value = emptyList()
        _browseCategories.value = emptyList()
        _topCharts.value = emptyList()
        _likedSongs.value = emptyList()
        _savedAlbums.value = emptyList()
        _followedArtists.value = emptyList()
        _savedPlaylists.value = emptyList()
        _queue.value = emptyList()
        _currentSong.value = null
    }
    
    /**
     * Clear the currently playing song state.
     */
    fun clearCurrentSong() {
        _currentSong.value = null
    }

    /**
     * Clear error state.
     */
    fun clearError() {
        _error.value = null
    }

    fun deriveAlbumsFromSongs(
        songs: List<StreamingSong>,
        limit: Int
    ): List<StreamingAlbum> {
        if (songs.isEmpty()) {
            return emptyList()
        }

        return songs
            .filter { it.album.isNotBlank() }
            .groupBy { song ->
                // Prefer provider album ID (albumId) for dedup; fall back to title/artist key
                song.albumId?.takeIf { it.isNotBlank() }
                    ?: "derived:${song.sourceType.name}:album:${song.artist.lowercase()}:${song.album.lowercase()}"
            }
            .values
            .sortedByDescending { albumSongs -> albumSongs.size }
            .take(limit.coerceAtLeast(1))
            .map { albumSongs ->
                val firstSong = albumSongs.first()
                val providerId = firstSong.albumId?.takeIf { it.isNotBlank() }
                val derivedKey = "derived:${firstSong.sourceType.name}:album:${firstSong.artist.lowercase()}:${firstSong.album.lowercase()}"
                val albumArt = albumSongs.firstOrNull { it.artworkUri?.startsWith("file:") == true }?.artworkUri
                    ?: albumSongs.firstNotNullOfOrNull { it.artworkUri }
                StreamingAlbum(
                    id = providerId ?: derivedKey,
                    title = firstSong.album,
                    artist = firstSong.artist,
                    artworkUri = albumArt,
                    songCount = albumSongs.size,
                    year = firstSong.releaseDate?.take(4)?.toIntOrNull(),
                    sourceType = firstSong.sourceType,
                    tracks = albumSongs
                )
            }
    }

    fun deriveArtistsFromSongs(
        songs: List<StreamingSong>,
        limit: Int
    ): List<StreamingArtist> {
        if (songs.isEmpty()) {
            return emptyList()
        }

        val separatorEnabled = appSettings.artistSeparatorEnabled.value
        val separatorDelimiters = appSettings.artistSeparatorDelimiters.value.ifBlank { AppSettings.DEFAULT_ARTIST_SEPARATOR_DELIMITERS }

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
            .take(limit.coerceAtLeast(1))
            .map { artistSongs ->
                val firstSong = artistSongs.first().first
                val artistName = artistSongs.first().second
                val artistTracks = artistSongs.map { it.first }
                val artistAlbums = deriveAlbumsFromSongs(artistTracks, limit = 8)
                val artistArt = artistTracks.firstOrNull { it.artworkUri?.startsWith("file:") == true }?.artworkUri
                    ?: artistTracks.firstNotNullOfOrNull { it.artworkUri }
                    ?: artistAlbums.firstNotNullOfOrNull { it.artworkUri }
                StreamingArtist(
                    id = "derived:${firstSong.sourceType.name}:artist:${artistName.lowercase()}",
                    name = artistName,
                    artworkUri = artistArt,
                    songCount = artistTracks.size,
                    albumCount = artistAlbums.size,
                    sourceType = firstSong.sourceType,
                    topTracks = artistTracks.take(20),
                    albums = artistAlbums
                )
            }
    }

    suspend fun checkAndSyncAuthentication(
        serviceId: String = appSettings.streamingService.value,
        retries: Int = AUTH_PING_RETRIES,
        forceCheck: Boolean = false
    ): Boolean = authMutex.withLock {
        val normalizedServiceId = normalizeServiceId(serviceId)
        val sessionMarkedConnected = serviceSessionRepository.isConnected(normalizedServiceId)
        val credentialsExist = providerRepository?.isServiceConnected(normalizedServiceId)
            ?: sessionMarkedConnected

        if (!credentialsExist) {
            _isAuthenticated.value = false
            _streamingConfig.value = _streamingConfig.value.copy(
                activeService = sourceTypeFromServiceId(normalizedServiceId),
                isAuthenticated = false
            )
            if (sessionMarkedConnected) {
                _error.value = getApplication<Application>().getString(
                    R.string.streaming_home_connect_selected_service,
                    getSourceTypeName(sourceTypeFromServiceId(normalizedServiceId))
                )
            }
            switchToDownloadedMode()
            return@withLock false
        }

        val isNetworkAvail = NetworkUtils.isNetworkAvailable(getApplication())
        if (!isNetworkAvail) {
            _isAuthenticated.value = false
            _streamingConfig.value = _streamingConfig.value.copy(
                activeService = sourceTypeFromServiceId(normalizedServiceId),
                isAuthenticated = false
            )
            updateOnlineStatus(false)
            _error.value = getApplication<Application>().getString(
                R.string.streaming_home_connect_selected_service,
                getSourceTypeName(sourceTypeFromServiceId(normalizedServiceId))
            )
            switchToDownloadedMode()
            return@withLock false
        }

        // If offline mode is enabled, trust saved credentials without pinging
        if (appSettings.offlineMode.value) {
            _isAuthenticated.value = true
            _streamingConfig.value = _streamingConfig.value.copy(
                activeService = sourceTypeFromServiceId(normalizedServiceId),
                isAuthenticated = true
            )
            return@withLock true
        }

        // Cache hit: If already authenticated and checked recently (< 15 seconds ago), avoid ping stampede
        val now = System.currentTimeMillis()
        if (!forceCheck && _isAuthenticated.value && (now - lastSuccessfulAuthTimestamp) < 15_000L) {
            return@withLock true
        }

        val wasAlreadyAuthenticated = _isAuthenticated.value
        var connected = false

        for (attempt in 0 until retries) {
            val authJob = kotlinx.coroutines.withTimeoutOrNull(6000L) {
                try {
                    when (normalizedServiceId) {
                        "SUBSONIC" -> providerRepository?.authenticate() == true
                        "JELLYFIN" -> providerRepository?.authenticate() == true
                        "YOUTUBE_MUSIC" -> providerRepository?.authenticate() == true
                        else -> false
                    }
                } catch (e: Exception) {
                    Log.w("StreamingMusicViewModel", "Auth ping attempt $attempt failed", e)
                    false
                }
            }
            if (authJob == true) {
                connected = true
                break
            }
            if (attempt < retries - 1) {
                delay(AUTH_PING_RETRY_DELAY_MS)
            }
        }

        if (connected) {
            lastSuccessfulAuthTimestamp = System.currentTimeMillis()
            _isAuthenticated.value = true
            _streamingConfig.value = _streamingConfig.value.copy(
                activeService = sourceTypeFromServiceId(normalizedServiceId),
                isAuthenticated = true
            )
            updateOnlineStatus(true)
            _error.value = null
            return@withLock true
        }

        // Resiliency Guard: If network is available and session was already active,
        // do not wipe the library or trigger false offline flaps due to a slow/busy server response
        if (wasAlreadyAuthenticated && NetworkUtils.isNetworkAvailable(getApplication())) {
            Log.w("StreamingMusicViewModel", "Auth ping timed out while network is available; maintaining active session")
            return@withLock true
        }

        _isAuthenticated.value = false
        _streamingConfig.value = _streamingConfig.value.copy(
            activeService = sourceTypeFromServiceId(normalizedServiceId),
            isAuthenticated = false
        )
        updateOnlineStatus(false)
        _error.value = getApplication<Application>().getString(
            R.string.streaming_home_connect_selected_service,
            getSourceTypeName(sourceTypeFromServiceId(normalizedServiceId))
        )
        switchToDownloadedMode()
        return@withLock false
    }

    private fun validateCredentials(
        serviceId: String,
        serverUrl: String,
        username: String,
        password: String
    ) {
        if (!StreamingServiceRules.requiresCredentials(serviceId)) {
            return
        }
        if (StreamingServiceRules.requiresServerUrl(serviceId) && serverUrl.isBlank()) {
            throw IllegalArgumentException("Server URL is required")
        }
        val requiresUsername = true
        if (requiresUsername && username.isBlank()) {
            throw IllegalArgumentException("Username is required")
        }
        if (password.isBlank()) {
            throw IllegalArgumentException("Password is required")
        }
    }

    private fun sourceTypeFromServiceId(serviceId: String): SourceType {
        return when (serviceId.uppercase()) {
            StreamingServiceId.SUBSONIC -> SourceType.SUBSONIC
            StreamingServiceId.JELLYFIN -> SourceType.JELLYFIN
            StreamingServiceId.YOUTUBE_MUSIC -> SourceType.YOUTUBE_MUSIC
            StreamingServiceId.JIOSAAVN -> SourceType.JIOSAAVN
            else -> SourceType.UNKNOWN
        }
    }

    private fun serviceIdFromSourceType(sourceType: SourceType): String {
        return when (sourceType) {
            SourceType.SUBSONIC -> StreamingServiceId.SUBSONIC
            SourceType.JELLYFIN -> StreamingServiceId.JELLYFIN
            SourceType.YOUTUBE_MUSIC -> StreamingServiceId.YOUTUBE_MUSIC
            SourceType.JIOSAAVN -> StreamingServiceId.JIOSAAVN
            SourceType.SPOTIFY,
            SourceType.APPLE_MUSIC,
            SourceType.DEEZER,
            SourceType.LOCAL,
            SourceType.UNKNOWN -> StreamingServiceId.YOUTUBE_MUSIC
        }
    }

    private fun normalizeServiceId(serviceId: String): String {
        val normalized = serviceId.uppercase()
        return if (StreamingServiceId.all.contains(normalized)) {
            normalized
        } else {
            StreamingServiceId.YOUTUBE_MUSIC
        }
    }
    
    fun refreshYouTubeAccountProfileIfMissing() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { providerRepository?.refreshYouTubeAccountProfileIfMissing() }
        }
    }

    /**
     * Get display name for SourceType
     */
    fun getSourceTypeName(sourceType: SourceType): String {
        return when (sourceType) {
            SourceType.SUBSONIC -> "Subsonic"
            SourceType.JELLYFIN -> "Jellyfin"
            SourceType.SPOTIFY -> "Spotify"
            SourceType.APPLE_MUSIC -> "Apple Music"
            SourceType.YOUTUBE_MUSIC -> "VYBE"
            SourceType.JIOSAAVN -> "VYBE"
            SourceType.DEEZER -> "Deezer"
            SourceType.LOCAL -> "Local"
            SourceType.UNKNOWN -> "Unknown"
        }
    }

    private fun artistIdMatchesSongArtist(artistId: String, songArtist: String): Boolean {
        val normalizedArtist = songArtist.trim().lowercase()
        if (normalizedArtist.isBlank()) {
            return false
        }

        // Normalize the artist name the same way it's done in buildArtistId:
        // lowercase, then replace spaces with underscores
        val normalizedIdFormat = normalizedArtist.replace("\\s+".toRegex(), "_")
        val normalizedId = artistId.lowercase()
        
        return normalizedId.contains(normalizedIdFormat) ||
            normalizedId.contains(normalizedArtist.replace(" ", "_")) ||
            normalizedId.contains(normalizedArtist.replace(" ", "-"))
    }

    private fun songCreditsContain(song: StreamingSong, artistName: String): Boolean {
        if (artistName.isBlank()) return false
        return ArtistSeparator.resolveArtistCredits(
            displayArtist = song.artist,
            structuredNames = song.artistNames,
            delimiters = appSettings.artistSeparatorDelimiters.value.ifBlank {
                AppSettings.DEFAULT_ARTIST_SEPARATOR_DELIMITERS
            },
            enabled = true
        ).any { it.equals(artistName, ignoreCase = true) }
    }

    private fun artistCreditContains(credit: String, artistName: String): Boolean {
        if (artistName.isBlank()) return false
        if (credit.equals(artistName, ignoreCase = true)) return true
        return ArtistSeparator.resolveArtistCredits(
            displayArtist = credit,
            delimiters = appSettings.artistSeparatorDelimiters.value.ifBlank {
                AppSettings.DEFAULT_ARTIST_SEPARATOR_DELIMITERS
            },
            enabled = true
        ).any { it.equals(artistName, ignoreCase = true) }
    }

    /**
     * Play the streaming song next in the active local playback queue.
     */
    fun playNext(song: StreamingSong, localViewModel: MusicViewModel) {
        viewModelScope.launch {
            try {
                val isDownloadedSong = isSongDownloaded(song.id) || repository.isDownloaded(song.id)
                if (!isDownloadedSong && !checkAndSyncAuthentication()) {
                    _error.value = "Connect to a streaming service first"
                    return@launch
                }
                val resolvedUrl = repository.getStreamingUrl(song.id)
                    ?: song.streamingUrl
                    ?: song.previewUrl
                val songWithResolvedFormat = repository.getSongById(song.id) as? StreamingSong

                val baseSong = (songWithResolvedFormat ?: song)
                val updatedSong = if (resolvedUrl.isNullOrBlank()) {
                    baseSong
                } else {
                    baseSong.copy(streamingUrl = resolvedUrl)
                }

                chromahub.rhythm.app.features.streaming.data.provider.StreamingPlaybackMetadata.remember(
                    songId = updatedSong.id,
                    title = updatedSong.title,
                    artist = updatedSong.artist,
                    durationMs = updatedSong.duration
                )

                // Sync VM queue state flow representation if needed
                val currentQueue = _queue.value.toMutableList()
                val currentSongId = _currentSong.value?.id
                val currentIndex = currentQueue.indexOfFirst { it.id == currentSongId }
                val insertIndex = if (currentIndex >= 0) currentIndex + 1 else 0
                if (insertIndex in 0..currentQueue.size) {
                    currentQueue.add(insertIndex, updatedSong)
                } else {
                    currentQueue.add(updatedSong)
                }
                _queue.value = currentQueue

                // Delegate to localViewModel (handles streaming://track/<id> lazy resolution too)
                val localSong = updatedSong.toLocalSong()
                localViewModel.playNext(localSong)
            } catch (e: Exception) {
                android.util.Log.e("StreamingMusicViewModel", "Error in playNext for streaming song", e)
                _error.value = "Failed to play next: ${e.message}"
            }
        }
    }

    /**
     * Add the streaming song to the end of the active local playback queue.
     */
    fun addSongToQueue(song: StreamingSong, localViewModel: MusicViewModel) {
        viewModelScope.launch {
            try {
                val isDownloadedSong = isSongDownloaded(song.id) || repository.isDownloaded(song.id)
                if (!isDownloadedSong && !checkAndSyncAuthentication()) {
                    _error.value = "Connect to a streaming service first"
                    return@launch
                }
                val resolvedUrl = repository.getStreamingUrl(song.id)
                    ?: song.streamingUrl
                    ?: song.previewUrl
                val songWithResolvedFormat = repository.getSongById(song.id) as? StreamingSong

                val baseSong = (songWithResolvedFormat ?: song)
                val updatedSong = if (resolvedUrl.isNullOrBlank()) {
                    baseSong
                } else {
                    baseSong.copy(streamingUrl = resolvedUrl)
                }

                chromahub.rhythm.app.features.streaming.data.provider.StreamingPlaybackMetadata.remember(
                    songId = updatedSong.id,
                    title = updatedSong.title,
                    artist = updatedSong.artist,
                    durationMs = updatedSong.duration
                )

                // Sync VM queue state flow representation if needed
                val currentQueue = _queue.value.toMutableList()
                currentQueue.add(updatedSong)
                _queue.value = currentQueue

                // Delegate to localViewModel (handles streaming://track/<id> lazy resolution too)
                val localSong = updatedSong.toLocalSong()
                localViewModel.addSongToQueue(localSong)
            } catch (e: Exception) {
                android.util.Log.e("StreamingMusicViewModel", "Error in addSongToQueue for streaming song", e)
                _error.value = "Failed to add to queue: ${e.message}"
            }
        }
    }

    private fun StreamingSong.toLocalSong(): Song {
        val playbackUri = when {
            streamingUrl?.startsWith("file:", ignoreCase = true) == true ||
                streamingUrl?.startsWith("content:", ignoreCase = true) == true -> streamingUrl.toUri()
            else -> ("streaming://track/$id").toUri()
        }

        return Song(
            id = id,
            title = title,
            artist = artist,
            album = album,
            albumId = albumId.orEmpty(),
            duration = duration,
            uri = playbackUri,
            artworkUri = artworkUri?.takeIf { it.isNotBlank() }?.let(Uri::parse),
            albumArtist = albumArtist,
            trackNumber = trackNumber ?: 0,
            year = year ?: 0,
            genre = genre,
            bitrate = bitrate,
            sampleRate = sampleRate,
            channels = channels,
            codec = codec,
            artistNames = artistNames
        )
    }
}

/**
 * Container for streaming search results.
 */
data class StreamingSearchResults(
    val songs: List<StreamingSong> = emptyList(),
    val albums: List<StreamingAlbum> = emptyList(),
    val artists: List<StreamingArtist> = emptyList(),
    val playlists: List<StreamingPlaylist> = emptyList()
) {
    fun mergeWith(fallback: StreamingSearchResults): StreamingSearchResults =
        StreamingSearchResults(
            songs = (songs + fallback.songs).distinctBy { it.id },
            albums = (albums + fallback.albums).distinctBy { it.id },
            artists = (artists + fallback.artists).distinctBy { it.id },
            playlists = (playlists + fallback.playlists).distinctBy { it.id }
        )

    val isEmpty: Boolean
        get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()
    
    val totalCount: Int
        get() = songs.size + albums.size + artists.size + playlists.size
}

/**
 * Stages of library synchronization for streaming services.
 */
enum class StreamingSyncStage {
    Idle,
    Syncing,
    Complete,
    Error
}

/**
 * Live library sync progress state.
 */
data class StreamingSyncProgress(
    val isSyncing: Boolean = false,
    val current: Int = 0,
    val total: Int = 0,
    val songsCount: Int = 0,
    val stage: StreamingSyncStage = StreamingSyncStage.Idle
)
