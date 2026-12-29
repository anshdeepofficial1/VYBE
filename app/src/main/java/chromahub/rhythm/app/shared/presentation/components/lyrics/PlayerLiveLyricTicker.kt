/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.components.lyrics

import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chromahub.rhythm.app.shared.data.model.LyricsData
import chromahub.rhythm.app.util.LyricLine
import chromahub.rhythm.app.util.LyricsParser
import chromahub.rhythm.app.util.RhythmLyricsParser
import chromahub.rhythm.app.util.WordByWordLyricLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

private val EchoDecelEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val SYNCED_TIMESTAMP_REGEX = Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{0,3})?]")
private const val INSTRUMENTAL_HOLD_FALLBACK_MS = 6_500L

private data class InlineLyricDisplayState(
    val key: String,
    val timestampMs: Long,
    val primaryText: String,
    val secondaryText: String?,
    val isPrimaryActive: Boolean,
    val wordLine: WordByWordLyricLine?
)

/**
 * Uninterrupted monotonic display-frame clock anchored to [basePositionMs].
 * Avoids restarting the frame loop on every ExoPlayer poll tick, eliminating freezes,
 * backward jumps, and stuttery karaoke sweeps across all lyric views.
 */
@Composable
fun rememberSmoothPlaybackPositionMs(
    basePositionMs: Long,
    isPlaying: Boolean
): Long {
    val latestBasePosMs by rememberUpdatedState(basePositionMs.coerceAtLeast(0L))
    var livePosMs by remember { mutableLongStateOf(basePositionMs.coerceAtLeast(0L)) }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) {
            livePosMs = latestBasePosMs
            return@LaunchedEffect
        }
        var lastObservedBaseMs = latestBasePosMs
        var lastBaseChangeFrameMs = 0L
        var lastFrameMs = 0L
        livePosMs = lastObservedBaseMs
        while (true) {
            withFrameMillis { frameMs ->
                val rawBase = latestBasePosMs
                if (lastFrameMs == 0L) {
                    lastFrameMs = frameMs
                    lastObservedBaseMs = rawBase
                    lastBaseChangeFrameMs = frameMs
                    livePosMs = rawBase
                } else {
                    if (rawBase != lastObservedBaseMs) {
                        lastObservedBaseMs = rawBase
                        lastBaseChangeFrameMs = frameMs
                    }
                    val dt = (frameMs - lastFrameMs).coerceIn(0L, 50L)
                    lastFrameMs = frameMs
                    // Extrapolate smoothly from the arrival frame of the latest MediaController poll
                    // so lyrics never lag behind Binder polling intervals by 30-100ms.
                    val pollAgeMs = (frameMs - lastBaseChangeFrameMs).coerceIn(0L, 120L)
                    val targetNow = lastObservedBaseMs + pollAgeMs
                    val diff = targetNow - livePosMs
                    if (abs(diff) > 200L) {
                        // Genuine seek, track switch, or stall catch-up: snap immediately.
                        livePosMs = targetNow.coerceAtLeast(0L)
                    } else if (abs(diff) <= 12L) {
                        // Hold smooth forward motion across negligible IPC jitter.
                        livePosMs = (livePosMs + dt).coerceAtLeast(0L)
                    } else {
                        // Tight PLL convergence (~80ms settle time) eliminates 100-200ms drift cleanly.
                        val correction = (diff * 0.42f).toLong().coerceIn(-18L, 28L)
                        val step = (dt + correction).coerceAtLeast(0L)
                        livePosMs = (livePosMs + step).coerceAtLeast(0L)
                    }
                }
            }
        }
    }

    return if (!isPlaying) basePositionMs.coerceAtLeast(0L) else livePosMs
}

/**
 * Echo Music-inspired transparent inline synced lyrics block floating cleanly directly
 * beneath album artwork (above the song title):
 * - Zero background fill, zero card/box, zero scrim strip, zero edge lines.
 * - Active line: bold bright ExtraBold text (crisp word highlights when TTML word timing exists).
 * - Next line (or upcoming line during intros/instrumental gaps): dimmed at 45% opacity.
 * - Exact Echo transition timing: 280ms upward slide (24dp in, 12dp out) + 180ms out fade,
 *   reversing direction on backward seeks and disabling transitions under Reduce Motion.
 * - Hidden when only plain unsynced lyrics exist.
 */
@Composable
fun PlayerLiveLyricTicker(
    lyrics: LyricsData?,
    currentTimeMs: Long,
    onClick: () -> Unit,
    syncOffsetMs: Long = 0L,
    isPlaying: Boolean = true,
    darkOverlayStyle: Boolean = false,
    activeTextColor: Color? = null,
    textAlign: TextAlign = TextAlign.Start,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }

    val safeLyrics = lyrics?.takeUnless { it.isErrorMessage() }
    val wordByWordRaw = remember(safeLyrics) {
        safeLyrics?.getWordByWordLyricsOrNull()
    }
    val parsedWordLines by produceState<List<WordByWordLyricLine>>(emptyList(), wordByWordRaw) {
        value = if (wordByWordRaw.isNullOrBlank()) {
            emptyList()
        } else {
            withContext(Dispatchers.Default) {
                RhythmLyricsParser.parseWordByWordLyrics(wordByWordRaw)
            }
        }
    }

    val syncedRaw = remember(safeLyrics, parsedWordLines) {
        when {
            safeLyrics != null && !safeLyrics.syncedLyrics.isNullOrBlank() -> safeLyrics.syncedLyrics.orEmpty()
            parsedWordLines.isNotEmpty() -> RhythmLyricsParser.toLRCFormat(parsedWordLines)
            else -> ""
        }
    }

    val hasSyncedTimestamps = remember(syncedRaw) {
        syncedRaw.isNotBlank() && SYNCED_TIMESTAMP_REGEX.containsMatchIn(syncedRaw)
    }

    val parsedLyrics by produceState<List<LyricLine>>(emptyList(), syncedRaw, hasSyncedTimestamps) {
        value = if (!hasSyncedTimestamps) {
            emptyList()
        } else {
            withContext(Dispatchers.Default) {
                LyricsParser.parseLyrics(syncedRaw)
            }
        }
    }

    val smoothTimeMs = rememberSmoothPlaybackPositionMs(currentTimeMs, isPlaying)
    val adjustedTimeMs = (smoothTimeMs + syncOffsetMs).coerceAtLeast(0L)

    val displayState = remember(parsedWordLines, parsedLyrics, adjustedTimeMs) {
        resolveInlineDisplayState(
            wordLines = parsedWordLines,
            syncedLines = parsedLyrics,
            adjustedTimeMs = adjustedTimeMs
        )
    }

    val resolvedActiveColor = activeTextColor ?: if (darkOverlayStyle) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val dimmedColor = resolvedActiveColor.copy(alpha = 0.45f)
    val subtleShadow = remember(darkOverlayStyle, activeTextColor) {
        if (darkOverlayStyle && activeTextColor == null) {
            Shadow(
                color = Color.Black.copy(alpha = 0.32f),
                offset = Offset(0f, 1.5f),
                blurRadius = 8f
            )
        } else {
            null
        }
    }

    val horizontalAlignment = when (textAlign) {
        TextAlign.Center -> Alignment.CenterHorizontally
        TextAlign.End, TextAlign.Right -> Alignment.End
        else -> Alignment.Start
    }
    val incomingTravelPx = with(density) { 24.dp.toPx().roundToInt() }
    val outgoingTravelPx = with(density) { 12.dp.toPx().roundToInt() }

    AnimatedVisibility(
        visible = displayState != null,
        enter = if (reduceMotion) {
            EnterTransition.None
        } else {
            fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                expandVertically(tween(240, easing = FastOutSlowInEasing))
        },
        exit = if (reduceMotion) {
            ExitTransition.None
        } else {
            fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                shrinkVertically(tween(180, easing = FastOutSlowInEasing))
        },
        modifier = modifier
    ) {
        if (displayState != null) {
            AnimatedContent(
                targetState = displayState,
                contentKey = { it.key },
                transitionSpec = {
                    if (reduceMotion) {
                        (EnterTransition.None togetherWith ExitTransition.None)
                            .using(SizeTransform(clip = false))
                    } else {
                        val movingBackward = targetState.timestampMs < initialState.timestampMs
                        val enterOffsetY = if (movingBackward) -incomingTravelPx else incomingTravelPx
                        val exitOffsetY = if (movingBackward) outgoingTravelPx else -outgoingTravelPx
                        (slideInVertically(tween(280, easing = EchoDecelEasing)) { enterOffsetY } +
                            fadeIn(tween(280, easing = EchoDecelEasing)))
                            .togetherWith(
                                slideOutVertically(tween(220, easing = EchoDecelEasing)) { exitOffsetY } +
                                    fadeOut(tween(180, easing = FastOutSlowInEasing))
                            )
                            .using(SizeTransform(clip = false))
                    }
                },
                label = "EchoInlineLyricTransition",
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick
                    )
                    .padding(vertical = 4.dp)
            ) { state ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = horizontalAlignment,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val activeWordLine = state.wordLine
                    if (state.isPrimaryActive && activeWordLine != null && activeWordLine.words.isNotEmpty()) {
                        val styled = buildAnnotatedString {
                            activeWordLine.words.forEachIndexed { idx, w ->
                                val spoken = adjustedTimeMs >= w.timestamp
                                val wordColor = if (spoken) resolvedActiveColor else dimmedColor
                                val wordWeight = if (spoken) FontWeight.ExtraBold else FontWeight.SemiBold
                                withStyle(
                                    SpanStyle(
                                        color = wordColor,
                                        fontWeight = wordWeight,
                                        shadow = subtleShadow
                                    )
                                ) {
                                    append(w.text)
                                }
                                if (!w.isPart && idx < activeWordLine.words.lastIndex) {
                                    append(" ")
                                }
                            }
                        }
                        Text(
                            text = styled,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 17.sp,
                                lineHeight = 22.sp,
                                letterSpacing = (-0.25).sp,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = textAlign,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = state.primaryText,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = if (state.isPrimaryActive) 17.sp else 15.sp,
                                lineHeight = if (state.isPrimaryActive) 22.sp else 20.sp,
                                letterSpacing = (-0.25).sp,
                                fontWeight = if (state.isPrimaryActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                                shadow = subtleShadow
                            ),
                            color = if (state.isPrimaryActive) resolvedActiveColor else dimmedColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = textAlign,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    val secondary = state.secondaryText
                    if (!secondary.isNullOrBlank()) {
                        Text(
                            text = secondary,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.5.sp,
                                lineHeight = 18.sp,
                                letterSpacing = (-0.1).sp,
                                fontWeight = FontWeight.Medium,
                                shadow = subtleShadow
                            ),
                            color = dimmedColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = textAlign,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

private fun resolveInlineDisplayState(
    wordLines: List<WordByWordLyricLine>,
    syncedLines: List<LyricLine>,
    adjustedTimeMs: Long
): InlineLyricDisplayState? {
    if (wordLines.isNotEmpty()) {
        val nonBlank = wordLines.filter { it.plainLineText().isNotBlank() }
        if (nonBlank.isNotEmpty()) {
            val activeIdx = nonBlank.indexOfLast { it.lineTimestamp <= adjustedTimeMs }
            if (activeIdx < 0) {
                // Intro: keep the first upcoming line dimmed at 45% until its timestamp.
                val upcoming = nonBlank.first()
                return InlineLyricDisplayState(
                    key = "w_pre_${upcoming.lineTimestamp}",
                    timestampMs = upcoming.lineTimestamp,
                    primaryText = upcoming.plainLineText().firstLine(),
                    secondaryText = null,
                    isPrimaryActive = false,
                    wordLine = null
                )
            }
            val current = nonBlank[activeIdx]
            val next = nonBlank.getOrNull(activeIdx + 1)
            val currentEnd = current.words.maxOfOrNull { it.endtime } ?: (current.lineTimestamp + 3_500L)
            if (next != null && adjustedTimeMs > currentEnd + 1_200L && next.lineTimestamp - adjustedTimeMs > 600L) {
                // Instrumental break after a word-timed line ended: dim the upcoming line.
                return InlineLyricDisplayState(
                    key = "w_gap_${next.lineTimestamp}",
                    timestampMs = next.lineTimestamp,
                    primaryText = next.plainLineText().firstLine(),
                    secondaryText = null,
                    isPrimaryActive = false,
                    wordLine = null
                )
            }
            val currentText = current.plainLineText().firstLine()
            val nextText = next?.plainLineText()?.firstLine()?.takeIf { !it.equals(currentText, ignoreCase = true) }
            return InlineLyricDisplayState(
                key = "w_${current.lineTimestamp}",
                timestampMs = current.lineTimestamp,
                primaryText = currentText,
                secondaryText = nextText,
                isPrimaryActive = true,
                wordLine = current
            )
        }
    }

    if (syncedLines.isEmpty()) return null

    var low = 0
    var high = syncedLines.lastIndex
    var matchIdx = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (syncedLines[mid].timestamp <= adjustedTimeMs) {
            matchIdx = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }

    if (matchIdx < 0) {
        val upcoming = syncedLines.firstOrNull { it.text.isNotBlank() } ?: return null
        return InlineLyricDisplayState(
            key = "s_pre_${upcoming.timestamp}",
            timestampMs = upcoming.timestamp,
            primaryText = upcoming.text.firstLine(),
            secondaryText = null,
            isPrimaryActive = false,
            wordLine = null
        )
    }

    val matched = syncedLines[matchIdx]
    val nextNonBlank = ((matchIdx + 1) until syncedLines.size)
        .firstOrNull { syncedLines[it].text.isNotBlank() }
        ?.let { syncedLines[it] }

    // Explicit blank timestamp marker in LRC indicates an instrumental break: show upcoming line dimmed.
    if (matched.text.isBlank()) {
        val upcoming = nextNonBlank ?: return null
        return InlineLyricDisplayState(
            key = "s_gap_${upcoming.timestamp}",
            timestampMs = upcoming.timestamp,
            primaryText = upcoming.text.firstLine(),
            secondaryText = null,
            isPrimaryActive = false,
            wordLine = null
        )
    }

    // Explicit endTime past an instrumental break also transitions to dimmed upcoming preview.
    val explicitEnd = matched.endTime
    if (nextNonBlank != null &&
        ((explicitEnd != null && adjustedTimeMs > explicitEnd + 1_200L && nextNonBlank.timestamp - adjustedTimeMs > 600L) ||
            (explicitEnd == null &&
                nextNonBlank.timestamp - matched.timestamp >= 9_000L &&
                adjustedTimeMs > matched.timestamp + INSTRUMENTAL_HOLD_FALLBACK_MS))
    ) {
        return InlineLyricDisplayState(
            key = "s_gap_${nextNonBlank.timestamp}",
            timestampMs = nextNonBlank.timestamp,
            primaryText = nextNonBlank.text.firstLine(),
            secondaryText = null,
            isPrimaryActive = false,
            wordLine = null
        )
    }

    val activeText = matched.text.firstLine()
    val nextText = nextNonBlank?.text?.firstLine()?.takeIf { !it.equals(activeText, ignoreCase = true) }
    return InlineLyricDisplayState(
        key = "s_${matched.timestamp}",
        timestampMs = matched.timestamp,
        primaryText = activeText,
        secondaryText = nextText,
        isPrimaryActive = true,
        wordLine = null
    )
}

private fun String.firstLine(): String =
    lineSequence().firstOrNull()?.trim().orEmpty()

private fun WordByWordLyricLine.plainLineText(): String = buildString {
    words.forEachIndexed { idx, w ->
        append(w.text)
        if (!w.isPart && idx < words.lastIndex) append(' ')
    }
}.trim()
