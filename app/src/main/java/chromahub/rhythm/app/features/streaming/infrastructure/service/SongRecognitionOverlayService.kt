/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.infrastructure.service

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import chromahub.rhythm.app.R
import chromahub.rhythm.app.activities.MainActivity
import chromahub.rhythm.app.features.streaming.domain.recognition.RecognizedSong
import chromahub.rhythm.app.features.streaming.domain.recognition.SongRecognizer
import chromahub.rhythm.app.features.streaming.presentation.components.VybeAppThemeWrapper
import chromahub.rhythm.app.features.streaming.presentation.screens.RecognitionState
import chromahub.rhythm.app.features.streaming.presentation.screens.SongSearchOverlay
import chromahub.rhythm.app.util.ShareUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.ceil

/**
 * Floating WindowManager overlay service for VYBE Radar song recognition.
 *
 * KEY DESIGN — non-focusable UI over the active player:
 * When triggered from Quick Settings while Instagram/YouTube is in the foreground, the service
 * uses TYPE_APPLICATION_OVERLAY with FLAG_NOT_FOCUSABLE. The user sees live listening progress
 * and recognition results while the Reel remains the focused application and keeps playing.
 */
class SongRecognitionOverlayService : LifecycleService(), ViewModelStoreOwner, SavedStateRegistryOwner {

    companion object {
        private const val TAG = "SongRecognitionOverlay"
        private const val NOTIFICATION_ID = 9102
        private const val RESULT_NOTIFICATION_ID = 9104
        private const val CHANNEL_ID = "song_recognition_overlay_channel"
        private const val RESULT_CHANNEL_ID = "song_recognition_result_channel"
        const val ACTION_STOP_OVERLAY = "chromahub.rhythm.app.action.STOP_SONG_OVERLAY"

        private const val PLAYBACK_CAPTURE_DURATION_MS = 9500L
        private const val MIC_CAPTURE_DURATION_MS = 8500L

        /**
         * True when the caller wants the floating card over the foreground app.
         */
        const val EXTRA_SHOW_OVERLAY = "extra_show_overlay"
        const val EXTRA_MEDIA_PROJECTION_RESULT_CODE = "extra_media_projection_result_code"
        const val EXTRA_MEDIA_PROJECTION_DATA = "extra_media_projection_data"
    }

    private data class OverlayUiState(
        val state: RecognitionState = RecognitionState.LISTENING,
        val progress: Float = 0f,
        val remainingSeconds: Int? = 9,
        val statusTitle: String = "Listening for music…",
        val statusSubtitle: String = "Keep your video or audio playing",
        val stageBadge: String? = null,
        val recognizedSong: RecognizedSong? = null,
        val errorMessage: String? = null
    )

    private val mViewModelStore = ViewModelStore()
    private val mSavedStateRegistryController = SavedStateRegistryController.create(this)

    override val viewModelStore: ViewModelStore get() = mViewModelStore
    override val savedStateRegistry: SavedStateRegistry get() = mSavedStateRegistryController.savedStateRegistry

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val overlayUiStateFlow = MutableStateFlow(OverlayUiState())

    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var recognitionJob: Job? = null
    private var foregroundStarted = false
    private var lastShowOverlayOnResult = true

    override fun onCreate() {
        super.onCreate()
        mSavedStateRegistryController.performRestore(null)
        startForegroundWithNotification()
    }

    private fun startForegroundWithNotification(includePlaybackCapture: Boolean = false): Boolean {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.quick_settings_find_song_title),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Floating background song recognition"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }

        val stopIntent = Intent(this, SongRecognitionOverlayService::class.java).apply {
            action = ACTION_STOP_OVERLAY
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            9103,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_find_song)
            .setContentTitle(getString(R.string.quick_settings_find_song_title))
            .setContentText("Listening for music… Keep video playing")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .addAction(R.drawable.ic_notification, "Dismiss", stopPendingIntent)
            .build()

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val serviceTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                    if (includePlaybackCapture) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    serviceTypes
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foregroundStarted = true
            true
        } catch (e: Exception) {
            Log.e(TAG, "Could not start microphone foreground service", e)
            if (!foregroundStarted) {
                Toast.makeText(
                    this,
                    "VYBE Radar needs microphone permission and foreground access",
                    Toast.LENGTH_LONG
                ).show()
                stopSelf()
            }
            false
        }
    }

    /**
     * Attaches the non-focusable ComposeView once and drives all progress, DSP phase updates,
     * and completion results through [overlayUiStateFlow] so the UI updates smoothly every frame.
     */
    private fun ensureOverlayAttached() {
        try {
            if (overlayView != null) return
            windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

            val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM
            }

            val view = ComposeView(this).apply {
                setViewTreeLifecycleOwner(this@SongRecognitionOverlayService)
                setViewTreeViewModelStoreOwner(this@SongRecognitionOverlayService)
                setViewTreeSavedStateRegistryOwner(this@SongRecognitionOverlayService)
                setContent {
                    VybeAppThemeWrapper {
                        val uiState by overlayUiStateFlow.collectAsState()
                        SongSearchOverlay(
                            onDismiss = { stopOverlay() },
                            onPlaySong = { recognized ->
                                launchRecognizedPlayback(recognized, startPositionMs = 0L)
                            },
                            onPlayFromTime = { recognized ->
                                launchRecognizedPlayback(recognized, startPositionMs = recognized.timecodeMs)
                            },
                            onShareSong = { recognized ->
                                ShareUtils.shareStreamingSong(
                                    context = this@SongRecognitionOverlayService,
                                    id = recognized.title.replace(" ", "_").lowercase(),
                                    title = recognized.title,
                                    artist = recognized.artist
                                )
                            },
                            initialRecognizedSong = uiState.recognizedSong,
                            initialErrorMessage = uiState.errorMessage,
                            externallyManagedListening = true,
                            externalState = uiState.state,
                            externalProgress = uiState.progress,
                            externalStatusTitle = uiState.statusTitle,
                            externalStatusSubtitle = uiState.statusSubtitle,
                            externalStageBadge = uiState.stageBadge,
                            externalRemainingSeconds = uiState.remainingSeconds,
                            onRetry = { retryRecognitionFromOverlay() }
                        )
                    }
                }
            }
            overlayView = view
            windowManager?.addView(view, params)
            Log.d(TAG, "Non-focusable recognition overlay attached")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach recognition overlay", e)
            removeOverlayView()
            val snapshot = overlayUiStateFlow.value
            if (snapshot.state == RecognitionState.SUCCESS || snapshot.state == RecognitionState.ERROR) {
                postResultNotification(
                    snapshot.recognizedSong,
                    snapshot.errorMessage ?: if (snapshot.recognizedSong == null) "No song found" else null
                )
                finishHeadless()
            }
        }
    }

    private fun launchRecognizedPlayback(recognized: RecognizedSong, startPositionMs: Long) {
        val intent = Intent(this@SongRecognitionOverlayService, MainActivity::class.java).apply {
            action = "chromahub.rhythm.app.action.PLAY_RECOGNIZED_SONG"
            putExtra("title", recognized.title)
            putExtra("artist", recognized.artist)
            putExtra("songLink", recognized.songLink)
            putExtra("art", recognized.artworkUrl)
            if (startPositionMs > 0L) {
                putExtra("startPositionMs", startPositionMs)
            }
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(intent)
        stopOverlay()
    }

    private fun retryRecognitionFromOverlay() {
        val hasForegroundMic = foregroundStarted || startForegroundWithNotification(includePlaybackCapture = false)
        if (hasForegroundMic) {
            runRecognition(
                showOverlayOnResult = lastShowOverlayOnResult,
                projectionResultCode = null,
                projectionData = null
            )
        } else {
            val relaunch = Intent(this, RecognitionLaunchActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
                putExtra(RecognitionLaunchActivity.EXTRA_MICROPHONE_ONLY, true)
            }
            startActivity(relaunch)
            stopOverlay()
        }
    }

    private fun removeOverlayView() {
        try {
            overlayView?.let { view ->
                windowManager?.removeView(view)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error removing overlay view: ${e.message}")
        } finally {
            overlayView = null
        }
    }

    private fun stopOverlay() {
        recognitionJob?.cancel()
        removeOverlayView()
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        stopSelf()
    }

    private fun runRecognition(
        showOverlayOnResult: Boolean,
        projectionResultCode: Int? = null,
        projectionData: Intent? = null
    ) {
        if (recognitionJob?.isActive == true) return
        lastShowOverlayOnResult = showOverlayOnResult
        recognitionJob = serviceScope.launch {
            val canShowListeningOverlay = showOverlayOnResult &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this@SongRecognitionOverlayService))

            val initialDurationSec = if (projectionData != null) 9 else 8
            overlayUiStateFlow.value = OverlayUiState(
                state = RecognitionState.LISTENING,
                progress = 0f,
                remainingSeconds = initialDurationSec,
                statusTitle = "Listening for music…",
                statusSubtitle = if (projectionData != null) {
                    "Capturing app audio — keep video playing"
                } else {
                    "Analyzing speaker or room audio nearby"
                },
                stageBadge = null,
                recognizedSong = null,
                errorMessage = null
            )

            if (canShowListeningOverlay) {
                ensureOverlayAttached()
            }

            val hasMicPermission = ContextCompat.checkSelfPermission(
                this@SongRecognitionOverlayService,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            if (!hasMicPermission) {
                postResultNotification(null, "Microphone permission is required")
                finishHeadless()
                return@launch
            }

            SongRecognizer.configurationIssue()?.let { issue ->
                deliverRecognitionResult(
                    showOverlayOnResult = showOverlayOnResult,
                    song = null,
                    error = issue
                )
                return@launch
            }

            // Prefer direct playback capture for Reels/YouTube. If the playing app opts out of
            // capture, returns silence, or speech hides the track, multi-pass DSP and mic fallback kick in.
            val errors = mutableListOf<String>()
            val playbackSong = if (projectionResultCode != null && projectionData != null) {
                // Allow the permission activity to close and Reel audio to resume.
                delay(900L)
                Log.d(TAG, "Recording capturable foreground-app audio")
                val captureResult = SongRecognizer.recordPlaybackSnippet(
                    context = this@SongRecognitionOverlayService,
                    projectionResultCode = projectionResultCode,
                    projectionData = projectionData,
                    durationMs = PLAYBACK_CAPTURE_DURATION_MS,
                    audioStartTimeoutMs = 4500L,
                    onProgress = { progress ->
                        val clamped = progress.coerceIn(0f, 1f)
                        val remaining = ceil((1f - clamped) * (PLAYBACK_CAPTURE_DURATION_MS / 1000f))
                            .toInt()
                            .coerceAtLeast(1)
                        overlayUiStateFlow.update { current ->
                            current.copy(
                                state = RecognitionState.LISTENING,
                                progress = clamped,
                                remainingSeconds = if (clamped < 0.08f) null else remaining,
                                statusTitle = if (clamped < 0.08f) "Waiting for playback…" else "Listening to app audio…",
                                statusSubtitle = "Keep the reel or track playing",
                                stageBadge = "Internal audio"
                            )
                        }
                    }
                )
                captureResult.exceptionOrNull()?.message?.let(errors::add)
                captureResult.getOrNull()?.let { sample ->
                    SongRecognizer.recognizeAudioWithEnhancement(
                        wavBytes = sample,
                        onStageChanged = { attempt, total, stageLabel ->
                            overlayUiStateFlow.update { current ->
                                current.copy(
                                    state = RecognitionState.IDENTIFYING,
                                    progress = 1f,
                                    remainingSeconds = null,
                                    statusTitle = if (attempt > 1) "Filtering voice from music…" else "Identifying song…",
                                    statusSubtitle = stageLabel,
                                    stageBadge = if (attempt > 1) "Enhanced pass $attempt/$total" else "Audio fingerprint"
                                )
                            }
                        }
                    ).also { result ->
                        result.exceptionOrNull()?.message?.let(errors::add)
                    }.getOrNull()
                }
            } else {
                null
            }

            val song = playbackSong ?: run {
                Log.d(TAG, "Playback capture unavailable/unmatched; listening via microphone")
                delay(250L)
                val micResult = SongRecognizer.recordAudioSnippet(
                    context = this@SongRecognitionOverlayService,
                    durationMs = MIC_CAPTURE_DURATION_MS,
                    onProgress = { progress ->
                        val clamped = progress.coerceIn(0f, 1f)
                        val remaining = ceil((1f - clamped) * (MIC_CAPTURE_DURATION_MS / 1000f))
                            .toInt()
                            .coerceAtLeast(1)
                        overlayUiStateFlow.update { current ->
                            current.copy(
                                state = RecognitionState.LISTENING,
                                progress = clamped,
                                remainingSeconds = remaining,
                                statusTitle = "Listening for music…",
                                statusSubtitle = if (projectionData != null) {
                                    "Switching to microphone for clearer capture"
                                } else {
                                    "Keep your video or music playing nearby"
                                },
                                stageBadge = if (projectionData != null) "Microphone fallback" else null
                            )
                        }
                    }
                )
                micResult.exceptionOrNull()?.message?.let(errors::add)
                micResult.getOrNull()?.let { sample ->
                    SongRecognizer.recognizeAudioWithEnhancement(
                        wavBytes = sample,
                        onStageChanged = { attempt, total, stageLabel ->
                            overlayUiStateFlow.update { current ->
                                current.copy(
                                    state = RecognitionState.IDENTIFYING,
                                    progress = 1f,
                                    remainingSeconds = null,
                                    statusTitle = if (attempt > 1) "Isolating background track…" else "Identifying song…",
                                    statusSubtitle = stageLabel,
                                    stageBadge = if (attempt > 1) "Voice reduction $attempt/$total" else "Matching catalog"
                                )
                            }
                        }
                    ).also { result ->
                        result.exceptionOrNull()?.message?.let(errors::add)
                    }.getOrNull()
                }
            }

            val finalError = if (song == null) {
                errors.lastOrNull()
                    ?: "No song found. Keep the music audible and try again."
            } else null
            deliverRecognitionResult(showOverlayOnResult, song, finalError)
        }
    }

    private suspend fun deliverRecognitionResult(
        showOverlayOnResult: Boolean,
        song: RecognizedSong?,
        error: String?
    ) {
        if (song != null) {
            chromahub.rhythm.app.features.streaming.domain.recognition.RecognitionHistoryStore.add(
                applicationContext,
                song
            )
        }
        val canShowOverlay = showOverlayOnResult &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))
        if (canShowOverlay) {
            overlayUiStateFlow.value = if (song != null) {
                OverlayUiState(
                    state = RecognitionState.SUCCESS,
                    progress = 1f,
                    remainingSeconds = null,
                    statusTitle = "Song identified",
                    statusSubtitle = "Tap to start listening in VYBE",
                    stageBadge = null,
                    recognizedSong = song,
                    errorMessage = null
                )
            } else {
                OverlayUiState(
                    state = RecognitionState.ERROR,
                    progress = 0f,
                    remainingSeconds = null,
                    statusTitle = "No song found",
                    statusSubtitle = "Keep the music audible and try again",
                    stageBadge = null,
                    recognizedSong = null,
                    errorMessage = error ?: "No song found. Keep the music audible and try again."
                )
            }
            ensureOverlayAttached()
            if (foregroundStarted) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                foregroundStarted = false
            }
        } else {
            val preloadedArt = if (!song?.artworkUrl.isNullOrBlank()) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    chromahub.rhythm.app.util.NotificationArtworkLoader.loadBitmap(
                        this@SongRecognitionOverlayService,
                        song?.artworkUrl
                    )
                }
            } else null
            postResultNotification(song, error, preloadedArt)
            finishHeadless()
        }
    }

    private fun finishHeadless() {
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        stopSelf()
    }

    private fun postResultNotification(
        song: RecognizedSong?,
        error: String?,
        preloadedArtwork: android.graphics.Bitmap? = null
    ) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                RESULT_CHANNEL_ID,
                getString(R.string.quick_settings_find_song_title),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Song recognition results"
                setShowBadge(true)
            }
            nm.createNotificationChannel(channel)
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (song != null) {
                action = "chromahub.rhythm.app.action.PLAY_RECOGNIZED_SONG"
                putExtra("title", song.title)
                putExtra("artist", song.artist)
                putExtra("songLink", song.songLink)
                putExtra("art", song.artworkUrl)
            }
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            9105,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val playFromTimePendingIntent = song?.takeIf { it.timecodeMs > 0L }?.let { recognized ->
            val seekIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                action = "chromahub.rhythm.app.action.PLAY_RECOGNIZED_SONG"
                putExtra("title", recognized.title)
                putExtra("artist", recognized.artist)
                putExtra("songLink", recognized.songLink)
                putExtra("art", recognized.artworkUrl)
                putExtra("startPositionMs", recognized.timecodeMs)
            }
            PendingIntent.getActivity(
                this,
                9106,
                seekIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val title = song?.title ?: getString(R.string.quick_settings_find_song_title)
        val text = song?.let {
            listOf(it.artist, it.album).filter { value -> value.isNotBlank() }.joinToString(" • ")
        } ?: (error ?: "No song found")

        fun buildNotification(largeIcon: android.graphics.Bitmap?, silentUpdate: Boolean): android.app.Notification {
            return NotificationCompat.Builder(applicationContext, RESULT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setOnlyAlertOnce(silentUpdate)
                .setContentIntent(openPendingIntent)
                .apply {
                    if (largeIcon != null) {
                        setLargeIcon(largeIcon)
                    }
                    if (song != null) {
                        if (playFromTimePendingIntent != null) {
                            addAction(R.drawable.ic_notification, "From Start", openPendingIntent)
                            addAction(
                                R.drawable.ic_notification,
                                "From ${song.timecode}",
                                playFromTimePendingIntent
                            )
                        } else {
                            addAction(R.drawable.ic_notification, "Play Now", openPendingIntent)
                        }
                    }
                }
                .build()
        }

        try {
            nm.notify(RESULT_NOTIFICATION_ID, buildNotification(preloadedArtwork, silentUpdate = false))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post recognition result notification", e)
        }

        val artUrl = song?.artworkUrl
        if (preloadedArtwork == null && !artUrl.isNullOrBlank()) {
            val appCtx = applicationContext
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
                .launch {
                    val bitmap = chromahub.rhythm.app.util.NotificationArtworkLoader.loadBitmap(appCtx, artUrl)
                    if (bitmap != null) {
                        runCatching {
                            val appNm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                            appNm.notify(RESULT_NOTIFICATION_ID, buildNotification(bitmap, silentUpdate = true))
                        }
                    }
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        if (!foregroundStarted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundWithNotification()
        }

        if (intent?.action == ACTION_STOP_OVERLAY) {
            stopOverlay()
            return START_NOT_STICKY
        }

        val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
        val wantsOverlay = intent?.getBooleanExtra(EXTRA_SHOW_OVERLAY, canOverlay) ?: canOverlay
        val projectionResultCode = intent?.takeIf {
            it.hasExtra(EXTRA_MEDIA_PROJECTION_RESULT_CODE)
        }?.getIntExtra(EXTRA_MEDIA_PROJECTION_RESULT_CODE, Activity.RESULT_CANCELED)
        @Suppress("DEPRECATION")
        val projectionData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_MEDIA_PROJECTION_DATA, Intent::class.java)
        } else {
            intent?.getParcelableExtra(EXTRA_MEDIA_PROJECTION_DATA) as? Intent
        }

        if (projectionResultCode == Activity.RESULT_OK && projectionData != null) {
            startForegroundWithNotification(includePlaybackCapture = true)
        }

        Log.d(TAG, "Starting recognition (playbackCapture=${projectionData != null}, overlayAfterResult=${wantsOverlay && canOverlay})")
        recognitionJob?.cancel()
        runRecognition(
            showOverlayOnResult = wantsOverlay && canOverlay,
            projectionResultCode = projectionResultCode?.takeIf { it == Activity.RESULT_OK },
            projectionData = projectionData
        )

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        recognitionJob?.cancel()
        removeOverlayView()
        serviceScope.cancel()
        mViewModelStore.clear()
        super.onDestroy()
    }
}
