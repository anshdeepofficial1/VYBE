/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.worker

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import chromahub.rhythm.app.core.utils.NetworkUtils
import chromahub.rhythm.app.features.streaming.di.StreamingMusicModule
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.data.repository.PlaybackStatsRepository
import chromahub.rhythm.app.util.ArtistReleaseNotificationManager
import chromahub.rhythm.app.util.ReleaseNotificationFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Periodically checks for new releases from the user's followed and genuinely listened
 * artists while the app is closed or backgrounded, without spamming old or unrelated drops.
 */
class ArtistReleaseWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    companion object {
        private const val TAG = "ArtistReleaseWorker"
        const val WORK_NAME = "vybe_artist_release_monitor"

        fun schedulePeriodic(context: Context) {
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val request = PeriodicWorkRequestBuilder<ArtistReleaseWorker>(
                    3, TimeUnit.HOURS,
                    30, TimeUnit.MINUTES
                )
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request
                )
                Log.d(TAG, "Scheduled periodic artist release check (every 3h)")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to schedule ArtistReleaseWorker", e)
            }
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val appSettings = AppSettings.getInstance(applicationContext)
            if (!appSettings.streamingNotificationsEnabled.value) return@withContext Result.success()
            if (appSettings.offlineMode.value) return@withContext Result.success()
            if (!NetworkUtils.canStream(applicationContext, appSettings.allowCellularStreaming.value)) {
                return@withContext Result.success()
            }

            val repository = StreamingMusicModule.provideStreamingMusicRepository(applicationContext)
            val exploreReleases = runCatching { repository.getExplore().newReleases }
                .getOrDefault(emptyList())
            val homeNewReleases = if (exploreReleases.isEmpty()) {
                runCatching { repository.getNewReleases(limit = 25) }
                    .getOrDefault(emptyList())
                    .filter { it.year != null || !it.releaseDate.isNullOrBlank() }
            } else {
                emptyList()
            }
            val mergedReleases = (exploreReleases + homeNewReleases).distinctBy {
                ReleaseNotificationFilter.canonicalReleaseKey(it)
            }
            if (mergedReleases.isEmpty()) {
                return@withContext Result.success()
            }

            val followedArtists = runCatching { repository.getFollowedArtists().first() }
                .getOrDefault(emptyList())
            val likedSongs = runCatching { repository.getLikedSongs().first() }
                .getOrDefault(emptyList())
            val downloadedSongs = runCatching { repository.getDownloadedSongs().first() }
                .getOrDefault(emptyList())
            val playedArtistNames = runCatching {
                PlaybackStatsRepository.getInstance(applicationContext)
                    .getRecentlyPlayedArtistNames(daysBack = 30, limit = 40)
            }.getOrDefault(emptyList())

            val recentArtistSongs = buildList<Song> {
                appSettings.getLastPlayedSong()?.let(::add)
                (likedSongs + downloadedSongs)
                    .distinctBy { it.id }
                    .take(60)
                    .forEach { s ->
                        if (s.artist.isNotBlank()) {
                            add(
                                Song(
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
            }

            ArtistReleaseNotificationManager.checkAndNotify(
                context = applicationContext,
                newReleases = mergedReleases,
                recentSongs = recentArtistSongs,
                followedArtists = followedArtists,
                listenedArtistNames = playedArtistNames
            )
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "Background artist release check failed", e)
            Result.retry()
        }
    }
}
