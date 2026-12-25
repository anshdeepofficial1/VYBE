/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.presentation.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import chromahub.rhythm.app.activities.MainActivity
import chromahub.rhythm.app.features.streaming.domain.recognition.RecognitionHistoryStore
import chromahub.rhythm.app.features.streaming.domain.recognition.RecognizedSong
import chromahub.rhythm.app.features.streaming.domain.recognition.SongRecognizer
import chromahub.rhythm.app.features.streaming.presentation.components.VybeAppThemeWrapper
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRadarCloseButton
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRadarHeaderBrand
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRadarHistoryButton
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRadarHistoryPanel
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRecognitionProgressPanel
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRecognizedActionButtons
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRecognizedTrackCard
import chromahub.rhythm.app.features.streaming.presentation.components.VybeSonarVisualizer
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.util.ShareUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.ceil

/**
 * Quick Settings floating song recognition interface.
 * Displays as a non-focusable, Material 3 Expressive VYBE Radar card directly above
 * Instagram, YouTube, or any foreground app.
 */
class SongRecognitionDialogActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        WindowCompat.setDecorFitsSystemWindows(window, false)

        volumeControlStream = AudioManager.USE_DEFAULT_STREAM_TYPE
        window.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        )

        val layoutParams = window.attributes
        layoutParams.gravity = Gravity.BOTTOM
        layoutParams.width = WindowManager.LayoutParams.MATCH_PARENT
        layoutParams.height = WindowManager.LayoutParams.WRAP_CONTENT
        window.attributes = layoutParams

        setContent {
            VybeAppThemeWrapper {
                SongSearchOverlay(
                    onDismiss = { finish() },
                    onPlaySong = { recognized ->
                        launchRecognizedSong(recognized, startPositionMs = 0L)
                    },
                    onPlayFromTime = { recognized ->
                        launchRecognizedSong(recognized, startPositionMs = recognized.timecodeMs)
                    },
                    onShareSong = { recognized ->
                        ShareUtils.shareStreamingSong(
                            context = this@SongRecognitionDialogActivity,
                            id = recognized.title.replace(" ", "_").lowercase(),
                            title = recognized.title,
                            artist = recognized.artist
                        )
                    }
                )
            }
        }
    }

    private fun launchRecognizedSong(recognized: RecognizedSong, startPositionMs: Long) {
        val intent = Intent(this@SongRecognitionDialogActivity, MainActivity::class.java).apply {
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
        finish()
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event?.action == MotionEvent.ACTION_OUTSIDE) {
            finish()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val lp = window.attributes
        lp.gravity = Gravity.BOTTOM
        lp.width = WindowManager.LayoutParams.MATCH_PARENT
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT
        window.attributes = lp
    }
}

internal enum class RecognitionState {
    PERMISSION_NEEDED,
    LISTENING,
    IDENTIFYING,
    SUCCESS,
    ERROR
}

@Composable
internal fun SongSearchOverlay(
    onDismiss: () -> Unit,
    onPlaySong: (RecognizedSong) -> Unit,
    onPlayFromTime: (RecognizedSong) -> Unit,
    onShareSong: (RecognizedSong) -> Unit,
    initialRecognizedSong: RecognizedSong? = null,
    initialErrorMessage: String? = null,
    externallyManagedListening: Boolean = false,
    externalState: RecognitionState? = null,
    externalProgress: Float? = null,
    externalStatusTitle: String? = null,
    externalStatusSubtitle: String? = null,
    externalStageBadge: String? = null,
    externalRemainingSeconds: Int? = null,
    onRetry: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        RecognitionHistoryStore.ensureLoaded(context)
    }
    val historyEntries by RecognitionHistoryStore.entries.collectAsState()
    var showHistory by remember { mutableStateOf(false) }

    var internalState by remember(initialRecognizedSong, initialErrorMessage) {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        mutableStateOf(
            when {
                initialRecognizedSong != null -> RecognitionState.SUCCESS
                !initialErrorMessage.isNullOrBlank() -> RecognitionState.ERROR
                externallyManagedListening -> RecognitionState.LISTENING
                hasPermission -> RecognitionState.LISTENING
                else -> RecognitionState.PERMISSION_NEEDED
            }
        )
    }

    var internalProgress by remember { mutableFloatStateOf(0f) }
    var internalRemainingSeconds by remember { mutableStateOf<Int?>(8) }
    var internalStatusTitle by remember { mutableStateOf("Listening for music…") }
    var internalStatusSubtitle by remember { mutableStateOf("Analyzing speaker or nearby music") }
    var internalStageBadge by remember { mutableStateOf<String?>(null) }
    var recognizedSong by remember(initialRecognizedSong) { mutableStateOf(initialRecognizedSong) }
    var errorMessage by remember(initialErrorMessage) { mutableStateOf(initialErrorMessage.orEmpty()) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    val state = if (externallyManagedListening && externalState != null) externalState else internalState
    val displayedProgress = if (externallyManagedListening && externalProgress != null) externalProgress else internalProgress
    val displayedRemaining = if (externallyManagedListening) externalRemainingSeconds else internalRemainingSeconds
    val displayedTitle = if (externallyManagedListening && !externalStatusTitle.isNullOrBlank()) externalStatusTitle else internalStatusTitle
    val displayedSubtitle = if (externallyManagedListening && !externalStatusSubtitle.isNullOrBlank()) externalStatusSubtitle else internalStatusSubtitle
    val displayedStageBadge = if (externallyManagedListening) externalStageBadge else internalStageBadge

    fun startListening() {
        activeJob?.cancel()
        internalProgress = 0f
        internalRemainingSeconds = 8
        internalStatusTitle = "Listening for music…"
        internalStatusSubtitle = "Keep the reel, video, or track playing"
        internalStageBadge = null
        SongRecognizer.configurationIssue()?.let { issue ->
            errorMessage = issue
            internalState = RecognitionState.ERROR
            return
        }
        internalState = RecognitionState.LISTENING
        activeJob = scope.launch {
            val captureMs = 8500L
            val recordResult = SongRecognizer.recordAudioSnippet(
                context = context,
                durationMs = captureMs,
                onProgress = { p ->
                    internalProgress = p
                    internalRemainingSeconds = ceil((1f - p) * (captureMs / 1000f)).toInt().coerceAtLeast(1)
                }
            )

            recordResult.fold(
                onSuccess = { wavBytes ->
                    internalState = RecognitionState.IDENTIFYING
                    internalProgress = 1f
                    internalRemainingSeconds = null
                    internalStatusTitle = "Identifying song…"
                    internalStatusSubtitle = "Matching audio fingerprint"
                    val result = SongRecognizer.recognizeAudioWithEnhancement(
                        wavBytes = wavBytes,
                        onStageChanged = { attempt, total, stageLabel ->
                            internalStatusTitle = if (attempt > 1) "Filtering voice from music…" else "Identifying song…"
                            internalStatusSubtitle = stageLabel
                            internalStageBadge = if (attempt > 1) "Enhanced pass $attempt/$total" else null
                        }
                    )
                    result.fold(
                        onSuccess = { song ->
                            RecognitionHistoryStore.add(context, song)
                            recognizedSong = song
                            internalState = RecognitionState.SUCCESS
                        },
                        onFailure = { err ->
                            errorMessage = err.message ?: "Could not recognize audio"
                            internalState = RecognitionState.ERROR
                        }
                    )
                },
                onFailure = { err ->
                    errorMessage = err.message ?: "Audio capture failed"
                    internalState = RecognitionState.ERROR
                }
            )
        }
    }

    val activityResultRegistryOwner = LocalActivityResultRegistryOwner.current
    val permissionLauncher = if (activityResultRegistryOwner != null) {
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            if (isGranted) {
                startListening()
            } else {
                internalState = RecognitionState.PERMISSION_NEEDED
            }
        }
    } else null

    LaunchedEffect(Unit) {
        if (state == RecognitionState.LISTENING && !externallyManagedListening) {
            startListening()
        }
    }

    val headerSubtitle = when (state) {
        RecognitionState.LISTENING -> "Live music radar"
        RecognitionState.IDENTIFYING -> "Voice-resistant matching"
        RecognitionState.SUCCESS -> "Track matched"
        RecognitionState.PERMISSION_NEEDED -> "Microphone required"
        RecognitionState.ERROR -> "Try moving closer to audio"
    }

    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val primaryBtnContainer = if (isDarkSurface) Color.White else Color(0xFF141414)
    val primaryBtnContent = if (isDarkSurface) Color(0xFF141414) else Color.White

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                activeJob?.cancel()
                onDismiss()
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .navigationBarsPadding()
                .padding(bottom = 10.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { /* Consume touches inside card */ },
            shape = RoundedCornerShape(30.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
            tonalElevation = 8.dp,
            shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Drag pill
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
                )

                // Branded Header matching in-app sheets
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        VybeRadarHeaderBrand(
                            title = "VYBE Radar",
                            subtitle = if (showHistory) "Past Radar identifications" else headerSubtitle,
                            isActive = !showHistory && (state == RecognitionState.LISTENING || state == RecognitionState.IDENTIFYING)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VybeRadarHistoryButton(
                            hasHistory = historyEntries.isNotEmpty(),
                            onClick = { showHistory = !showHistory }
                        )
                        VybeRadarCloseButton(
                            onClick = {
                                activeJob?.cancel()
                                onDismiss()
                            }
                        )
                    }
                }

                // Dynamic Content inside unified Bento card containers
                if (showHistory) {
                    VybeRadarHistoryPanel(
                        entries = historyEntries,
                        onPlayEntry = { entry ->
                            onPlaySong(entry.toRecognizedSong())
                        },
                        onPlayEntryFromTime = { entry ->
                            onPlayFromTime(entry.toRecognizedSong())
                        },
                        onRemoveEntry = { entry ->
                            RecognitionHistoryStore.remove(context, entry.id)
                        },
                        onClearAll = {
                            RecognitionHistoryStore.clear(context)
                        }
                    )
                } else AnimatedContent(
                    targetState = state,
                    transitionSpec = {
                        (slideInVertically { it / 4 } + fadeIn()).togetherWith(
                            slideOutVertically { -it / 4 } + fadeOut()
                        )
                    },
                    label = "SongSearchState"
                ) { currentState ->
                    when (currentState) {
                        RecognitionState.PERMISSION_NEEDED -> {
                            Surface(
                                shape = RoundedCornerShape(26.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 18.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(60.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = MaterialSymbolIcon("mic", filled = true),
                                            contentDescription = null,
                                            tint = primaryBtnContainer,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                    Text(
                                        text = "Microphone Permission Needed",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "VYBE Radar listens through your microphone or system audio to identify music from Reels, Shorts, and nearby speakers.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Button(
                                        onClick = {
                                            if (permissionLauncher != null) {
                                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            } else {
                                                val permIntent = Intent(context, SongRecognitionDialogActivity::class.java).apply {
                                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                                }
                                                context.startActivity(permIntent)
                                                onDismiss()
                                            }
                                        },
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = primaryBtnContainer,
                                            contentColor = primaryBtnContent
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                    ) {
                                        Text("Grant Microphone Access", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        RecognitionState.LISTENING, RecognitionState.IDENTIFYING -> {
                            val isAnalyzing = currentState == RecognitionState.IDENTIFYING
                            Surface(
                                shape = RoundedCornerShape(26.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 18.dp)
                                ) {
                                    VybeSonarVisualizer(
                                        isListening = !isAnalyzing,
                                        isAnalyzing = isAnalyzing
                                    )

                                    VybeRecognitionProgressPanel(
                                        progress = if (isAnalyzing) 1f else displayedProgress,
                                        title = displayedTitle,
                                        subtitle = displayedSubtitle,
                                        remainingSeconds = displayedRemaining,
                                        stageBadge = displayedStageBadge,
                                        isIndeterminateAnalysis = isAnalyzing
                                    )

                                    Surface(
                                        onClick = {
                                            activeJob?.cancel()
                                            onDismiss()
                                        },
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        modifier = Modifier.height(40.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(horizontal = 22.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "Stop",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        RecognitionState.SUCCESS -> {
                            val song = recognizedSong
                            if (song != null) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    VybeRecognizedTrackCard(song = song)

                                    VybeRecognizedActionButtons(
                                        song = song,
                                        onPlaySong = onPlaySong,
                                        onPlayFromTime = onPlayFromTime,
                                        secondaryActionLabel = "Share",
                                        secondaryActionIcon = "share",
                                        onSecondaryAction = { onShareSong(song) },
                                        extraActionLabel = "Listen Again",
                                        extraActionIcon = "refresh",
                                        onExtraAction = {
                                            if (onRetry != null) onRetry() else startListening()
                                        }
                                    )
                                }
                            }
                        }

                        RecognitionState.ERROR -> {
                            Surface(
                                shape = RoundedCornerShape(26.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 18.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(60.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.errorContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = MaterialSymbolIcon("graphic_eq"),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                    Text(
                                        text = "No Song Found",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = errorMessage.ifBlank {
                                            "Keep the music playing clearly and try again."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Button(
                                        onClick = {
                                            if (onRetry != null) onRetry() else startListening()
                                        },
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = primaryBtnContainer,
                                            contentColor = primaryBtnContent
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = MaterialSymbolIcon("refresh"),
                                            contentDescription = null,
                                            tint = primaryBtnContent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Try Again", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
