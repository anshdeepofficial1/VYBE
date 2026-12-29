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
import chromahub.rhythm.app.features.streaming.data.repository.StreamingCacheIndex
import chromahub.rhythm.app.features.streaming.di.StreamingMusicModule
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.util.ArtistReleaseNotificationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Periodically checks for new releases from the user's followed and frequently listened
 * artists while the app is closed or backgrounded, posting rich artwork notifications
 * immediately when something new arrives.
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
                    1, TimeUnit.HOURS,
                    15, TimeUnit.MINUTES
                )
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
                Log.d(TAG, "Scheduled periodic artist release check (every 1h)")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to schedule ArtistReleaseWorker", e)
            }
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val appSettings = AppSettings.getInstance(applicationContext)
            if (appSettings.offlineMode.value) return@withContext Result.success()
            if (!NetworkUtils.canStream(applicationContext, appSettings.allowCellularStreaming.value)) {
                return@withContext Result.success()
            }

            val repository = StreamingMusicModule.provideStreamingMusicRepository(applicationContext)
            val newReleases = runCatching { repository.getNewReleases(limit = 25) }
                .getOrDefault(emptyList())
            val exploreReleases = runCatching { repository.getExplore().newReleases }
                .getOrDefault(emptyList())
            val mergedReleases = (newReleases + exploreReleases).distinctBy {
                it.id.ifBlank { "${it.artist}_${it.title}".lowercase() }
            }
            if (mergedReleases.isEmpty()) {
                return@withContext Result.success()
            }

            val followedArtists = runCatching { repository.getFollowedArtists().first() }
                .getOrDefault(emptyList())

            val recentArtistSongs = buildList {
                appSettings.getLastPlayedSong()?.let(::add)
                StreamingCacheIndex(applicationContext).songs.value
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
                followedArtists = followedArtists
            )
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "Background artist release check failed", e)
            Result.retry()
        }
    }
}
