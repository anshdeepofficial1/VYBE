/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * YouTube Music support is built on the InnerTube client from InnerTune/InterTune
 * (https://github.com/z-huang/InnerTune, https://github.com/DD3Boh/OuterTune),
 * both GPL-3.0. Public endpoints work anonymously; signing in is optional and uses
 * Google's own WebView login page (see YouTubeMusicLoginDialog). VYBE never sees the
 * password and never bypasses DRM or paywalls.
 */

package chromahub.rhythm.app.features.streaming.data.provider
import chromahub.rhythm.app.util.resize

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.AlbumItem
import com.zionhuang.innertube.models.ArtistItem
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.WatchEndpoint
import com.zionhuang.innertube.models.YouTubeClient
import com.zionhuang.innertube.models.YouTubeLocale
import com.zionhuang.innertube.pages.ArtistPage
import com.zionhuang.innertube.pages.HomePage
import com.zionhuang.innertube.pages.SearchSummaryPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import kotlin.math.abs

/** Whether the user has not chosen a mode yet, listens anonymously, or signed in. */
enum class YouTubeMusicAccountMode { NONE, ANONYMOUS, SIGNED_IN }

/**
 * The YouTube Music account VYBE is currently using. [NONE] means the user has not made a
 * choice: browsing must stay disconnected until they sign in or explicitly continue anonymously.
 */
data class YouTubeMusicAccount(
    val mode: YouTubeMusicAccountMode = YouTubeMusicAccountMode.NONE,
    val displayName: String? = null,
    val email: String? = null,
    val channelHandle: String? = null,
    val avatarUrl: String? = null
) {
    val isSignedIn: Boolean get() = mode == YouTubeMusicAccountMode.SIGNED_IN
    val isConnected: Boolean get() = mode != YouTubeMusicAccountMode.NONE
}

/**
 * Small, provider-shaped facade over the vendored InnerTube client.
 *
 * The rest of VYBE only knows about [ProviderSong], [ProviderAlbum], etc. Keeping the
 * mapping here means the streaming repository does not have to learn YouTube's renderer
 * model, and makes it possible to swap the public client (for example VISIONOS) without
 * touching the playback queue or UI.
 */
class YouTubeMusicClient(private val context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val authMutex = Mutex()
    private val homeMutex = Mutex()
    private val searchMutex = Mutex()

    private val _account = MutableStateFlow(YouTubeMusicAccount())
    val account: StateFlow<YouTubeMusicAccount> = _account.asStateFlow()

    @Volatile
    private var cachedHome: CachedHome? = null

    @Volatile
    private var cachedSearch: CachedSearch? = null

    init {
        configureLocale()
        restorePersistedAccount()
        // The vendored InnerTube client refuses account writes unless this says yes. VYBE only
        // writes when a real account is signed in; anonymous likes stay local to the device.
        YouTube.accountWritesAllowed = { _account.value.isSignedIn }
    }

    /** True only after the user explicitly signed in or chose anonymous listening. */
    fun isConnected(): Boolean = _account.value.isConnected

    fun isSignedIn(): Boolean = _account.value.isSignedIn

    /**
     * Explicit anonymous mode: the user chose to browse YouTube Music's public catalog without
     * an account. Nothing is inferred from a leftover visitor id.
     */
    suspend fun connect(): ProviderConnectionResult = withContext(Dispatchers.IO) {
        authMutex.withLock {
            configureLocale()
            val visitor = ensureVisitorDataLocked()
            YouTube.cookie = null
            YouTube.useLoginForBrowse = false
            prefs.edit()
                .putString(KEY_MODE, MODE_ANONYMOUS)
                .putString(KEY_VISITOR_DATA, visitor)
                .remove(KEY_COOKIE)
                .remove(KEY_ACCOUNT_NAME)
                .remove(KEY_ACCOUNT_EMAIL)
                .remove(KEY_ACCOUNT_HANDLE)
                .remove(KEY_ACCOUNT_AVATAR)
                .apply()
            cachedHome = null
            cachedSearch = null
            _account.value = YouTubeMusicAccount(YouTubeMusicAccountMode.ANONYMOUS)
            ProviderConnectionResult(
                displayName = "YouTube Music",
                serverUrl = "https://music.youtube.com"
            )
        }
    }

    /**
     * Finish a Google sign-in started in [chromahub.rhythm.app.features.streaming.presentation.screens.YouTubeMusicLoginDialog].
     * The cookie is captured by the WebView from Google's own page; the password never reaches
     * VYBE. The account is verified with [YouTube.accountInfo] before it is persisted, so a stale
     * or partial cookie is not reported as a successful connection.
     */
    suspend fun signIn(cookie: String, visitorData: String?): Result<YouTubeMusicAccount> =
        withContext(Dispatchers.IO) {
            authMutex.withLock {
                if (cookie.isBlank()) {
                    return@withLock Result.failure(
                        IOException("Google sign-in did not return a YouTube Music session.")
                    )
                }
                configureLocale()
                val previousCookie = YouTube.cookie
                val previousVisitor = YouTube.visitorData
                val previousLogin = YouTube.useLoginForBrowse
                try {
                    YouTube.cookie = cookie
                    YouTube.useLoginForBrowse = true
                    val visitor = visitorData?.takeIf { it.isNotBlank() }
                        ?: ensureVisitorDataLocked()
                    YouTube.visitorData = visitor
                    val info = YouTube.accountInfo().getOrElse { error ->
                        throw IOException("Could not verify the YouTube Music account.", error)
                    }
                    val account = YouTubeMusicAccount(
                        mode = YouTubeMusicAccountMode.SIGNED_IN,
                        displayName = info.name,
                        email = info.email,
                        channelHandle = info.channelHandle,
                        avatarUrl = info.avatarUrl
                    )
                    prefs.edit()
                        .putString(KEY_MODE, MODE_SIGNED_IN)
                        .putString(KEY_COOKIE, cookie)
                        .putString(KEY_VISITOR_DATA, visitor)
                        .putString(KEY_ACCOUNT_NAME, info.name)
                        .putString(KEY_ACCOUNT_EMAIL, info.email.orEmpty())
                        .putString(KEY_ACCOUNT_HANDLE, info.channelHandle.orEmpty())
                        .putString(KEY_ACCOUNT_AVATAR, info.avatarUrl.orEmpty())
                        .apply()
                    cachedHome = null
                    cachedSearch = null
                    _account.value = account
                    Result.success(account)
                } catch (e: Exception) {
                    YouTube.cookie = previousCookie
                    YouTube.visitorData = previousVisitor
                    YouTube.useLoginForBrowse = previousLogin
                    Log.w(TAG, "YouTube Music sign-in verification failed", e)
                    Result.failure(e)
                }
            }
        }

    /**
     * Sign out of the Google account and forget its cookie. The user is returned to the account
     * choice; anonymous browsing is only started if they pick it again.
     */
    suspend fun refreshAccountProfileIfMissing() = withContext(Dispatchers.IO) {
        val current = _account.value
        if (current.mode != YouTubeMusicAccountMode.SIGNED_IN) return@withContext
        if (!current.avatarUrl.isNullOrBlank() && !current.displayName.isNullOrBlank()) return@withContext
        if (YouTube.cookie.isNullOrBlank()) return@withContext
        val info = withTimeoutOrNull(8_000L) {
            YouTube.accountInfo().getOrNull()
        } ?: return@withContext
        val resolvedName = info.name.takeIf { it.isNotBlank() } ?: current.displayName
        val resolvedEmail = info.email?.takeIf { it.isNotBlank() } ?: current.email
        val resolvedHandle = info.channelHandle?.takeIf { it.isNotBlank() } ?: current.channelHandle
        val resolvedAvatar = info.avatarUrl?.takeIf { it.isNotBlank() } ?: current.avatarUrl
        prefs.edit()
            .putString(KEY_ACCOUNT_NAME, resolvedName.orEmpty())
            .putString(KEY_ACCOUNT_EMAIL, resolvedEmail.orEmpty())
            .putString(KEY_ACCOUNT_HANDLE, resolvedHandle.orEmpty())
            .putString(KEY_ACCOUNT_AVATAR, resolvedAvatar.orEmpty())
            .apply()
        _account.value = current.copy(
            displayName = resolvedName,
            email = resolvedEmail,
            channelHandle = resolvedHandle,
            avatarUrl = resolvedAvatar
        )
    }

    fun signOut() {
        YouTube.cookie = null
        YouTube.useLoginForBrowse = false
        cachedHome = null
        cachedSearch = null
        prefs.edit()
            .remove(KEY_MODE)
            .remove(KEY_COOKIE)
            .remove(KEY_ACCOUNT_NAME)
            .remove(KEY_ACCOUNT_EMAIL)
            .remove(KEY_ACCOUNT_HANDLE)
            .remove(KEY_ACCOUNT_AVATAR)
            .apply()
        _account.value = YouTubeMusicAccount()
    }

    suspend fun ping(): Result<Unit> = runCatching {
        withContext(Dispatchers.IO) {
            ensureVisitorData()
            // Browsing and playback exercise the real network paths. A ping must stay cheap:
            // the repository uses a short timeout and a full home request can exceed it.
            Unit
        }
    }

    fun disconnect() {
        signOut()
        YouTube.visitorData = null
        prefs.edit().remove(KEY_VISITOR_DATA).apply()
    }

    /**
     * Resolve a fresh audio URL. YouTube URLs expire, so callers should not persist or reuse
     * the returned URL for long-lived queues.
     */
    suspend fun resolveStreamUrl(
        videoId: String,
        quality: String,
        excludeClientKeys: Set<String> = emptySet()
    ): String? = withContext(Dispatchers.IO) {
        try {
            ensureVisitorData()

            val policy = qualityPolicy(quality)
            val effectivePolicy = policy

            val fullTrackClients = listOf(
                YouTubeClient.VISIONOS,
                YouTubeClient.VISIONOS_1_04,
                YouTubeClient.VISIONOS_SAFARI
            )
            val fallbackClients = buildList {
                add(YouTubeClient.IOS)
                add(YouTubeClient.ANDROID_VR_NO_AUTH)
                if (isSignedIn()) {
                    add(YouTubeClient.WEB_REMIX)
                }
            }
            val candidateClients = (fullTrackClients + fallbackClients)
                .filterNot { clientKey(it) in excludeClientKeys }

            if (candidateClients.isEmpty()) {
                return@withContext null
            }

            // Query candidate clients concurrently; always prefer full-track VisionOS clients
            // before falling back to IOS / ANDROID_VR / WEB_REMIX (which enforce ~1 MB PoToken caps).
            val attempts = coroutineScope {
                val visitor = YouTube.visitorData
                candidateClients.map { client ->
                    async(Dispatchers.IO) {
                        withTimeoutOrNull(PLAYER_CLIENT_TIMEOUT_MS) {
                            val response = YouTube.player(
                                videoId = videoId,
                                client = client,
                                visitorData = visitor,
                                hlOverride = "en"
                            ).getOrElse { error ->
                                return@withTimeoutOrNull StreamAttempt(
                                    client = client,
                                    reason = error.message
                                )
                            }
                            val refreshedVisitor = response.responseContext.visitorData
                                ?.takeIf { it.isNotBlank() && it != visitor }
                            if (response.playabilityStatus.status != "OK") {
                                return@withTimeoutOrNull StreamAttempt(
                                    client = client,
                                    reason = response.playabilityStatus.reason
                                        ?: response.playabilityStatus.status,
                                    visitorData = refreshedVisitor
                                )
                            }
                            val formats = response.streamingData?.adaptiveFormats.orEmpty()
                                .filter { it.isAudio && !it.url.isNullOrBlank() }
                            StreamAttempt(
                                client = client,
                                format = selectFormat(formats, effectivePolicy),
                                reason = if (formats.isEmpty()) "No audio stream was offered" else null,
                                visitorData = refreshedVisitor
                            )
                        } ?: StreamAttempt(client = client, reason = "Player request timed out")
                    }
                }.awaitAll()
            }

            attempts.firstNotNullOfOrNull { it.visitorData }?.let { refreshed ->
                YouTube.visitorData = refreshed
                prefs.edit().putString(KEY_VISITOR_DATA, refreshed).apply()
            }
            val lastReason = attempts.lastOrNull { !it.reason.isNullOrBlank() }?.reason
            val validAttempts = attempts.filter { it.format != null }
            val preferredAttempts = validAttempts.filter { isFullTrackClient(it.client) }
            val pool = preferredAttempts.ifEmpty { validAttempts }

            var bestAttempt: StreamAttempt? = null
            pool.forEach { candidate ->
                val fmt = candidate.format ?: return@forEach
                val currentBest = bestAttempt?.format
                if (currentBest == null || isBetterFormat(fmt, currentBest, effectivePolicy)) {
                    bestAttempt = candidate
                }
            }

            bestAttempt?.let { winner ->
                val selected = winner.format!!
                val resolvedCodec = when {
                    selected.mimeType.contains("opus", ignoreCase = true) -> "Opus"
                    selected.mimeType.contains("mp4a", ignoreCase = true) || selected.mimeType.contains("aac", ignoreCase = true) -> "AAC"
                    else -> "Audio"
                }
                val clientTag = clientKey(winner.client)
                streamFormatCache[videoId] = ResolvedFormatMetadata(
                    bitrate = selected.bitrate,
                    sampleRate = selected.audioSampleRate ?: 44100,
                    codec = resolvedCodec,
                    itag = selected.itag,
                    userAgent = winner.client.userAgent,
                    clientName = clientTag
                )
                Log.d(
                    TAG,
                    "Selected stream format for $videoId via $clientTag: itag=${selected.itag}, bitrate=${selected.bitrate}, codec=$resolvedCodec"
                )
                return@withContext selected.url
            }

            Log.w(TAG, "Could not resolve $videoId: ${lastReason ?: "unknown reason"}")
            null
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving YouTube Music stream for $videoId", e)
            null
        }
    }

    // ---------------------------------------------------------------------------------------
    // Browse / search
    // ---------------------------------------------------------------------------------------

    suspend fun searchAll(query: String, limit: Int = 60): Result<SearchBundle> =
        withContext(Dispatchers.IO) {
            val normalized = query.trim()
            if (normalized.isEmpty()) {
                return@withContext Result.success(SearchBundle())
            }
            searchMutex.withLock {
                val cached = cachedSearch
                if (cached != null &&
                    cached.query == normalized &&
                    System.currentTimeMillis() - cached.at < SEARCH_CACHE_MS
                ) {
                    return@withLock Result.success(cached.bundle)
                }

                runCatching {
                    ensureVisitorData()
                    val page = YouTube.searchSummary(normalized).getOrThrow()
                    val bundle = mapSearchPage(page, limit)
                    cachedSearch = CachedSearch(normalized, bundle, System.currentTimeMillis())
                    bundle
                }
            }
        }

    suspend fun searchSongs(query: String, limit: Int = 50): Result<List<ProviderSong>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureVisitorData()
                val clean = query.trim()
                val directSongs = YouTube.search(clean, YouTube.SearchFilter.FILTER_SONG).getOrNull()
                    ?.items
                    ?.filterIsInstance<SongItem>()
                    ?.map { it.toProviderSong() }
                    ?.distinctBy { it.providerId }
                    ?.take(limit)
                    .orEmpty()
                if (directSongs.isNotEmpty()) {
                    return@runCatching directSongs
                }
                searchAll(clean, limit).getOrThrow().songs.take(limit)
            }
        }

    suspend fun searchAlbums(query: String, limit: Int = 50): Result<List<ProviderAlbum>> =
        searchAll(query, limit).map { it.albums.take(limit) }

    suspend fun searchArtists(query: String, limit: Int = 50): Result<List<ProviderArtist>> =
        searchAll(query, limit).map { it.artists.take(limit) }

    suspend fun searchPlaylists(query: String, limit: Int = 50): Result<List<ProviderPlaylist>> =
        searchAll(query, limit).map { it.playlists.take(limit) }

    /** Home recommendations, cached briefly because home is the most expensive browse call. */
    suspend fun getHome(force: Boolean = false): Result<HomeBundle> = withContext(Dispatchers.IO) {
        homeMutex.withLock {
            val cached = cachedHome
            if (!force && cached != null && System.currentTimeMillis() - cached.at < HOME_CACHE_MS) {
                return@withLock Result.success(cached.bundle)
            }
            runCatching {
                ensureVisitorData()
                val pages = mutableListOf<HomePage>()
                var page = YouTube.home().getOrThrow()
                pages += page
                // The first FEmusic_home response only carries a few shelves. The rest of the
                // feed arrives through continuations, so reading one response is reading a
                // third of the home screen (and often none of its songs).
                var continuation = page.continuation
                var extraPages = 0
                while (!continuation.isNullOrBlank() && extraPages < HOME_MAX_CONTINUATIONS) {
                    val next = YouTube.home(continuation = continuation).getOrThrow()
                    if (next.sections.isEmpty()) break
                    pages += next
                    continuation = next.continuation
                    extraPages++
                }
                val bundle = hydrateIncompleteHomeSongs(mapHome(pages))
                Log.d(
                    TAG,
                    "YouTube home: pages=${pages.size} sections=${pages.sumOf { it.sections.size }} " +
                        "songs=${bundle.songs.size} albums=${bundle.albums.size} " +
                        "playlists=${bundle.playlists.size}"
                )
                cachedHome = CachedHome(bundle, System.currentTimeMillis())
                bundle
            }
        }
    }

    suspend fun getRecommendations(limit: Int = 24): Result<List<ProviderSong>> {
        val fromHome = getHome().getOrNull()?.songs.orEmpty().take(limit)
        if (fromHome.isNotEmpty()) return Result.success(fromHome)
        // Some home layouts are album/playlist-only. A song search is a better answer than an
        // empty "Made for you" row, and it keeps the first anonymous session useful.
        return searchSeedSongs(limit)
    }

    suspend fun getNewReleases(limit: Int = 24): Result<List<ProviderAlbum>> =
        getHome().map { it.newReleases.take(limit).ifEmpty { it.albums.take(limit) } }

    suspend fun getFeaturedPlaylists(limit: Int = 24): Result<List<ProviderPlaylist>> =
        getHome().map { it.playlists.take(limit) }

    suspend fun getRandomSongs(limit: Int = 50): Result<List<ProviderSong>> {
        val fromHome = getHome().getOrNull()?.songs.orEmpty().shuffled().take(limit)
        if (fromHome.isNotEmpty()) return Result.success(fromHome)
        return searchSeedSongs(limit)
    }

    private suspend fun searchSeedSongs(limit: Int): Result<List<ProviderSong>> = withContext(Dispatchers.IO) {
        runCatching {
            ensureVisitorData()
            YouTube.search("Top songs", YouTube.SearchFilter.FILTER_SONG).getOrThrow()
                .items
                .filterIsInstance<SongItem>()
                .map { it.toProviderSong() }
                .distinctBy { it.providerId }
                .take(limit)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Albums, artists, playlists
    // ---------------------------------------------------------------------------------------

    suspend fun getAlbum(browseId: String): Result<ProviderAlbum> = withContext(Dispatchers.IO) {
        runCatching {
            ensureVisitorData()
            val page = YouTube.album(browseId, withSongs = true).getOrThrow()
            mapAlbum(page.album, page.songs.size)
        }
    }

    suspend fun getAlbumSongs(browseId: String, limit: Int = 500): Result<List<ProviderSong>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureVisitorData()
                val page = YouTube.album(browseId, withSongs = true).getOrThrow()
                page.songs.take(limit).map { it.toProviderSong() }
            }
        }

    suspend fun getArtist(browseId: String): Result<ProviderArtist> = withContext(Dispatchers.IO) {
        runCatching {
            ensureVisitorData()
            val page = YouTube.artist(browseId).getOrThrow()
            mapArtistPage(page).artist
        }
    }

    suspend fun getArtistTopSongs(browseId: String, limit: Int = 50): Result<List<ProviderSong>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureVisitorData()
                val page = YouTube.artist(browseId).getOrThrow()
                val mapped = mapArtistPage(page)
                val songsSection = page.sections.firstOrNull {
                    val t = it.title.lowercase(Locale.ROOT)
                    (t.contains("song") || t.contains("track") || t.contains("popular")) && !t.contains("video")
                }
                val allSongs = if (songsSection?.moreEndpoint != null) {
                    runCatching {
                        val itemsPage = YouTube.artistItems(songsSection.moreEndpoint!!).getOrThrow()
                        val songs = itemsPage.items.filterIsInstance<SongItem>().map { it.toProviderSong() }.toMutableList()
                        var continuation = itemsPage.continuation
                        var pagesCount = 0
                        while (!continuation.isNullOrBlank() && songs.size < limit && pagesCount < 3) {
                            val next = YouTube.artistItemsContinuation(continuation!!).getOrNull() ?: break
                            songs.addAll(next.items.filterIsInstance<SongItem>().map { it.toProviderSong() })
                            continuation = next.continuation
                            pagesCount++
                        }
                        songs.distinctBy { it.providerId }
                    }.getOrDefault(mapped.songs)
                } else {
                    mapped.songs
                }
                val baseSongs = allSongs.ifEmpty { mapped.songs }
                val resolvedSongs = if (baseSongs.isNotEmpty()) {
                    baseSongs
                } else {
                    val artistQuery = mapped.artist.name.trim()
                    if (artistQuery.isNotEmpty()) {
                        searchSongs(artistQuery, limit).getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                }
                resolvedSongs.take(limit)
            }
        }

    suspend fun getArtistAlbums(browseId: String): Result<List<ProviderAlbum>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureVisitorData()
                val page = YouTube.artist(browseId).getOrThrow()
                val albumsSection = page.sections.firstOrNull {
                    val t = it.title.lowercase(Locale.ROOT)
                    (t.contains("album") || t.contains("single")) && !t.contains("featured") && !t.contains("fan")
                }
                if (albumsSection?.moreEndpoint != null) {
                    val itemsPage = YouTube.artistItems(albumsSection.moreEndpoint!!).getOrNull()
                    if (itemsPage != null && itemsPage.items.isNotEmpty()) {
                        val albums = itemsPage.items.filterIsInstance<AlbumItem>().map { mapAlbum(it, 0) }
                        if (albums.isNotEmpty()) {
                            return@runCatching albums.distinctBy { it.providerId }
                        }
                    }
                }
                mapArtistPage(page).albums
            }
        }

    /**
     * Resolve a name-based artist id to YouTube's browse id. The repository's stable artist
     * ids are name based (the same scheme Subsonic/Jellyfin use), so a YT artist page opened
     * from a song needs this lookup.
     */
    suspend fun findArtistBrowseId(name: String, limit: Int = 8): String? {
        val queries = chromahub.rhythm.app.util.ArtistCollaborationUtils.canonicalArtistQueries(name)
        if (queries.isEmpty()) return null
        for (query in queries) {
            val artists = searchArtists(query, limit).getOrElse { emptyList() }
            artists.firstOrNull {
                it.name.equals(query, ignoreCase = true) ||
                    chromahub.rhythm.app.util.ArtistCollaborationUtils.isEquivalentArtistName(it.name, query) ||
                    chromahub.rhythm.app.util.ArtistCollaborationUtils.isEquivalentArtistName(it.name, name)
            }?.providerId?.let { return it }

            val tokens = query.lowercase(Locale.ROOT)
                .split(Regex("\\s+"))
                .filter { it.length >= 3 }
            if (tokens.isNotEmpty()) {
                artists.firstOrNull { candidate ->
                    val lower = candidate.name.lowercase(Locale.ROOT)
                    tokens.any { lower.contains(it) }
                }?.providerId?.let { return it }
            }
            artists.firstOrNull()?.providerId?.let { return it }
        }
        return null
    }

    suspend fun getArtistTopSongsByName(name: String, limit: Int = 50): Result<List<ProviderSong>> {
        val browseId = findArtistBrowseId(name)
        val pageSongs = browseId?.let { getArtistTopSongs(it, limit).getOrNull() }.orEmpty()
        if (pageSongs.isNotEmpty()) return Result.success(pageSongs)
        val searchQuery = chromahub.rhythm.app.util.ArtistCollaborationUtils
            .canonicalArtistQueries(name)
            .firstOrNull()
            ?: name
        return searchSongs(searchQuery, limit)
    }

    suspend fun getArtistAlbumsByName(name: String): Result<List<ProviderAlbum>> {
        val browseId = findArtistBrowseId(name) ?: return Result.success(emptyList())
        return getArtistAlbums(browseId)
    }

    /** Subscribe/unsubscribe the signed-in account from the artist's real YouTube channel. */
    suspend fun setArtistFollowed(browseId: String, followed: Boolean): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                check(isSignedIn()) { "Sign in to YouTube Music to follow artists" }
                ensureVisitorData()
                val channelId = YouTube.getChannelId(browseId).ifBlank {
                    browseId.takeIf { it.startsWith("UC") }.orEmpty()
                }
                check(channelId.isNotBlank()) { "Artist channel could not be resolved" }
                YouTube.subscribeChannel(channelId, followed).getOrThrow()
                true
            }
        }

    suspend fun getPlaylist(id: String, limit: Int = 500): Result<ProviderPlaylist> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureVisitorData()
                val page = YouTube.playlist(id).getOrThrow()
                mapPlaylist(page.playlist, page.songs.size)
            }
        }

    suspend fun getPlaylistSongs(id: String, limit: Int = 500): Result<List<ProviderSong>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureVisitorData()
                val first = YouTube.playlist(id).getOrThrow()
                val songs = first.songs.toMutableList()
                var continuation = first.songsContinuation
                while (continuation != null && songs.size < limit) {
                    val next = YouTube.playlistContinuation(continuation).getOrThrow()
                    songs += next.songs
                    continuation = next.continuation
                }
                songs.distinctBy { it.id }.take(limit).map { it.toProviderSong() }
            }
        }

    /**
     * YouTube's "next" panel is the same source used for autoplay/radio. It returns the current
     * track plus a long list of related songs, which is exactly what the queue needs.
     */
    suspend fun getRelatedSongs(videoId: String, limit: Int = 30): Result<List<ProviderSong>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureVisitorData()
                val radioEndpoint = WatchEndpoint(videoId = videoId, playlistId = "RDAMVM$videoId")
                val result = YouTube.next(radioEndpoint).recoverCatching {
                    YouTube.next(WatchEndpoint(videoId = videoId, playlistId = "RD$videoId")).getOrThrow()
                }.recoverCatching {
                    YouTube.next(WatchEndpoint(videoId = videoId)).getOrThrow()
                }.getOrThrow()
                val seedTitle = result.items.firstOrNull { it.id == videoId }?.let { target ->
                    val alb = target.album
                    if (alb != null && alb.name.isNotBlank()) {
                        songAlbumCache[videoId] = alb.name
                        songAlbumIdCache[videoId] = alb.id
                    }
                    target.title
                }
                chromahub.rhythm.app.util.RelatedTrackFilter.filterDistinctRelated(
                    seedTitle = seedTitle,
                    candidates = result.items.filter { it.id != videoId },
                    titleSelector = { it.title },
                    idSelector = { it.id }
                )
                    .take(limit.coerceAtLeast(1))
                    .map { it.toProviderSong() }
            }
        }

    // ---------------------------------------------------------------------------------------
    // Signed-in account library
    // ---------------------------------------------------------------------------------------

    /** The account's liked songs ("Liked music"). */
    suspend fun getLikedSongs(limit: Int = 500): Result<List<ProviderSong>> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSignedIn()
                val songs = LinkedHashMap<String, SongItem>()
                collectLibrarySongs("FEmusic_liked_videos", tabIndex = 0, limit, songs)
                songs.values
                    .take(limit)
                    .map { it.toProviderSong(isFavorite = true) }
            }
        }

    /** Everything in the account library: liked songs plus uploaded tracks. */
    suspend fun getLibrarySongs(limit: Int = 500): Result<List<ProviderSong>> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSignedIn()
                val liked = LinkedHashMap<String, SongItem>()
                collectLibrarySongs("FEmusic_liked_videos", tabIndex = 0, limit, liked)
                val uploads = LinkedHashMap<String, SongItem>()
                if (liked.size < limit) {
                    collectLibrarySongs(
                        "FEmusic_library_privately_owned_tracks",
                        tabIndex = 1,
                        limit = limit,
                        into = uploads
                    )
                }
                val combined = LinkedHashMap<String, ProviderSong>()
                liked.values.forEach { combined.putIfAbsent(it.id, it.toProviderSong(isFavorite = true)) }
                uploads.values.forEach { combined.putIfAbsent(it.id, it.toProviderSong(isFavorite = false)) }
                combined.values.take(limit)
            }
        }

    /** The playlists saved in the account library. */
    suspend fun getLibraryPlaylists(limit: Int = 100): Result<List<ProviderPlaylist>> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSignedIn()
                val playlists = LinkedHashMap<String, PlaylistItem>()
                var page = YouTube.library("FEmusic_liked_playlists").getOrThrow()
                page.items.filterIsInstance<PlaylistItem>()
                    .filter { it.id.isNotBlank() && !it.id.startsWith("LM") && !it.id.startsWith("SE") }
                    .forEach { playlists.putIfAbsent(it.id, it) }
                var continuation = page.continuation
                while (continuation != null && playlists.size < limit) {
                    val next = YouTube.libraryContinuation(continuation).getOrThrow()
                    next.items.filterIsInstance<PlaylistItem>()
                        .filter { it.id.isNotBlank() && !it.id.startsWith("LM") && !it.id.startsWith("SE") }
                        .forEach { playlists.putIfAbsent(it.id, it) }
                    continuation = next.continuation
                }
                playlists.values.take(limit).map { mapPlaylist(it, tracks = 0) }
            }
        }

    /**
     * Account-personalized playlists that YouTube Music publishes on Home rather than in the
     * ordinary saved-playlists shelf (Replay, mixes, radios and "Made for you" collections).
     * Keeping this separate lets the repository merge them into Library without replacing the
     * user's explicitly saved playlists.
     */
    suspend fun getPersonalizedPlaylists(limit: Int = 50): Result<List<ProviderPlaylist>> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSignedIn()
                val home = getHome(force = false).getOrThrow()
                val personalizedSectionTerms = listOf(
                    "replay", "made for", "for you", "your mix", "your music tuner",
                    "listen again", "quick picks", "mixed for"
                )
                val personalizedPlaylistTerms = listOf(
                    "replay", "mix", "radio", "supermix", "discover"
                )

                val result = LinkedHashMap<String, ProviderPlaylist>()
                home.sections.forEach { section ->
                    val sectionTitle = section.title.lowercase(Locale.ROOT)
                    val sectionIsPersonalized = personalizedSectionTerms.any(sectionTitle::contains)
                    section.playlists.forEach { playlist ->
                        val playlistName = playlist.name.lowercase(Locale.ROOT)
                        if (sectionIsPersonalized || personalizedPlaylistTerms.any(playlistName::contains)) {
                            result.putIfAbsent(playlist.providerId, playlist)
                        }
                    }
                }
                home.playlists.forEach { playlist ->
                    val playlistName = playlist.name.lowercase(Locale.ROOT)
                    if (personalizedPlaylistTerms.any(playlistName::contains)) {
                        result.putIfAbsent(playlist.providerId, playlist)
                    }
                }
                result.values.take(limit)
            }
        }

    /** Recently played songs from the account's YouTube Music history. */
    suspend fun getHistory(limit: Int = 100): Result<List<ProviderSong>> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSignedIn()
                val songs = LinkedHashMap<String, SongItem>()
                YouTube.musicHistory().getOrThrow().sections.orEmpty().forEach { section ->
                    section.songs.forEach { song ->
                        if (songs.size < limit) songs.putIfAbsent(song.id, song)
                    }
                }
                songs.values.map { it.toProviderSong() }
            }
        }

    /** Write a like to the signed-in YouTube Music account. */
    suspend fun setLiked(videoId: String, liked: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSignedIn()
                YouTube.likeVideo(videoId, liked).getOrThrow()
                Unit
            }
        }

    private suspend fun collectLibrarySongs(
        browseId: String,
        tabIndex: Int,
        limit: Int,
        into: LinkedHashMap<String, SongItem>
    ) {
        var page = YouTube.library(browseId, tabIndex).getOrThrow()
        page.items.filterIsInstance<SongItem>()
            .forEach { into.putIfAbsent(it.id, it) }
        var continuation = page.continuation
        while (continuation != null && into.size < limit) {
            val next = YouTube.libraryContinuation(continuation).getOrThrow()
            next.items.filterIsInstance<SongItem>()
                .forEach { into.putIfAbsent(it.id, it) }
            continuation = next.continuation
        }
    }

    private fun requireSignedIn() {
        check(_account.value.isSignedIn) {
            "Sign in with Google to use your YouTube Music library."
        }
    }

    // ---------------------------------------------------------------------------------------
    // Mapping
    // ---------------------------------------------------------------------------------------

    private fun mapSearchPage(page: SearchSummaryPage, limit: Int): SearchBundle {
        val items = page.summaries
            .filter { summary ->
                val title = summary.title.lowercase(Locale.ROOT)
                !title.contains("video") && !title.contains("community") && !title.contains("upload")
            }
            .flatMap { it.items }
            .distinctBy { it.id }

        return SearchBundle(
            songs = items.filterIsInstance<SongItem>().map { it.toProviderSong() }.take(limit),
            albums = items.filterIsInstance<AlbumItem>()
                .map { mapAlbum(it, songCount = 0) }
                .distinctBy { it.providerId }
                .take(limit),
            artists = items.filterIsInstance<ArtistItem>()
                .map { mapArtist(it) }
                .distinctBy { it.providerId }
                .take(limit),
            playlists = items.filterIsInstance<PlaylistItem>()
                .map { mapPlaylist(it, tracks = 0) }
                .distinctBy { it.providerId }
                .take(limit)
        )
    }

    private fun mapHome(pages: List<HomePage>): HomeBundle {
        val songs = mutableListOf<ProviderSong>()
        val albums = mutableListOf<ProviderAlbum>()
        val playlists = mutableListOf<ProviderPlaylist>()
        val newReleases = mutableListOf<ProviderAlbum>()
        val sections = mutableListOf<YouTubeHomeSection>()

        pages.forEach { page ->
            page.sections.forEach { section ->
                val rawTitle = section.title.trim()
                if (rawTitle.isBlank()) return@forEach
                val lowerTitle = rawTitle.lowercase(Locale.ROOT)

                // Filter out video-only sections per user instruction
                if (lowerTitle.contains("music video") || lowerTitle.contains("videos for you") || lowerTitle.contains("live video")) {
                    return@forEach
                }

                val secSongs = mutableListOf<ProviderSong>()
                val secAlbums = mutableListOf<ProviderAlbum>()
                val secPlaylists = mutableListOf<ProviderPlaylist>()
                val secArtists = mutableListOf<ProviderArtist>()

                val isNewRelease = lowerTitle.contains("new release") ||
                    lowerTitle.contains("new album") ||
                    lowerTitle.contains("neu") ||
                    lowerTitle.contains("novedad")

                section.items.forEach { item ->
                    when (item) {
                        is SongItem -> {
                            val song = item.toProviderSong()
                            secSongs += song
                            songs += song
                        }
                        is AlbumItem -> {
                            val album = mapAlbum(item, songCount = 0)
                            secAlbums += album
                            albums += album
                            if (isNewRelease) newReleases += album
                        }
                        is PlaylistItem -> {
                            val pl = mapPlaylist(item, tracks = 0)
                            secPlaylists += pl
                            playlists += pl
                        }
                        is ArtistItem -> {
                            val art = ProviderArtist(
                                providerId = item.id,
                                name = item.title,
                                artworkUrl = item.thumbnail.resize(600, 600)
                            )
                            secArtists += art
                        }
                    }
                }

                val homeSection = YouTubeHomeSection(
                    title = rawTitle,
                    subtitle = section.label,
                    songs = secSongs.distinctBy { it.providerId },
                    albums = secAlbums.distinctBy { it.providerId },
                    playlists = secPlaylists.distinctBy { it.providerId },
                    artists = secArtists.distinctBy { it.providerId }
                )
                if (homeSection.isNotEmpty) {
                    sections += homeSection
                }
            }
        }

        return HomeBundle(
            songs = songs.distinctBy { it.providerId },
            albums = albums.distinctBy { it.providerId },
            newReleases = newReleases.distinctBy { it.providerId },
            playlists = playlists.distinctBy { it.providerId },
            sections = sections.distinctBy { it.title.lowercase(Locale.ROOT) }
        )
    }

    suspend fun getExplore(): Result<ExploreBundle> = withContext(Dispatchers.IO) {
        runCatching {
            ensureVisitorData()
            val exploreResult = com.zionhuang.innertube.YouTube.explore().getOrNull()
            val newReleases = exploreResult?.newReleaseAlbums?.map { mapAlbum(it, 0) }.orEmpty()
            val moods = exploreResult?.moodAndGenres?.mapNotNull { item ->
                val bId = item.endpoint.browseId ?: return@mapNotNull null
                MoodCategory(
                    title = item.title,
                    stripeColor = item.stripeColor,
                    browseId = bId,
                    params = item.endpoint.params
                )
            }.orEmpty()

            // Resolve YouTube Music's maintained India chart playlist so rank, artwork and click
            // targets all come from one live source instead of an unordered text search.
            val chartPlaylist = searchPlaylists("Top 100 Songs India", limit = 12)
                .getOrElse { emptyList() }
                .sortedWith(
                    compareByDescending<ProviderPlaylist> {
                        it.name.contains("top 100", ignoreCase = true) &&
                            it.name.contains("india", ignoreCase = true)
                    }.thenByDescending {
                        it.owner?.contains("youtube", ignoreCase = true) == true
                    }
                )
                .firstOrNull()
            val chartsSongs = chartPlaylist
                ?.let { getPlaylistSongs(it.providerId, limit = 50).getOrNull() }
                .orEmpty()
                .ifEmpty {
                    searchSongs("Trending India Top Songs", limit = 30).getOrElse { emptyList() }
                }
            val podcastPlaylists = searchPlaylists("Podcasts", limit = 15).getOrElse { emptyList() }

            ExploreBundle(
                newReleases = newReleases,
                moodsAndGenres = moods,
                charts = chartsSongs,
                podcasts = podcastPlaylists
            )
        }
    }

    private fun mapArtistPage(page: ArtistPage): ArtistBundle {
        val songs = mutableListOf<ProviderSong>()
        val albums = mutableListOf<ProviderAlbum>()
        page.sections.forEach { section ->
            val title = section.title.lowercase(Locale.ROOT)
            section.items.forEach { item ->
                when (item) {
                    is SongItem -> {
                        // "Videos" are music videos; they are still playable audio but the
                        // album/artist shelves are the better top-tracks source.
                        val isExcluded = title.contains("featured") || title.contains("fan") || title.contains("similar") || title.contains("video")
                        if (!isExcluded) songs += item.toProviderSong()
                    }
                    is AlbumItem -> {
                        val isExcluded = title.contains("featured") || title.contains("fan") || title.contains("similar") || title.contains("video")
                        if (!isExcluded) albums += mapAlbum(item, songCount = 0)
                    }
                    else -> Unit
                }
            }
        }

        val artist = ProviderArtist(
            providerId = page.artist.id,
            name = page.artist.title,
            artworkUrl = page.artist.thumbnail.resize(600, 600),
            songCount = songs.distinctBy { it.providerId }.size,
            albumCount = albums.distinctBy { it.providerId }.size,
            description = page.description
                ?: page.descriptionParts.joinToString("\n") { it.text }.takeIf { it.isNotBlank() }
        )

        return ArtistBundle(
            artist = artist,
            songs = songs.distinctBy { it.providerId },
            albums = albums.distinctBy { it.providerId }
        )
    }

    private fun mapAlbum(item: AlbumItem, songCount: Int): ProviderAlbum = ProviderAlbum(
        providerId = item.browseId,
        title = item.title,
        artist = item.artists.orEmpty().joinToString(", ") { it.name }
            .ifBlank { "Unknown Artist" },
        artworkUrl = item.thumbnail.resize(600, 600),
        songCount = songCount,
        year = item.year
    )

    private fun mapArtist(item: ArtistItem): ProviderArtist = ProviderArtist(
        providerId = item.id,
        name = item.title,
        artworkUrl = item.thumbnail.resize(600, 600)
    )

    private fun mapPlaylist(item: PlaylistItem, tracks: Int): ProviderPlaylist = ProviderPlaylist(
        providerId = item.id,
        name = item.title,
        description = null,
        artworkUrl = item.thumbnail.resize(600, 600),
        songCount = tracks.takeIf { it > 0 } ?: parseSongCount(item.songCountText),
        owner = item.author?.name,
        isPublic = true
    )

    private fun SongItem.toProviderSong(isFavorite: Boolean = false): ProviderSong {
        val resolvedAlbum = album?.name?.takeIf { it.isNotBlank() }
            ?: songAlbumCache[id]
            ?: ""
        val resolvedAlbumId = album?.id?.takeIf { it.isNotBlank() }
            ?: songAlbumIdCache[id]
        val meaningfulArtists = artists.filter { LosslessTrackMatcher.isMeaningfulArtist(it.name) }
        return ProviderSong(
            providerId = id,
            title = title
                .replace(Regex("(?i)\\[official\\s*(music)?\\s*video\\]"), "")
                .replace(Regex("(?i)\\(official\\s*(music)?\\s*video\\)"), "")
                .replace(Regex("(?i)\\(official\\s*audio\\)"), "")
                .replace(Regex("(?i)\\[official\\s*audio\\]"), "")
                .replace(Regex("(?i)\\(lyric\\s*video\\)"), "")
                .replace(Regex("(?i)\\[lyric\\s*video\\]"), "")
                .replace(Regex("(?i)\\(visualizer\\)"), "")
                .replace(Regex("(?i)\\[visualizer\\]"), "")
                .replace(Regex("(?i)\\(audio\\)"), "")
                .replace(Regex("(?i)\\[audio\\]"), "")
                .trim()
                .ifBlank { title },
            artist = meaningfulArtists.joinToString(", ") { it.name },
            artistNames = meaningfulArtists.map { it.name }.filter { it.isNotBlank() }.distinct(),
            album = resolvedAlbum,
            durationMs = (duration ?: 0).toLong() * 1000L,
            artworkUrl = thumbnail.resize(600, 600) ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            albumId = resolvedAlbumId,
            albumArtist = meaningfulArtists.firstOrNull()?.name,
            trackNumber = null,
            year = null,
            isFavorite = isFavorite
        )
    }

    /**
     * Resolves authoritative track metadata (real artist, album, duration, artwork) for a single
     * YouTube Music videoId using watch-next and player endpoints. Used for two-row home cards
     * ("Listen again") that omit artists/durations or carry type badges instead of credits.
     */
    suspend fun resolveSongDetails(videoId: String): ProviderSong? = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext null
        resolvedSongDetailsCache[videoId]?.let { cached ->
            if (LosslessTrackMatcher.isMeaningfulArtist(cached.artist) && cached.durationMs > 0L) {
                return@withContext cached
            }
        }
        try {
            ensureVisitorData()
            val nextResult = YouTube.next(WatchEndpoint(videoId = videoId)).getOrNull()
            val nextSong = nextResult?.items?.let { items ->
                items.firstOrNull { it.id == videoId }
                    ?: nextResult.currentIndex?.let { idx -> items.getOrNull(idx) }
                    ?: items.firstOrNull()
            }?.also { song ->
                song.album?.let { alb ->
                    if (alb.name.isNotBlank()) songAlbumCache[videoId] = alb.name
                    if (alb.id.isNotBlank()) songAlbumIdCache[videoId] = alb.id
                }
            }?.toProviderSong()

            if (nextSong != null &&
                LosslessTrackMatcher.isMeaningfulArtist(nextSong.artist) &&
                nextSong.durationMs > 0L
            ) {
                resolvedSongDetailsCache[videoId] = nextSong
                return@withContext nextSong
            }

            val playerDetails = YouTube.player(
                videoId = videoId,
                client = YouTubeClient.IOS,
                visitorData = YouTube.visitorData,
                hlOverride = "en"
            ).getOrNull()?.videoDetails

            val playerArtist = playerDetails?.author
                ?.removeSuffix(" - Topic")
                ?.trim()
                ?.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
            val playerDurationMs = playerDetails?.lengthSeconds?.toLongOrNull()?.times(1000L) ?: 0L
            val playerThumb = playerDetails?.thumbnail?.thumbnails?.lastOrNull()?.url?.resize(600, 600)

            val mergedFromPlayer = when {
                nextSong != null -> nextSong.copy(
                    artist = nextSong.artist.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                        ?: playerArtist.orEmpty(),
                    artistNames = nextSong.artistNames.ifEmpty {
                        listOfNotNull(playerArtist)
                    },
                    durationMs = nextSong.durationMs.takeIf { it > 0L } ?: playerDurationMs,
                    artworkUrl = nextSong.artworkUrl ?: playerThumb ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                )
                playerDetails != null && !playerArtist.isNullOrBlank() -> ProviderSong(
                    providerId = videoId,
                    title = playerDetails.title.trim().ifBlank { nextSong?.title.orEmpty() },
                    artist = playerArtist,
                    artistNames = listOf(playerArtist),
                    album = songAlbumCache[videoId].orEmpty(),
                    durationMs = playerDurationMs,
                    artworkUrl = playerThumb ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    albumId = songAlbumIdCache[videoId],
                    albumArtist = playerArtist,
                    trackNumber = null,
                    year = null,
                    isFavorite = false
                )
                else -> nextSong
            }

            if (mergedFromPlayer != null && LosslessTrackMatcher.isMeaningfulArtist(mergedFromPlayer.artist)) {
                resolvedSongDetailsCache[videoId] = mergedFromPlayer
                return@withContext mergedFromPlayer
            }

            val exactSearch = YouTube.search(videoId, YouTube.SearchFilter.FILTER_SONG).getOrNull()
                ?.items
                ?.filterIsInstance<SongItem>()
                ?.firstOrNull { it.id == videoId }
                ?.toProviderSong()
            if (exactSearch != null && LosslessTrackMatcher.isMeaningfulArtist(exactSearch.artist)) {
                resolvedSongDetailsCache[videoId] = exactSearch
                return@withContext exactSearch
            }

            mergedFromPlayer
        } catch (e: Exception) {
            Log.w(TAG, "Failed to resolve details for $videoId", e)
            null
        }
    }

    private suspend fun hydrateIncompleteHomeSongs(bundle: HomeBundle): HomeBundle {
        val incompleteIds = (bundle.songs + bundle.sections.flatMap { it.songs })
            .asSequence()
            .filter {
                !LosslessTrackMatcher.isMeaningfulArtist(it.artist) ||
                    it.durationMs <= 0L ||
                    it.artworkUrl.isNullOrBlank()
            }
            .map { it.providerId }
            .distinct()
            .take(64)
            .toList()
        if (incompleteIds.isEmpty()) return bundle

        val hydratedById = HashMap<String, ProviderSong>(incompleteIds.size)
        val semaphore = kotlinx.coroutines.sync.Semaphore(6)
        withTimeoutOrNull(8_000L) {
            coroutineScope {
                incompleteIds.map { id ->
                    async(Dispatchers.IO) {
                        semaphore.acquire()
                        try {
                            resolveSongDetails(id)?.let { resolved ->
                                synchronized(hydratedById) {
                                    hydratedById[id] = resolved
                                }
                            }
                        } finally {
                            semaphore.release()
                        }
                    }
                }.awaitAll()
            }
        }
        if (hydratedById.isEmpty()) return bundle

        fun ProviderSong.mergeResolved(): ProviderSong {
            val resolved = hydratedById[providerId] ?: return this
            return copy(
                title = resolved.title.ifBlank { title },
                artist = resolved.artist.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                    ?: artist.takeIf { LosslessTrackMatcher.isMeaningfulArtist(it) }
                    .orEmpty(),
                artistNames = resolved.artistNames.ifEmpty { artistNames },
                album = resolved.album.ifBlank { album },
                albumId = resolved.albumId ?: albumId,
                albumArtist = resolved.albumArtist ?: albumArtist,
                durationMs = durationMs.takeIf { it > 0L } ?: resolved.durationMs,
                artworkUrl = resolved.artworkUrl?.takeIf { it.isNotBlank() } ?: artworkUrl
            )
        }

        return bundle.copy(
            songs = bundle.songs.map { it.mergeResolved() },
            sections = bundle.sections.map { section ->
                section.copy(songs = section.songs.map { it.mergeResolved() })
            }
        )
    }

    private fun parseSongCount(text: String?): Int {
        if (text.isNullOrBlank()) return 0
        val digits = text.replace(",", "").replace(".", "")
            .filter { it.isDigit() }
        return digits.toIntOrNull() ?: 0
    }

    // ---------------------------------------------------------------------------------------
    // Playback URL selection
    // ---------------------------------------------------------------------------------------

    private fun selectFormat(
        formats: List<com.zionhuang.innertube.models.response.PlayerResponse.StreamingData.Format>,
        policy: QualityPolicy
    ): com.zionhuang.innertube.models.response.PlayerResponse.StreamingData.Format? {
        if (formats.isEmpty()) return null
        val audio = formats.filter { !it.url.isNullOrBlank() }
        if (audio.isEmpty()) return null

        return when (policy) {
            QualityPolicy.LOW -> {
                // Low is deliberately the least-bandwidth playable audio returned by the
                // provider. It must not silently select the same 128/160 kbps stream as SQ.
                audio.minByOrNull { it.bitrate }
            }
            QualityPolicy.NORMAL -> {
                audio.firstOrNull { it.itag == 251 }
                    ?: audio.firstOrNull { it.itag == 140 }
                    ?: audio.minByOrNull { abs(it.bitrate - 160_000) }
            }
            QualityPolicy.HIGH -> {
                // Pick the genuinely highest bitrate format returned for this account/client.
                // Premium responses may expose 256 kbps AAC while regular responses commonly
                // top out at 160 kbps Opus or 128 kbps AAC.
                audio.maxByOrNull { it.bitrate }
            }
            QualityPolicy.LOSSLESS -> {
                // Never relabel AAC/Opus as lossless. Keep this guard even though the UI rejects
                // Lossless for YouTube Music, so future call sites cannot silently downgrade.
                audio.filter { format ->
                    format.mimeType.contains("flac", ignoreCase = true) ||
                        format.mimeType.contains("alac", ignoreCase = true) ||
                        format.mimeType.contains("wav", ignoreCase = true)
                }.maxByOrNull { it.bitrate }
            }
        }
    }

    private fun isBetterFormat(
        candidate: com.zionhuang.innertube.models.response.PlayerResponse.StreamingData.Format,
        current: com.zionhuang.innertube.models.response.PlayerResponse.StreamingData.Format,
        policy: QualityPolicy
    ): Boolean = when (policy) {
        QualityPolicy.LOW -> candidate.bitrate < current.bitrate
        QualityPolicy.NORMAL -> abs(candidate.bitrate - 160_000) < abs(current.bitrate - 160_000)
        QualityPolicy.HIGH, QualityPolicy.LOSSLESS -> candidate.bitrate > current.bitrate
    }

    private fun qualityPolicy(quality: String): QualityPolicy = when (quality.uppercase(Locale.ROOT)) {
        "LOW" -> QualityPolicy.LOW
        "NORMAL" -> QualityPolicy.NORMAL
        "LOSSLESS" -> QualityPolicy.LOSSLESS
        else -> QualityPolicy.HIGH
    }

    private suspend fun ensureVisitorData() {
        ensureVisitorDataLocked()
    }

    /**
     * Caller must hold [authMutex] (or be running before the client is shared). This only
     * guarantees a visitor id; it deliberately does not change the account mode, so a browse
     * call can never silently mark YouTube Music as connected.
     */
    private suspend fun ensureVisitorDataLocked(): String {
        if (YouTube.visitorData.isNullOrBlank()) {
            val stored = prefs.getString(KEY_VISITOR_DATA, null)
            if (!stored.isNullOrBlank()) {
                YouTube.visitorData = stored
            }
        }
        if (YouTube.visitorData.isNullOrBlank()) {
            val fresh = YouTube.visitorData().getOrElse { error ->
                throw IOException(
                    "YouTube Music is not reachable right now. Check the connection and try again.",
                    error
                )
            }
            YouTube.visitorData = fresh
            prefs.edit().putString(KEY_VISITOR_DATA, fresh).apply()
        }
        return YouTube.visitorData.orEmpty()
    }

    /**
     * Restores the last explicit choice. A visitor id alone is never treated as a connection:
     * only a saved ANONYMOUS/SIGNED_IN mode enables browsing, which keeps old installs and
     * partially-written preferences from showing a false "connected" state.
     */
    private fun restorePersistedAccount() {
        val mode = prefs.getString(KEY_MODE, null)
        val storedVisitor = prefs.getString(KEY_VISITOR_DATA, null)
        if (!storedVisitor.isNullOrBlank()) {
            YouTube.visitorData = storedVisitor
        }
        when (mode) {
            MODE_SIGNED_IN -> {
                val cookie = prefs.getString(KEY_COOKIE, null)
                if (cookie.isNullOrBlank()) {
                    // The cookie was cleared or never written; fall back to the account choice.
                    prefs.edit()
                        .remove(KEY_MODE)
                        .remove(KEY_COOKIE)
                        .remove(KEY_ACCOUNT_NAME)
                        .remove(KEY_ACCOUNT_EMAIL)
                        .remove(KEY_ACCOUNT_HANDLE)
                        .remove(KEY_ACCOUNT_AVATAR)
                        .apply()
                    YouTube.cookie = null
                    YouTube.useLoginForBrowse = false
                    _account.value = YouTubeMusicAccount()
                } else {
                    YouTube.cookie = cookie
                    YouTube.useLoginForBrowse = true
                    _account.value = YouTubeMusicAccount(
                        mode = YouTubeMusicAccountMode.SIGNED_IN,
                        displayName = prefs.getString(KEY_ACCOUNT_NAME, null),
                        email = prefs.getString(KEY_ACCOUNT_EMAIL, null)?.takeIf { it.isNotBlank() },
                        channelHandle = prefs.getString(KEY_ACCOUNT_HANDLE, null)
                            ?.takeIf { it.isNotBlank() },
                        avatarUrl = prefs.getString(KEY_ACCOUNT_AVATAR, null)
                            ?.takeIf { it.isNotBlank() }
                    )
                }
            }
            MODE_ANONYMOUS -> {
                YouTube.cookie = null
                YouTube.useLoginForBrowse = false
                _account.value = YouTubeMusicAccount(YouTubeMusicAccountMode.ANONYMOUS)
            }
            else -> {
                YouTube.cookie = null
                YouTube.useLoginForBrowse = false
                _account.value = YouTubeMusicAccount()
            }
        }
    }

    private fun configureLocale() {
        val locale = Locale.getDefault()
        val gl = locale.country.takeIf { it.length == 2 } ?: "US"
        val hl = locale.toLanguageTag().takeIf { it.isNotBlank() } ?: "en"
        YouTube.locale = YouTubeLocale(gl = gl, hl = hl)
    }

    data class SearchBundle(
        val songs: List<ProviderSong> = emptyList(),
        val albums: List<ProviderAlbum> = emptyList(),
        val artists: List<ProviderArtist> = emptyList(),
        val playlists: List<ProviderPlaylist> = emptyList()
    )

    data class YouTubeHomeSection(
        val title: String,
        val subtitle: String? = null,
        val songs: List<ProviderSong> = emptyList(),
        val albums: List<ProviderAlbum> = emptyList(),
        val playlists: List<ProviderPlaylist> = emptyList(),
        val artists: List<ProviderArtist> = emptyList()
    ) {
        val isNotEmpty: Boolean
            get() = songs.isNotEmpty() || albums.isNotEmpty() || playlists.isNotEmpty() || artists.isNotEmpty()
    }

    data class MoodCategory(
        val title: String,
        val stripeColor: Long,
        val browseId: String,
        val params: String? = null
    )

    data class ExploreBundle(
        val newReleases: List<ProviderAlbum> = emptyList(),
        val moodsAndGenres: List<MoodCategory> = emptyList(),
        val charts: List<ProviderSong> = emptyList(),
        val podcasts: List<ProviderPlaylist> = emptyList()
    )

    data class HomeBundle(
        val songs: List<ProviderSong> = emptyList(),
        val albums: List<ProviderAlbum> = emptyList(),
        val newReleases: List<ProviderAlbum> = emptyList(),
        val playlists: List<ProviderPlaylist> = emptyList(),
        val sections: List<YouTubeHomeSection> = emptyList()
    )

    data class ArtistBundle(
        val artist: ProviderArtist,
        val songs: List<ProviderSong>,
        val albums: List<ProviderAlbum>
    )

    private enum class QualityPolicy { LOW, NORMAL, HIGH, LOSSLESS }

    private data class StreamAttempt(
        val client: YouTubeClient,
        val format: com.zionhuang.innertube.models.response.PlayerResponse.StreamingData.Format? = null,
        val reason: String? = null,
        val visitorData: String? = null
    )

    private fun isFullTrackClient(client: YouTubeClient): Boolean =
        !client.useWebPoTokens && client.clientName == "VISIONOS"

    private fun clientKey(client: YouTubeClient): String =
        "${client.clientName}_${client.clientVersion}_${client.userAgent.hashCode()}"

    private data class CachedHome(val bundle: HomeBundle, val at: Long)
    private data class CachedSearch(val query: String, val bundle: SearchBundle, val at: Long)

    data class ResolvedFormatMetadata(
        val bitrate: Int,
        val sampleRate: Int,
        val codec: String,
        val itag: Int,
        val userAgent: String = YouTubeClient.USER_AGENT_VISIONOS,
        val clientName: String = "VISIONOS"
    )

    suspend fun getLyrics(videoId: String): String? = withContext(Dispatchers.IO) {
        try {
            // 1. Priority 1: Fetch synchronized timestamped lyrics (LRC format) via YouTube transcript
            val transcriptResult = YouTube.transcript(videoId).getOrNull()
            if (!transcriptResult.isNullOrBlank()) {
                Log.d(TAG, "Fetched synchronized timestamped YouTube lyrics for $videoId")
                return@withContext transcriptResult
            }

            // 2. Priority 2: Fall back to static lyrics if timed transcript is not available
            val nextResult = YouTube.next(WatchEndpoint(videoId = videoId)).getOrNull()
            val lyricsEndpoint = nextResult?.lyricsEndpoint
            if (lyricsEndpoint != null) {
                val text = YouTube.lyrics(lyricsEndpoint).getOrNull()
                if (!text.isNullOrBlank()) {
                    Log.d(TAG, "Fetched static YouTube Music lyrics for $videoId (${text.length} chars)")
                    return@withContext text
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch YouTube Music lyrics for $videoId", e)
        }
        null
    }

    companion object {
        private const val TAG = "YouTubeMusicClient"
        val streamFormatCache = java.util.concurrent.ConcurrentHashMap<String, ResolvedFormatMetadata>()

        fun getCachedFormat(videoId: String): ResolvedFormatMetadata? = streamFormatCache[videoId]
        private const val PREFS_NAME = "vybe_youtube_music"
        private const val KEY_VISITOR_DATA = "visitor_data"
        private const val KEY_MODE = "account_mode"
        private const val KEY_COOKIE = "account_cookie"
        private const val KEY_ACCOUNT_NAME = "account_name"
        private const val KEY_ACCOUNT_EMAIL = "account_email"
        private const val KEY_ACCOUNT_HANDLE = "account_handle"
        private const val KEY_ACCOUNT_AVATAR = "account_avatar"
        private const val MODE_ANONYMOUS = "anonymous"
        private const val MODE_SIGNED_IN = "signed_in"
        private const val SEARCH_CACHE_MS = 90_000L
        private const val PLAYER_CLIENT_TIMEOUT_MS = 6_500L
        private const val HOME_CACHE_MS = 5 * 60_000L
        private const val HOME_MAX_CONTINUATIONS = 3
        val songAlbumCache = java.util.concurrent.ConcurrentHashMap<String, String>()
        val songAlbumIdCache = java.util.concurrent.ConcurrentHashMap<String, String>()
        val resolvedSongDetailsCache = java.util.concurrent.ConcurrentHashMap<String, ProviderSong>()
    }
}

