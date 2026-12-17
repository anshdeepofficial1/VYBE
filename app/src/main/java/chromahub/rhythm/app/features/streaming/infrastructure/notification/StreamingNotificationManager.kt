/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.infrastructure.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import chromahub.rhythm.app.R
import chromahub.rhythm.app.activities.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Manages notifications for streaming service operations.
 * Handles authentication, syncing, and interaction notifications with consistent styling.
 */
class StreamingNotificationManager(private val context: Context) {
    
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    
    companion object {
        const val STREAMING_CHANNEL_ID = "streaming_notifications"
        const val STREAMING_AUTH_CHANNEL_ID = "streaming_auth_notifications"
        const val STREAMING_DOWNLOAD_PROGRESS_CHANNEL_ID = "streaming_download_progress"
        const val STREAMING_DOWNLOADS_CHANNEL_ID = "streaming_downloads"
        
        const val NOTIFICATION_ID_SYNC = 2001
        const val NOTIFICATION_ID_AUTH = 2002
        const val NOTIFICATION_ID_LIKE = 2003
        const val NOTIFICATION_ID_PLAYLIST = 2004
        const val NOTIFICATION_ID_QUALITY = 2005
        const val NOTIFICATION_ID_ERROR = 2006
        const val NOTIFICATION_ID_OFFLINE = 2007
        const val NOTIFICATION_ID_DOWNLOAD = 2008
    }
    
    init {
        ensureNotificationChannels()
    }
    
    private fun ensureNotificationChannels() {
        // Main streaming notifications channel
        val streamingChannel = NotificationChannel(
            STREAMING_CHANNEL_ID,
            context.getString(R.string.notification_streaming_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_streaming_channel_desc)
            enableLights(true)
            lightColor = 0xFF5B21B6.toInt() // Purple accent
            setShowBadge(true)
        }

        // Auth-specific channel for immediate notifications
        val authChannel = NotificationChannel(
            STREAMING_AUTH_CHANNEL_ID,
            context.getString(R.string.notification_streaming_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_streaming_auth_channel_desc)
            enableVibration(true)
            setShowBadge(true)
        }

        // Silent low-importance channel for ongoing track download progress bars
        val downloadProgressChannel = NotificationChannel(
            STREAMING_DOWNLOAD_PROGRESS_CHANNEL_ID,
            "Downloads in Progress",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Live progress while downloading songs for offline playback"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        // Default-importance channel for completed or failed track downloads
        val downloadsChannel = NotificationChannel(
            STREAMING_DOWNLOADS_CHANNEL_ID,
            "Song Downloads",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifications when song downloads complete or fail"
            enableLights(true)
            lightColor = 0xFF5B21B6.toInt()
            setShowBadge(true)
        }

        notificationManager.createNotificationChannel(streamingChannel)
        notificationManager.createNotificationChannel(authChannel)
        notificationManager.createNotificationChannel(downloadProgressChannel)
        notificationManager.createNotificationChannel(downloadsChannel)
    }
    
    // ========== Authentication Notifications ==========
    
    private fun isNotificationsEnabled(): Boolean {
        return chromahub.rhythm.app.shared.data.model.AppSettings.getInstance(context).streamingNotificationsEnabled.value
    }

    /**
     * Show notification when streaming service is successfully connected
     */
    fun notifyAuthenticationSuccess(serviceName: String) {
        if (!isNotificationsEnabled()) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "streaming")
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 2101, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        val notification = NotificationCompat.Builder(context, STREAMING_AUTH_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_auth_title))
            .setContentText(context.getString(R.string.notification_streaming_auth_connected, serviceName))
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                context.getString(R.string.notification_streaming_auth_connected, serviceName)
            ))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_AUTH, notification)
        
        // Auto-dismiss after 5 seconds
        scope.launch {
            delay(5000)
            notificationManager.cancel(NOTIFICATION_ID_AUTH)
        }
    }
    
    /**
     * Show notification when authentication fails
     */
    fun notifyAuthenticationFailed(serviceName: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "streaming_setup")
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 2102, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        val notification = NotificationCompat.Builder(context, STREAMING_AUTH_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Connection Failed")
            .setContentText(context.getString(R.string.notification_streaming_auth_failed, serviceName))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_AUTH, notification)
        chromahub.rhythm.app.util.NotificationInboxRepository.addNotification(
            context = context,
            entry = chromahub.rhythm.app.util.AppNotificationEntry(
                id = "auth_failed_$serviceName",
                title = "Connection Failed",
                message = context.getString(R.string.notification_streaming_auth_failed, serviceName),
                category = chromahub.rhythm.app.util.AppNotificationCategory.ACCOUNT,
                deepLinkDestination = chromahub.rhythm.app.util.NotificationIntentExtras.DEST_STREAMING_SETUP
            )
        )
    }
    
    /**
     * Show notification when session has expired
     */
    fun notifySessionExpired(serviceName: String) {
        val notification = NotificationCompat.Builder(context, STREAMING_AUTH_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Session Expired")
            .setContentText(context.getString(R.string.notification_streaming_auth_expired, serviceName))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_AUTH, notification)
        chromahub.rhythm.app.util.NotificationInboxRepository.addNotification(
            context = context,
            entry = chromahub.rhythm.app.util.AppNotificationEntry(
                id = "session_expired_$serviceName",
                title = "Session Expired",
                message = context.getString(R.string.notification_streaming_auth_expired, serviceName),
                category = chromahub.rhythm.app.util.AppNotificationCategory.ACCOUNT,
                deepLinkDestination = chromahub.rhythm.app.util.NotificationIntentExtras.DEST_STREAMING_SETUP
            )
        )
    }
    
    // ========== Library Sync Notifications ==========
    
    /**
     * Cancel any active sync notification
     */
    fun cancelSyncNotification() {
        notificationManager.cancel(NOTIFICATION_ID_SYNC)
    }

    /**
     * Library sync notifications are intentionally suppressed so background
     * library refreshes never disturb the user even when notifications are allowed.
     */
    fun notifySyncStarted(serviceName: String) {
        cancelSyncNotification()
    }
    
    /**
     * Suppress library sync progress notifications during background refreshes.
     */
    fun updateSyncProgress(
        songCount: Int,
        albumCount: Int,
        artistCount: Int,
        current: Int = 0,
        total: Int = 0
    ) {
        cancelSyncNotification()
    }
    
    /**
     * Suppress library sync completion notifications ("Cloud Library Sync")
     * while letting the background sync itself finish normally.
     */
    fun notifySyncComplete(songCount: Int, serviceName: String) {
        cancelSyncNotification()
    }
    
    /**
     * Suppress library sync failure notifications.
     */
    fun notifySyncFailed(error: String? = null) {
        cancelSyncNotification()
    }
    
    // ========== Liked Songs Notifications ==========
    
    /**
     * Show notification when song is liked
     */
    fun notifyLikeSong(serviceName: String) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_liked_title))
            .setContentText(context.getString(R.string.notification_streaming_liked_added, serviceName))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_LIKE, notification)
        
        // Auto-dismiss after 2 seconds
        scope.launch {
            delay(2000)
            notificationManager.cancel(NOTIFICATION_ID_LIKE)
        }
    }
    
    /**
     * Show notification when song is unliked
     */
    fun notifyUnlikeSong(serviceName: String) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_liked_title))
            .setContentText(context.getString(R.string.notification_streaming_liked_removed, serviceName))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_LIKE, notification)
        
        // Auto-dismiss after 2 seconds
        scope.launch {
            delay(2000)
            notificationManager.cancel(NOTIFICATION_ID_LIKE)
        }
    }
    
    // ========== Playlist Notifications ==========
    
    /**
     * Show notification for playlist creation
     */
    fun notifyPlaylistCreated(playlistName: String, serviceName: String) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_playlist_title))
            .setContentText(context.getString(R.string.notification_streaming_playlist_created, playlistName, serviceName))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_PLAYLIST, notification)
        
        scope.launch {
            delay(3000)
            notificationManager.cancel(NOTIFICATION_ID_PLAYLIST)
        }
    }
    
    /**
     * Show notification for playlist update
     */
    fun notifyPlaylistUpdated(playlistName: String, serviceName: String) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_playlist_title))
            .setContentText(context.getString(R.string.notification_streaming_playlist_updated, playlistName, serviceName))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_PLAYLIST, notification)
        
        scope.launch {
            delay(3000)
            notificationManager.cancel(NOTIFICATION_ID_PLAYLIST)
        }
    }
    
    /**
     * Show notification for playlist deletion
     */
    fun notifyPlaylistDeleted(playlistName: String, serviceName: String) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_playlist_title))
            .setContentText(context.getString(R.string.notification_streaming_playlist_deleted, playlistName, serviceName))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_PLAYLIST, notification)
        
        scope.launch {
            delay(3000)
            notificationManager.cancel(NOTIFICATION_ID_PLAYLIST)
        }
    }
    
    // ========== Quality & Network Notifications ==========
    
    /**
     * Show notification when quality is switched
     */
    fun notifyQualitySwitched(qualityName: String) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_quality_title))
            .setContentText(context.getString(R.string.notification_streaming_quality_switched, qualityName))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_QUALITY, notification)
        
        scope.launch {
            delay(3000)
            notificationManager.cancel(NOTIFICATION_ID_QUALITY)
        }
    }
    
    /**
     * Show notification during buffering
     */
    fun notifyBuffering(serviceName: String) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_quality_title))
            .setContentText(context.getString(R.string.notification_streaming_buffering, serviceName))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_QUALITY, notification)
    }
    
    /**
     * Dismiss buffering notification
     */
    fun notifyBufferingComplete() {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_quality_title))
            .setContentText(context.getString(R.string.notification_streaming_buffering_complete))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_QUALITY, notification)
        
        scope.launch {
            delay(2000)
            notificationManager.cancel(NOTIFICATION_ID_QUALITY)
        }
    }
    
    // ========== Error Notifications ==========
    
    /**
     * Show notification for streaming errors
     */
    fun notifyStreamingError(serviceName: String, errorMessage: String? = null) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_error_title))
            .setContentText(context.getString(R.string.notification_streaming_error_generic, serviceName))
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                errorMessage ?: context.getString(R.string.notification_streaming_error_generic, serviceName)
            ))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_ERROR, notification)
    }
    
    /**
     * Show notification for no internet connection
     */
    fun notifyNoInternet() {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_error_title))
            .setContentText(context.getString(R.string.notification_streaming_error_no_internet))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_ERROR, notification)
    }
    
    /**
     * Show notification for account issues
     */
    fun notifyAccountIssue(serviceName: String) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_error_title))
            .setContentText(context.getString(R.string.notification_streaming_error_account_issue, serviceName))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_ERROR, notification)
    }
    
    // ========== Offline Notifications ==========
    
    /**
     * Show notification when offline cache is syncing
     */
    fun notifyOfflineSyncStarted(serviceName: String) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_offline_title))
            .setContentText(context.getString(R.string.notification_streaming_offline_sync, serviceName))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_OFFLINE, notification)
    }
    
    /**
     * Show notification when offline cache sync completes
     */
    fun notifyOfflineSyncComplete(songCount: Int) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_offline_title))
            .setContentText("Offline cache up to date")
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_OFFLINE, notification)
        
        scope.launch {
            delay(4000)
            notificationManager.cancel(NOTIFICATION_ID_OFFLINE)
        }
    }
    
    /**
     * Show notification when cache is cleared
     */
    fun notifyCacheCleared(spaceSaved: String) {
        val notification = NotificationCompat.Builder(context, STREAMING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_streaming_offline_title))
            .setContentText(context.getString(R.string.notification_streaming_offline_cache_cleared, spaceSaved))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .build()
        
        notificationManager.notify(NOTIFICATION_ID_OFFLINE, notification)
        
        scope.launch {
            delay(3000)
            notificationManager.cancel(NOTIFICATION_ID_OFFLINE)
        }
    }
    
    /**
     * Cancel all streaming notifications
     */
    fun cancelAll() {
        notificationManager.cancel(NOTIFICATION_ID_SYNC)
        notificationManager.cancel(NOTIFICATION_ID_AUTH)
        notificationManager.cancel(NOTIFICATION_ID_LIKE)
        notificationManager.cancel(NOTIFICATION_ID_PLAYLIST)
        notificationManager.cancel(NOTIFICATION_ID_QUALITY)
        notificationManager.cancel(NOTIFICATION_ID_ERROR)
        notificationManager.cancel(NOTIFICATION_ID_OFFLINE)
    }

    private fun downloadNotificationId(songKey: String): Int =
        30_000 + (songKey.hashCode() and 0x7FFF)

    private fun downloadPendingIntent(requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("navigate_to", "library")
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun postNotificationSafely(notificationId: Int, notification: android.app.Notification) {
        try {
            if (!isNotificationsEnabled()) return
            ensureNotificationChannels()
            notificationManager.notify(notificationId, notification)
        } catch (e: SecurityException) {
            android.util.Log.w("StreamingNotification", "Notification permission missing: ${e.message}")
        } catch (e: Exception) {
            android.util.Log.w("StreamingNotification", "Failed to post download notification: ${e.message}")
        }
    }

    fun notifyDownloadProgress(
        songTitle: String,
        downloadedBytes: Long,
        totalBytes: Long,
        songKey: String = songTitle
    ) {
        val totalMb = if (totalBytes > 0) totalBytes / (1024.0 * 1024.0) else 0.0
        val downloadedMb = downloadedBytes / (1024.0 * 1024.0)
        val progress = if (totalBytes > 0) ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100) else 0

        val contentText = if (totalBytes > 0) {
            String.format(java.util.Locale.US, "%.1f MB / %.1f MB (%d%%)", downloadedMb, totalMb, progress)
        } else {
            String.format(java.util.Locale.US, "%.1f MB downloaded", downloadedMb)
        }

        val notifId = downloadNotificationId(songKey)
        val notification = NotificationCompat.Builder(context, STREAMING_DOWNLOAD_PROGRESS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading: $songTitle")
            .setContentText(contentText)
            .setProgress(100, progress, totalBytes <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(downloadPendingIntent(notifId))
            .build()

        postNotificationSafely(notifId, notification)
    }

    fun notifyDownloadComplete(
        songTitle: String,
        songKey: String = songTitle,
        artworkUri: String? = null
    ) {
        val notifId = downloadNotificationId(songKey)
        val localArtwork = artworkUri?.takeIf {
            it.startsWith("file:", ignoreCase = true) ||
                it.startsWith("/") ||
                it.startsWith("content:", ignoreCase = true)
        }?.let { chromahub.rhythm.app.util.NotificationArtworkLoader.loadBitmap(context, it) }

        fun buildDownloadCompleteNotification(largeIcon: android.graphics.Bitmap?, silentUpdate: Boolean): android.app.Notification {
            return NotificationCompat.Builder(context, STREAMING_DOWNLOADS_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Download complete")
                .setContentText("$songTitle • Saved for offline listening")
                .setProgress(0, 0, false)
                .setOngoing(false)
                .setAutoCancel(true)
                .setOnlyAlertOnce(silentUpdate)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(downloadPendingIntent(notifId))
                .apply {
                    if (largeIcon != null) {
                        setLargeIcon(largeIcon)
                    }
                }
                .build()
        }

        postNotificationSafely(notifId, buildDownloadCompleteNotification(localArtwork, silentUpdate = false))
        chromahub.rhythm.app.util.NotificationInboxRepository.addNotification(
            context = context,
            entry = chromahub.rhythm.app.util.AppNotificationEntry(
                id = "download_$songKey",
                title = "Download complete",
                message = "$songTitle • Saved for offline listening",
                category = chromahub.rhythm.app.util.AppNotificationCategory.DOWNLOAD,
                artworkUri = artworkUri,
                deepLinkDestination = chromahub.rhythm.app.util.NotificationIntentExtras.DEST_LIBRARY
            )
        )

        if (localArtwork == null && !artworkUri.isNullOrBlank()) {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val remoteArtwork = chromahub.rhythm.app.util.NotificationArtworkLoader.loadBitmap(context, artworkUri)
                if (remoteArtwork != null) {
                    postNotificationSafely(notifId, buildDownloadCompleteNotification(remoteArtwork, silentUpdate = true))
                }
            }
        }
    }

    fun notifyDownloadFailed(songTitle: String, reason: String? = null, songKey: String = songTitle) {
        val notifId = downloadNotificationId(songKey)
        val message = if (reason.isNullOrBlank()) {
            "$songTitle • Tap to retry"
        } else {
            "$songTitle ($reason)"
        }
        val notification = NotificationCompat.Builder(context, STREAMING_DOWNLOADS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Download failed")
            .setContentText(message)
            .setProgress(0, 0, false)
            .setOngoing(false)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(downloadPendingIntent(notifId))
            .build()

        postNotificationSafely(notifId, notification)
        chromahub.rhythm.app.util.NotificationInboxRepository.addNotification(
            context = context,
            entry = chromahub.rhythm.app.util.AppNotificationEntry(
                id = "download_failed_$songKey",
                title = "Download failed",
                message = message,
                category = chromahub.rhythm.app.util.AppNotificationCategory.DOWNLOAD,
                deepLinkDestination = chromahub.rhythm.app.util.NotificationIntentExtras.DEST_LIBRARY
            )
        )
    }
}
