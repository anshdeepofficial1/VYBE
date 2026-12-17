/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.domain.repository

import chromahub.rhythm.app.core.domain.model.SourceType
import chromahub.rhythm.app.core.domain.repository.MusicRepository
import chromahub.rhythm.app.features.streaming.domain.model.BrowseCategory
import chromahub.rhythm.app.features.streaming.domain.model.StreamingAlbum
import chromahub.rhythm.app.features.streaming.domain.model.StreamingArtist
import chromahub.rhythm.app.features.streaming.domain.model.StreamingExploreBundle
import chromahub.rhythm.app.features.streaming.domain.model.StreamingHomeSection
import chromahub.rhythm.app.features.streaming.domain.model.StreamingPlaylist
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import chromahub.rhythm.app.shared.data.model.LyricsData
import kotlinx.coroutines.flow.Flow

/**
 * Repository interface for streaming music operations.
 * Extends the base MusicRepository with streaming-specific operations.
 */
interface StreamingMusicRepository : MusicRepository {

    companion object {
        /**
         * Most songs a library sync keeps. The catalog is held in memory and cached on disk at
         * roughly 1 KB per song, so this bounds both. A larger library is cut off in album-list
         * order, which is alphabetical by artist.
         */
        const val MAX_LIBRARY_SONGS = 50_000
    }
    
    /**
     * Get the current streaming service source type.
     */
    val currentService: SourceType
    
    /**
     * Check if the user is authenticated with the current service.
     */
    suspend fun isAuthenticated(): Boolean
    
    /**
     * Authenticate with the streaming service.
     * @return True if authentication was successful.
     */
    suspend fun authenticate(): Boolean
    
    /**
     * Log out from the streaming service.
     */
    suspend fun logout()
    
    /**
     * Get personalized recommendations for the user.
     */
    /**
     * Get personalized dynamic home sections (e.g. Quick picks, Speed dial, Community, Albums for you, etc.)
     */
    suspend fun getHomeSections(): List<StreamingHomeSection> = emptyList()

    /** Last successful Home payload restored from the on-device catalog cache. */
    fun getCachedHomeSections(): List<StreamingHomeSection> = emptyList()

    /**
     * Get Explore bundle (New releases, charts, moods, podcasts).
     */
    suspend fun getExplore(): StreamingExploreBundle = StreamingExploreBundle()

    suspend fun getRecommendations(limit: Int = 20): List<StreamingSong>
    
    /**
     * Get new releases.
     */
    suspend fun getNewReleases(limit: Int = 20): List<StreamingAlbum>
    
    /**
     * Get featured/editorial playlists.
     */
    suspend fun getFeaturedPlaylists(limit: Int = 20): List<StreamingPlaylist>

    /**
     * Sync playlists from the active streaming provider.
     */
    suspend fun syncPlaylists(): List<StreamingPlaylist>

    /**
     * Sync artists directly from the active streaming provider.
     */
    suspend fun syncArtists(): List<StreamingArtist>

    /**
     * Sync the provider library catalog so songs, albums, and artists are derived from real track data.
     */
    suspend fun syncCatalog(
        limit: Int = MAX_LIBRARY_SONGS,
        onProgress: ((current: Int, total: Int, songsCount: Int) -> Unit)? = null
    ): List<StreamingSong>

    /**
     * Cheaply checks whether the server library changed since the cached catalog was fetched,
     * i.e. whether [syncCatalog] would fetch it again. Checks once per process; later calls,
     * and services that cannot tell, return false.
     */
    suspend fun isCatalogOutdated(): Boolean
    
    /**
     * Get browse categories/genres.
     */
    suspend fun getBrowseCategories(): List<BrowseCategory>
    
    /**
     * Get playlists for a specific category.
     */
    suspend fun getCategoryPlaylists(categoryId: String, limit: Int = 20): List<StreamingPlaylist>
    
    /**
     * Get top charts.
     */
    suspend fun getTopCharts(limit: Int = 50): List<StreamingSong>
    
    /**
     * Get user's saved/liked songs.
     */
    fun getLikedSongs(): Flow<List<StreamingSong>>
    
    /**
     * Like/save a song.
     */
    suspend fun likeSong(songId: String): Boolean
    
    /**
     * Unlike/unsave a song.
     */
    suspend fun unlikeSong(songId: String): Boolean
    
    /**
     * Check if a song is liked.
     */
    suspend fun isSongLiked(songId: String): Boolean
    
    /**
     * Follow an artist.
     */
    suspend fun followArtist(artistId: String): Boolean
    
    /**
     * Unfollow an artist.
     */
    suspend fun unfollowArtist(artistId: String): Boolean
    
    /**
     * Check if an artist is followed.
     */
    suspend fun isArtistFollowed(artistId: String): Boolean
    
    /**
     * Get followed artists.
     */
    fun getFollowedArtists(): Flow<List<StreamingArtist>>

    /**
     * Build consistent artist ID.
     */
    fun buildArtistId(serviceId: String, artist: String): String
    
    /**
     * Save an album to library.
     */
    suspend fun saveAlbum(albumId: String): Boolean
    
    /**
     * Remove an album from library.
     */
    suspend fun unsaveAlbum(albumId: String): Boolean
    
    /**
     * Get saved albums.
     */
    fun getSavedAlbums(): Flow<List<StreamingAlbum>>
    
    /**
     * Follow/save a playlist.
     */
    suspend fun followPlaylist(playlistId: String): Boolean
    
    /**
     * Unfollow a playlist.
     */
    suspend fun unfollowPlaylist(playlistId: String): Boolean
    
    /**
     * Create a new playlist on the streaming service.
     */
    suspend fun createPlaylist(name: String, description: String? = null, isPublic: Boolean = false): StreamingPlaylist?

    /**
     * Create or import a playlist backed locally inside VYBE's streaming library (used for Spotify imports and providers without write APIs).
     */
    suspend fun importCustomPlaylist(
        name: String,
        ownerName: String? = null,
        artworkUri: String? = null,
        tracks: List<StreamingSong> = emptyList()
    ): StreamingPlaylist? = null

    /**
     * Rename an existing playlist on the streaming service.
     */
    suspend fun renamePlaylist(playlistId: String, newName: String): Boolean

    /**
     * Delete a playlist on the streaming service.
     */
    suspend fun deletePlaylist(playlistId: String): Boolean
    
    /**
     * Add songs to a playlist.
     */
    fun rememberSongs(songs: List<StreamingSong>) = Unit

    suspend fun addSongsToPlaylist(playlistId: String, songIds: List<String>): Boolean
    
    /**
     * Remove songs from a playlist.
     */
    suspend fun removeSongsFromPlaylist(playlistId: String, songIds: List<String>): Boolean
    
    /**
     * Get the streaming URL for a song.
     * May require additional authentication or token refresh.
     */
    suspend fun getStreamingUrl(songId: String): String?

    /** Returns an offline `file://` URI if the song is already downloaded on disk, or null. */
    fun getLocalDownloadedUri(songId: String): String? = null

    /**
     * Tells the resolver that the URL/provider selected for [songId] failed during playback.
     * Implementations may invalidate short-lived links and temporarily move to the next source.
     */
    fun reportStreamingFailure(songId: String) = Unit

    /**
     * Forget every resolved provider and short-lived URL for [songId]. The next playback must run
     * the normal quality/provider ladder again instead of reusing a previous low-quality match.
     */
    fun forceRefreshStreamingSource(songId: String) = Unit

    /**
     * Refetches both track metadata (title, artist, album, duration, artwork) and resolves the best
     * available playable stream from the provider ladder again.
     */
    suspend fun refetchSongDetailsAndSource(songId: String): StreamingSong? = null

    /**
     * Verifies Qobuz credentials live before saving them in Settings.
     */
    suspend fun testQobuzConnection(
        appId: String,
        appSecret: String,
        userAuthToken: String
    ): Result<String> = Result.failure(UnsupportedOperationException("Not supported"))
    
    /**
     * Get related/similar tracks for a song.
     */
    suspend fun getRelatedTracks(songId: String, limit: Int = 20): List<StreamingSong>
    
    /**
     * Get an artist's top tracks.
     */
    suspend fun getArtistTopTracks(artistId: String, limit: Int = 10): List<StreamingSong>
    
    /**
     * Get an artist's albums.
     */
    suspend fun getArtistAlbums(artistId: String): List<StreamingAlbum>
    
    /**
     * Get related artists.
     */
    suspend fun getRelatedArtists(artistId: String, limit: Int = 10): List<StreamingArtist>
    
    /**
     * Download a song for offline playback.
     */
    suspend fun downloadSong(songId: String): Boolean

    /**
     * Download a song with metadata for offline playback.
     */
    suspend fun downloadSong(song: StreamingSong): Boolean = downloadSong(song.id)
    
    /**
     * Remove a downloaded song.
     */
    suspend fun removeDownload(songId: String): Boolean
    
    /**
     * Check if a song is downloaded.
     */
    suspend fun isDownloaded(songId: String): Boolean

    /**
     * Returns the last recorded failure reason for a song download attempt, if any.
     */
    fun getLastDownloadError(songId: String): String? = null
    
    /**
     * Get all downloaded songs.
     */
    fun getDownloadedSongs(): Flow<List<StreamingSong>>

    /**
     * Active download progress per song ID (`0f..1f`, or `-1f` while connecting/resolving).
     */
    fun getDownloadProgress(): Flow<Map<String, Float>> = kotlinx.coroutines.flow.flowOf(emptyMap())

    /**
     * Songs whose audio has already been fetched at least once and can start instantly.
     */
    fun getCachedSongs(): Flow<List<StreamingSong>>
    
    /**
     * Get random songs from the service.
     */
    suspend fun getRandomSongs(limit: Int = 50): List<StreamingSong>

    /**
     * Get an album's tracks.
     */
    suspend fun getAlbumSongs(albumId: String): List<StreamingSong>
    
    /**
     * Get album list with optional type filtering.
     * @param type Type of album list: "newest", "recent", "random", "alphabetical", "frequent"
     */
    suspend fun getAlbumList(type: String = "newest", limit: Int = 50): List<StreamingAlbum>

    /**
     * Report that playback has started (scrobbling/now playing)
     */
    suspend fun reportPlaybackStart(songId: String): Boolean

    /**
     * Report that playback has stopped (scrobbling)
     */
    suspend fun reportPlaybackStop(songId: String, positionMs: Long): Boolean

    /**
     * Report playback progress (scrobbling/now playing progress).
     */
    suspend fun reportPlaybackProgress(songId: String, positionMs: Long, isPaused: Boolean = false): Boolean = false

    /**
     * Get lyrics for a song from the active streaming service.
     */
    suspend fun getLyrics(songId: String, artist: String? = null, title: String? = null): LyricsData?

    /**
     * Checks if there is a cached catalog available on disk or in memory for the given service.
     */
    fun hasCachedCatalog(serviceId: String? = null): Boolean

    /**
     * Suspends until the catalog cache has been loaded from disk (in the background) at start-up.
     */
    suspend fun awaitCatalogCacheLoaded()
}
