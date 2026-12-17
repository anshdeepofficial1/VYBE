/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure intent payload keys and resolved deep-link targets for notifications and launcher shortcuts.
 */
object NotificationIntentExtras {
    const val EXTRA_NAVIGATE_TO = "navigate_to"
    const val EXTRA_OPEN_SEARCH_QUERY = "open_search_query"
    const val EXTRA_AUTO_PLAY_NEW_RELEASE = "auto_play_new_release"
    const val EXTRA_RELEASE_ALBUM_ID = "release_album_id"
    const val EXTRA_RELEASE_ALBUM_TITLE = "release_album_title"
    const val EXTRA_RELEASE_ARTIST = "release_artist"
    const val EXTRA_STREAMING_SERVICE_ID = "streaming_service_id"
    const val EXTRA_OPEN_PLAYER = "OPEN_PLAYER"
    const val EXTRA_OPEN_QUEUE = "OPEN_QUEUE"

    const val DEST_RELEASE_ALBUM = "release_album"
    const val DEST_LIBRARY = "library"
    const val DEST_UPDATES = "updates"
    const val DEST_STREAMING = "streaming"
    const val DEST_STREAMING_SETUP = "streaming_setup"
    const val DEST_SEARCH = "search"
    const val DEST_PLAYER = "player"

    const val ACTION_OPEN_NEW_RELEASE = "chromahub.rhythm.app.action.OPEN_NEW_RELEASE"
    const val ACTION_PLAY_RECOGNIZED_SONG = "chromahub.rhythm.app.action.PLAY_RECOGNIZED_SONG"
    const val ACTION_SEARCH_RECOGNIZED_SONG = "chromahub.rhythm.app.action.SEARCH_RECOGNIZED_SONG"
}

sealed interface NotificationDeepLinkTarget {
    data class OpenPlayer(val openQueue: Boolean = false) : NotificationDeepLinkTarget

    data class ReleaseAlbum(
        val albumId: String,
        val albumTitle: String,
        val artist: String,
        val searchQuery: String,
        val autoPlay: Boolean
    ) : NotificationDeepLinkTarget

    data object OpenLibraryDownloaded : NotificationDeepLinkTarget

    data object OpenUpdates : NotificationDeepLinkTarget

    data object OpenStreamingSettings : NotificationDeepLinkTarget

    data class OpenStreamingSetup(val serviceId: String = "") : NotificationDeepLinkTarget

    data class OpenSearch(
        val query: String,
        val autoPlay: Boolean = false
    ) : NotificationDeepLinkTarget
}

data class PendingNotificationNavigation(
    val id: Long,
    val target: NotificationDeepLinkTarget
)

/**
 * Coordinates one-shot navigation requests dispatched from [android.app.Activity.onCreate] or
 * [android.app.Activity.onNewIntent] into the active Compose navigation tree.
 */
object NotificationDeepLinkCoordinator {
    private val nextId = AtomicLong(1L)
    private val _pending = MutableStateFlow<PendingNotificationNavigation?>(null)
    val pending: StateFlow<PendingNotificationNavigation?> = _pending.asStateFlow()

    fun emit(target: NotificationDeepLinkTarget) {
        _pending.value = PendingNotificationNavigation(
            id = nextId.getAndIncrement(),
            target = target
        )
    }

    fun consume(id: Long): NotificationDeepLinkTarget? {
        val current = _pending.value ?: return null
        if (current.id != id) return null
        _pending.value = null
        return current.target
    }

    fun clear() {
        _pending.value = null
    }
}

/**
 * Pure, Robolectric/JVM-friendly parser for notification & external shortcut intents.
 */
object NotificationIntentParser {

    fun parseData(
        action: String?,
        navigateTo: String?,
        releaseAlbumId: String?,
        releaseAlbumTitle: String?,
        releaseArtist: String?,
        openSearchQuery: String?,
        autoPlayNewRelease: Boolean,
        streamingServiceId: String?,
        openPlayer: Boolean,
        openQueue: Boolean
    ): NotificationDeepLinkTarget? {
        val dest = navigateTo?.trim()?.lowercase().orEmpty()
        val albumId = releaseAlbumId?.trim().orEmpty()
        val albumTitle = releaseAlbumTitle?.trim().orEmpty()
        val artist = releaseArtist?.trim().orEmpty()
        val query = openSearchQuery?.trim().orEmpty()

        if (dest == NotificationIntentExtras.DEST_RELEASE_ALBUM ||
            action == NotificationIntentExtras.ACTION_OPEN_NEW_RELEASE ||
            albumId.isNotBlank() ||
            (query.isNotBlank() && autoPlayNewRelease)
        ) {
            return NotificationDeepLinkTarget.ReleaseAlbum(
                albumId = albumId,
                albumTitle = albumTitle,
                artist = artist,
                searchQuery = query.ifBlank { listOf(artist, albumTitle).filter { it.isNotBlank() }.joinToString(" ") },
                autoPlay = autoPlayNewRelease
            )
        }

        when (dest) {
            NotificationIntentExtras.DEST_LIBRARY -> return NotificationDeepLinkTarget.OpenLibraryDownloaded
            NotificationIntentExtras.DEST_UPDATES -> return NotificationDeepLinkTarget.OpenUpdates
            NotificationIntentExtras.DEST_STREAMING -> return NotificationDeepLinkTarget.OpenStreamingSettings
            NotificationIntentExtras.DEST_STREAMING_SETUP -> {
                return NotificationDeepLinkTarget.OpenStreamingSetup(streamingServiceId?.trim().orEmpty())
            }
            NotificationIntentExtras.DEST_PLAYER -> return NotificationDeepLinkTarget.OpenPlayer(openQueue = openQueue)
            NotificationIntentExtras.DEST_SEARCH -> {
                if (query.isNotBlank()) {
                    return NotificationDeepLinkTarget.OpenSearch(query = query, autoPlay = autoPlayNewRelease)
                }
            }
        }

        if (query.isNotBlank()) {
            return NotificationDeepLinkTarget.OpenSearch(query = query, autoPlay = autoPlayNewRelease)
        }

        if (openPlayer || openQueue) {
            return NotificationDeepLinkTarget.OpenPlayer(openQueue = openQueue)
        }

        return null
    }

    fun parseIntent(intent: Intent?): NotificationDeepLinkTarget? {
        if (intent == null) return null
        return parseData(
            action = intent.action,
            navigateTo = intent.getStringExtra(NotificationIntentExtras.EXTRA_NAVIGATE_TO),
            releaseAlbumId = intent.getStringExtra(NotificationIntentExtras.EXTRA_RELEASE_ALBUM_ID),
            releaseAlbumTitle = intent.getStringExtra(NotificationIntentExtras.EXTRA_RELEASE_ALBUM_TITLE),
            releaseArtist = intent.getStringExtra(NotificationIntentExtras.EXTRA_RELEASE_ARTIST),
            openSearchQuery = intent.getStringExtra(NotificationIntentExtras.EXTRA_OPEN_SEARCH_QUERY),
            autoPlayNewRelease = intent.getBooleanExtra(NotificationIntentExtras.EXTRA_AUTO_PLAY_NEW_RELEASE, false),
            streamingServiceId = intent.getStringExtra(NotificationIntentExtras.EXTRA_STREAMING_SERVICE_ID),
            openPlayer = intent.getBooleanExtra(NotificationIntentExtras.EXTRA_OPEN_PLAYER, false),
            openQueue = intent.getBooleanExtra(NotificationIntentExtras.EXTRA_OPEN_QUEUE, false)
        )
    }

    fun hasNotificationRoutingExtras(intent: Intent?): Boolean {
        if (intent == null) return false
        return intent.action == NotificationIntentExtras.ACTION_OPEN_NEW_RELEASE ||
            intent.hasExtra(NotificationIntentExtras.EXTRA_NAVIGATE_TO) ||
            intent.hasExtra(NotificationIntentExtras.EXTRA_OPEN_SEARCH_QUERY) ||
            intent.hasExtra(NotificationIntentExtras.EXTRA_RELEASE_ALBUM_ID) ||
            intent.getBooleanExtra(NotificationIntentExtras.EXTRA_OPEN_PLAYER, false) ||
            intent.getBooleanExtra(NotificationIntentExtras.EXTRA_OPEN_QUEUE, false)
    }
}
