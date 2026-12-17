/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import chromahub.rhythm.app.R
import chromahub.rhythm.app.activities.MainActivity
import chromahub.rhythm.app.features.streaming.domain.model.StreamingAlbum
import chromahub.rhythm.app.features.streaming.domain.model.StreamingArtist
import chromahub.rhythm.app.shared.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object ArtistReleaseNotificationManager {

    private const val TAG = "ArtistReleaseNotifier"
    private const val CHANNEL_ID = "vybe_artist_releases"
    private const val CHANNEL_NAME = "Artist New Releases"
    private const val PREFS_NAME = "vybe_artist_release_prefs"
    private const val KEY_NOTIFIED_RELEASES = "notified_release_ids"

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = notificationManager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts when followed and favorite artists release new music"
                    enableLights(true)
                    enableVibration(true)
                }
                notificationManager.createNotificationChannel(channel)
            }
        }
    }

    private val notificationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Check new releases against user's followed or frequently listened artists and notify.
     */
    fun checkAndNotify(
        context: Context,
        newReleases: List<StreamingAlbum>,
        recentSongs: List<Song> = emptyList(),
        followedArtists: List<StreamingArtist> = emptyList()
    ) {
        if (newReleases.isEmpty()) return

        val appContext = context.applicationContext
        ensureNotificationChannel(appContext)

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val notifiedIds = prefs.getStringSet(KEY_NOTIFIED_RELEASES, emptySet())?.toMutableSet() ?: mutableSetOf()

        // 1. Gather all favorite artist names (from recently played songs and followed artists)
        val candidateArtists = mutableSetOf<String>()
        recentSongs.forEach { song ->
            if (song.artist.isNotBlank() && !song.artist.equals("Unknown Artist", ignoreCase = true)) {
                candidateArtists.add(song.artist.trim().lowercase())
            }
        }
        followedArtists.forEach { artist ->
            if (artist.name.isNotBlank()) {
                candidateArtists.add(artist.name.trim().lowercase())
            }
        }

        val pendingReleases = mutableListOf<StreamingAlbum>()

        for (release in newReleases) {
            val releaseId = release.id.ifBlank { "${release.artist}_${release.title}".lowercase() }
            if (notifiedIds.contains(releaseId)) {
                continue
            }

            val releaseArtistLower = release.artist.trim().lowercase()

            // Matches if the user listens to this artist, OR if it's a top trending new release and user has few artists
            val isUserFavorite = candidateArtists.any { candidate ->
                candidate.contains(releaseArtistLower) || releaseArtistLower.contains(candidate)
            }

            // Always notify for matched artists, or notify for high-profile new releases (up to 2 per check)
            if (isUserFavorite || (candidateArtists.isEmpty() && pendingReleases.size < 1)) {
                pendingReleases.add(release)
                notifiedIds.add(releaseId)
                if (pendingReleases.size >= 2) break // Avoid spamming
            }
        }

        if (pendingReleases.isEmpty()) return
        prefs.edit().putStringSet(KEY_NOTIFIED_RELEASES, notifiedIds).apply()

        notificationScope.launch {
            for (release in pendingReleases) {
                val fallbackArtworkUri = release.artworkUri?.takeIf { it.isNotBlank() }
                    ?: followedArtists.firstOrNull {
                        it.name.equals(release.artist, ignoreCase = true)
                    }?.artworkUri
                postNewReleaseNotification(appContext, release, fallbackArtworkUri)
            }
        }
    }

    private fun postNewReleaseNotification(
        context: Context,
        release: StreamingAlbum,
        artworkUri: String?
    ) {
        try {
            val releaseKey = release.id.ifBlank { "${release.artist}_${release.title}" }
            val intent = Intent(context, MainActivity::class.java).apply {
                action = NotificationIntentExtras.ACTION_OPEN_NEW_RELEASE
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(NotificationIntentExtras.EXTRA_NAVIGATE_TO, NotificationIntentExtras.DEST_RELEASE_ALBUM)
                putExtra(NotificationIntentExtras.EXTRA_RELEASE_ALBUM_ID, release.id)
                putExtra(NotificationIntentExtras.EXTRA_RELEASE_ALBUM_TITLE, release.title)
                putExtra(NotificationIntentExtras.EXTRA_RELEASE_ARTIST, release.artist)
                putExtra(NotificationIntentExtras.EXTRA_OPEN_SEARCH_QUERY, "${release.artist} ${release.title}".trim())
                putExtra(NotificationIntentExtras.EXTRA_AUTO_PLAY_NEW_RELEASE, true)
            }

            val pendingIntent = PendingIntent.getActivity(
                context,
                releaseKey.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val title = "${release.artist} released new music"
            val text = "${release.title} • Tap to open in VYBE"
            val artworkBitmap = NotificationArtworkLoader.loadBitmap(context, artworkUri)

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .setBigContentTitle(title)
                        .bigText("${release.artist} just released: ${release.title}. Open and listen in high quality on VYBE.")
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)

            if (artworkBitmap != null) {
                builder.setLargeIcon(artworkBitmap)
            }

            notificationManager.notify(releaseKey.hashCode(), builder.build())
            NotificationInboxRepository.addNotification(
                context = context,
                entry = AppNotificationEntry(
                    id = "release_$releaseKey",
                    title = title,
                    message = "${release.artist} just released: ${release.title}",
                    category = AppNotificationCategory.RELEASE,
                    artworkUri = artworkUri,
                    deepLinkDestination = NotificationIntentExtras.DEST_RELEASE_ALBUM,
                    releaseAlbumId = release.id,
                    releaseAlbumTitle = release.title,
                    releaseArtist = release.artist,
                    openSearchQuery = "${release.artist} ${release.title}".trim(),
                    autoPlay = true
                )
            )
            Log.d(TAG, "Notified new release: ${release.artist} - ${release.title}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post release notification", e)
        }
    }
}
