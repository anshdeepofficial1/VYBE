/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package chromahub.rhythm.app.features.streaming.presentation.components.bottomsheets

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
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
import chromahub.rhythm.app.features.streaming.domain.recognition.RecognitionHistoryStore
import chromahub.rhythm.app.features.streaming.domain.recognition.RecognizedSong
import chromahub.rhythm.app.features.streaming.domain.recognition.SongRecognizer
import chromahub.rhythm.app.features.streaming.infrastructure.service.RecognitionLaunchActivity
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRadarCloseButton
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRadarHeaderBrand
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRadarHistoryButton
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRadarHistoryPanel
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRadarOptionCard
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRecognitionProgressPanel
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRecognizedActionButtons
import chromahub.rhythm.app.features.streaming.presentation.components.VybeRecognizedTrackCard
import chromahub.rhythm.app.features.streaming.presentation.components.VybeSonarVisualizer
import chromahub.rhythm.app.features.streaming.presentation.components.vybeGroupedCardShape
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.RhythmAdaptiveModalSheet
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.SheetAdaptiveType
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.shared.presentation.components.icons.RhythmIcons
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.ceil

private enum class RecognitionUiState {
    SOURCE_CHOICE,
    HISTORY,
    PERMISSION_NEEDED,
    LISTENING,
    IDENTIFYING,
    SUCCESS,
    ERROR
}

@Composable
fun FindSongBottomSheet(
    onDismissRequest: () -> Unit,
    onPlayRecognizedSong: (RecognizedSong) -> Unit,
    onPlayRecognizedSongAt: ((RecognizedSong, Long) -> Unit)? = null,
    onSearchTrack: (RecognizedSong) -> Unit,
    openHistoryInitially: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        RecognitionHistoryStore.ensureLoaded(context)
    }
    val historyEntries by RecognitionHistoryStore.entries.collectAsState()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )

    var uiState by remember {
        mutableStateOf(if (openHistoryInitially) RecognitionUiState.HISTORY else RecognitionUiState.SOURCE_CHOICE)
    }

    var recordProgress by remember { mutableFloatStateOf(0f) }
    var remainingSeconds by remember { mutableStateOf<Int?>(8) }
    var statusTitle by remember { mutableStateOf("Listening for music…") }
    var statusSubtitle by remember { mutableStateOf("Hold your device near the audio source") }
    var stageBadge by remember { mutableStateOf<String?>(null) }
    var recognizedResult by remember { mutableStateOf<RecognizedSong?>(null) }
    var errorMessage by remember { mutableStateOf("") }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    fun startListening() {
        activeJob?.cancel()
        recordProgress = 0f
        remainingSeconds = 8
        statusTitle = "Listening for music…"
        statusSubtitle = "Keep the reel, speaker, or video playing"
        stageBadge = null
        SongRecognizer.configurationIssue()?.let { issue ->
            errorMessage = issue
            uiState = RecognitionUiState.ERROR
            return
        }
        uiState = RecognitionUiState.LISTENING
        activeJob = scope.launch {
            val captureMs = 8500L
            val recordResult = SongRecognizer.recordAudioSnippet(
                context = context,
                durationMs = captureMs,
                onProgress = { p ->
                    recordProgress = p
                    remainingSeconds = ceil((1f - p) * (captureMs / 1000f)).toInt().coerceAtLeast(1)
                }
            )

            recordResult.fold(
                onSuccess = { wavBytes ->
                    uiState = RecognitionUiState.IDENTIFYING
                    recordProgress = 1f
                    remainingSeconds = null
                    statusTitle = "Identifying track…"
                    statusSubtitle = "Matching audio fingerprint"
                    val recognitionResult = SongRecognizer.recognizeAudioWithEnhancement(
                        wavBytes = wavBytes,
                        onStageChanged = { attempt, total, stageLabel ->
                            statusTitle = if (attempt > 1) "Isolating music from voice…" else "Identifying track…"
                            statusSubtitle = stageLabel
                            stageBadge = if (attempt > 1) "Enhanced pass $attempt/$total" else null
                        }
                    )
                    recognitionResult.fold(
                        onSuccess = { song ->
                            RecognitionHistoryStore.add(context, song)
                            recognizedResult = song
                            uiState = RecognitionUiState.SUCCESS
                        },
                        onFailure = { error ->
                            errorMessage = error.message ?: "Could not identify song"
                            uiState = RecognitionUiState.ERROR
                        }
                    )
                },
                onFailure = { error ->
                    errorMessage = error.message ?: "Audio recording failed"
                    uiState = RecognitionUiState.ERROR
                }
            )
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            startListening()
        } else {
            uiState = RecognitionUiState.PERMISSION_NEEDED
        }
    }

    val headerSubtitle = when (uiState) {
        RecognitionUiState.SOURCE_CHOICE -> "Identify Reels, videos & nearby music"
        RecognitionUiState.HISTORY -> "Past Radar identifications"
        RecognitionUiState.PERMISSION_NEEDED -> "Microphone permission required"
        RecognitionUiState.LISTENING -> "Capturing audio sample"
        RecognitionUiState.IDENTIFYING -> "Voice-resistant matching"
        RecognitionUiState.SUCCESS -> "Track matched on VYBE"
        RecognitionUiState.ERROR -> "Try again closer to speaker"
    }

    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val primaryBtnContainer = if (isDarkSurface) Color.White else Color(0xFF141414)
    val primaryBtnContent = if (isDarkSurface) Color(0xFF141414) else Color.White

    RhythmAdaptiveModalSheet(
        adaptiveType = SheetAdaptiveType.COMPACT_DIALOG,
        modifier = Modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth(),
        onDismissRequest = {
            activeJob?.cancel()
            onDismissRequest()
        },
        sheetState = sheetState,
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
        },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    VybeRadarHeaderBrand(
                        title = "VYBE Radar",
                        subtitle = headerSubtitle,
                        isActive = uiState == RecognitionUiState.LISTENING || uiState == RecognitionUiState.IDENTIFYING
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VybeRadarHistoryButton(
                        hasHistory = historyEntries.isNotEmpty(),
                        onClick = {
                            uiState = if (uiState == RecognitionUiState.HISTORY) {
                                RecognitionUiState.SOURCE_CHOICE
                            } else {
                                RecognitionUiState.HISTORY
                            }
                        }
                    )
                    VybeRadarCloseButton(
                        onClick = {
                            activeJob?.cancel()
                            onDismissRequest()
                        }
                    )
                }
            }

            AnimatedContent(
                targetState = uiState,
                transitionSpec = {
                    (slideInVertically { it / 4 } + fadeIn()).togetherWith(
                        slideOutVertically { -it / 4 } + fadeOut()
                    )
                },
                label = "RecognitionUiStateTransition"
            ) { state ->
                when (state) {
                    RecognitionUiState.SOURCE_CHOICE -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Surface(
                                shape = RoundedCornerShape(26.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 18.dp)
                                ) {
                                    VybeSonarVisualizer(
                                        isListening = false,
                                        isAnalyzing = false,
                                        modifier = Modifier.size(116.dp)
                                    )

                                    Text(
                                        text = "Identify any playing track",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center
                                    )

                                    Text(
                                        text = "Capture internal app audio from Reels & videos cleanly or listen around you with your microphone.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            Column(
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                VybeRadarOptionCard(
                                    title = "Device Audio & Reels",
                                    subtitle = "Opens floating radar over active apps",
                                    iconName = "graphic_eq",
                                    emphasized = true,
                                    shape = vybeGroupedCardShape(index = 0, totalCount = 2),
                                    onClick = {
                                        val intent = Intent(context, RecognitionLaunchActivity::class.java).apply {
                                            putExtra(RecognitionLaunchActivity.EXTRA_MICROPHONE_ONLY, false)
                                        }
                                        context.startActivity(intent)
                                        onDismissRequest()
                                    }
                                )

                                VybeRadarOptionCard(
                                    title = "Use Microphone",
                                    subtitle = "Listen to speakers or ambient music nearby",
                                    iconName = "mic",
                                    emphasized = false,
                                    shape = vybeGroupedCardShape(index = 1, totalCount = 2),
                                    onClick = {
                                        val hasPermission = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (hasPermission) startListening()
                                        else uiState = RecognitionUiState.PERMISSION_NEEDED
                                    }
                                )
                            }
                        }
                    }

                    RecognitionUiState.HISTORY -> {
                        VybeRadarHistoryPanel(
                            entries = historyEntries,
                            onPlayEntry = { entry ->
                                onPlayRecognizedSong(entry.toRecognizedSong())
                                onDismissRequest()
                            },
                            onPlayEntryFromTime = { entry ->
                                val song = entry.toRecognizedSong()
                                if (onPlayRecognizedSongAt != null) {
                                    onPlayRecognizedSongAt(song, entry.timecodeMs)
                                } else {
                                    onPlayRecognizedSong(song)
                                }
                                onDismissRequest()
                            },
                            onRemoveEntry = { entry ->
                                RecognitionHistoryStore.remove(context, entry.id)
                            },
                            onClearAll = {
                                RecognitionHistoryStore.clear(context)
                            }
                        )
                    }

                    RecognitionUiState.PERMISSION_NEEDED -> {
                        Surface(
                            shape = RoundedCornerShape(26.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 20.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = MaterialSymbolIcon("mic", filled = true),
                                        contentDescription = null,
                                        tint = primaryBtnContainer,
                                        modifier = Modifier.size(30.dp)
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
                                    text = "To hear and identify songs playing near you, VYBE Radar needs access to your microphone.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )

                                Button(
                                    onClick = {
                                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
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
                                    Text("Grant Permission", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    RecognitionUiState.LISTENING, RecognitionUiState.IDENTIFYING -> {
                        val isAnalyzing = state == RecognitionUiState.IDENTIFYING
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
                                    .padding(horizontal = 20.dp, vertical = 20.dp)
                            ) {
                                VybeSonarVisualizer(
                                    isListening = !isAnalyzing,
                                    isAnalyzing = isAnalyzing
                                )

                                VybeRecognitionProgressPanel(
                                    progress = if (isAnalyzing) 1f else recordProgress,
                                    title = statusTitle,
                                    subtitle = statusSubtitle,
                                    remainingSeconds = remainingSeconds,
                                    stageBadge = stageBadge,
                                    isIndeterminateAnalysis = isAnalyzing
                                )

                                Surface(
                                    onClick = {
                                        activeJob?.cancel()
                                        onDismissRequest()
                                    },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    modifier = Modifier.height(42.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 24.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Cancel",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    RecognitionUiState.SUCCESS -> {
                        val song = recognizedResult
                        if (song != null) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                VybeRecognizedTrackCard(song = song)

                                VybeRecognizedActionButtons(
                                    song = song,
                                    onPlaySong = { matched ->
                                        onPlayRecognizedSong(matched)
                                        onDismissRequest()
                                    },
                                    onPlayFromTime = { matched ->
                                        if (onPlayRecognizedSongAt != null) {
                                            onPlayRecognizedSongAt(matched, matched.timecodeMs)
                                        } else {
                                            onPlayRecognizedSong(matched)
                                        }
                                        onDismissRequest()
                                    },
                                    secondaryActionLabel = "Search Track",
                                    secondaryActionIcon = "search",
                                    onSecondaryAction = {
                                        onSearchTrack(song)
                                        onDismissRequest()
                                    },
                                    extraActionLabel = "Find Another",
                                    extraActionIcon = "refresh",
                                    onExtraAction = { startListening() }
                                )
                            }
                        }
                    }

                    RecognitionUiState.ERROR -> {
                        Surface(
                            shape = RoundedCornerShape(26.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 20.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.errorContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = RhythmIcons.Close,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }

                                Text(
                                    text = "Could not identify song",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )

                                Text(
                                    text = errorMessage.ifBlank {
                                        "Make sure music is playing audibly nearby and try again."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )

                                Button(
                                    onClick = { startListening() },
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
                                        imageVector = RhythmIcons.Refresh,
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

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
