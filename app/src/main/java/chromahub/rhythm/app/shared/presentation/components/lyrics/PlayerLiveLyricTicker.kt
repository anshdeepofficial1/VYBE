/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.components.lyrics

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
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

/**
 * Smoothly interpolates [basePositionMs] on the display frame clock while [isPlaying] is true,
 * keeping synced lyrics crisp between ExoPlayer position updates without polling IPC overhead.
 */
@Composable
fun rememberSmoothPlaybackPositionMs(
    basePositionMs: Long,
    isPlaying: Boolean
): Long {
    if (!isPlaying) return basePositionMs

    var anchorPosMs by remember { mutableLongStateOf(basePositionMs) }
    var anchorFrameMs by remember { mutableLongStateOf(0L) }
    var livePosMs by remember { mutableLongStateOf(basePositionMs) }

    LaunchedEffect(basePositionMs, isPlaying) {
        anchorPosMs = basePositionMs
        livePosMs = basePositionMs
        anchorFrameMs = 0L
        while (isPlaying) {
            withFrameMillis { frameMs ->
                if (anchorFrameMs == 0L) {
                    anchorFrameMs = frameMs
                } else {
                    val delta = (frameMs - anchorFrameMs).coerceIn(0L, 120L)
                    livePosMs = anchorPosMs + delta
                }
            }
        }
    }
    return livePosMs
}

/**
 * KuGou Music inspired borderless inline karaoke lyric strip blended organically beneath the
 * player artwork. Features progressive active-line sweep + faint next-line preview and zero boxy chrome.
 */
@Composable
fun PlayerLiveLyricTicker(
    lyrics: LyricsData?,
    currentTimeMs: Long,
    onClick: () -> Unit,
    syncOffsetMs: Long = 0L,
    isPlaying: Boolean = true,
    darkOverlayStyle: Boolean = false,
    modifier: Modifier = Modifier
) {
    val wordByWordRaw = remember(lyrics) {
        lyrics?.getWordByWordLyricsOrNull()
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

    val lyricsText = remember(lyrics, parsedWordLines) {
        when {
            !lyrics?.syncedLyrics.isNullOrBlank() -> lyrics?.syncedLyrics.orEmpty()
            parsedWordLines.isNotEmpty() -> RhythmLyricsParser.toLRCFormat(parsedWordLines)
            else -> lyrics?.plainLyrics.orEmpty()
        }
    }

    val likelySynced = remember(lyricsText) {
        Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{0,3})?]").containsMatchIn(lyricsText)
    }

    val parsedLyrics by produceState<List<LyricLine>?>(if (likelySynced) null else emptyList(), lyricsText, likelySynced) {
        value = if (!likelySynced) emptyList() else withContext(Dispatchers.Default) {
            LyricsParser.parseLyrics(lyricsText)
        }
    }

    val smoothTimeMs = rememberSmoothPlaybackPositionMs(currentTimeMs, isPlaying)
    val adjustedTimeMs = (smoothTimeMs + syncOffsetMs).coerceAtLeast(0L)

    val activeWordPair = remember(parsedWordLines, adjustedTimeMs) {
        if (parsedWordLines.isEmpty()) {
            null
        } else {
            val activeIdx = parsedWordLines.indexOfLast {
                it.lineTimestamp <= adjustedTimeMs && it.plainLineText().isNotBlank()
            }.let { found ->
                if (found >= 0) found else parsedWordLines.indexOfFirst { it.plainLineText().isNotBlank() }
            }
            if (activeIdx >= 0) {
                val active = parsedWordLines[activeIdx]
                val next = ((activeIdx + 1) until parsedWordLines.size)
                    .firstOrNull { parsedWordLines[it].plainLineText().isNotBlank() }
                    ?.let { parsedWordLines[it] }
                active to next
            } else null
        }
    }

    val activeLineTriple = remember(parsedLyrics, adjustedTimeMs) {
        val list = parsedLyrics
        if (list.isNullOrEmpty()) {
            null
        } else {
            var low = 0
            var high = list.lastIndex
            var matchIdx = -1
            while (low <= high) {
                val mid = (low + high) ushr 1
                if (list[mid].timestamp <= adjustedTimeMs) {
                    matchIdx = mid
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }
            val resolvedIdx = if (matchIdx >= 0) {
                var idx = matchIdx
                while (idx > 0 && list[idx].text.isBlank()) idx--
                if (list[idx].text.isNotBlank()) idx else list.indexOfFirst { it.text.isNotBlank() }
            } else {
                list.indexOfFirst { it.text.isNotBlank() }
            }
            if (resolvedIdx >= 0) {
                val active = list[resolvedIdx]
                val next = ((resolvedIdx + 1) until list.size)
                    .firstOrNull { list[it].text.isNotBlank() }
                    ?.let { list[it] }
                Triple(active, next, resolvedIdx)
            } else null
        }
    }

    val plainFallbackLine = remember(lyrics, likelySynced, parsedWordLines) {
        if (!likelySynced && parsedWordLines.isEmpty() && lyrics?.isErrorMessage() != true) {
            lyrics?.plainLyrics
                ?.lineSequence()
                ?.map { it.trim() }
                ?.firstOrNull { it.isNotBlank() }
        } else {
            null
        }
    }

    val activeWordLine = activeWordPair?.first
    val nextWordLine = activeWordPair?.second
    val activeLine = activeLineTriple?.first
    val nextSyncedLine = activeLineTriple?.second

    val activeText = (activeWordLine?.plainLineText()?.takeIf { it.isNotBlank() }
        ?: activeLine?.text?.trim()?.takeIf { it.isNotBlank() }
        ?: plainFallbackLine)
        ?.lineSequence()
        ?.firstOrNull()
        ?.trim()

    val nextText = (nextWordLine?.plainLineText()?.takeIf { it.isNotBlank() }
        ?: nextSyncedLine?.text?.trim()?.takeIf { it.isNotBlank() })
        ?.lineSequence()
        ?.firstOrNull()
        ?.trim()
        ?.takeIf { !it.equals(activeText, ignoreCase = true) }

    val primaryTextColor = if (darkOverlayStyle) Color.White else MaterialTheme.colorScheme.onSurface
    val accentSweepColor = if (darkOverlayStyle) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 1f)
            .let { if (it == Color.Unspecified) Color.White else it }
    } else {
        MaterialTheme.colorScheme.primary
    }
    val karaokeStartColor = if (darkOverlayStyle) Color.White else accentSweepColor
    val karaokeEndColor = if (darkOverlayStyle) Color(0xFFBDF7D7).takeIf { darkOverlayStyle } ?: primaryTextColor else MaterialTheme.colorScheme.primary
    val unSpokenColor = if (darkOverlayStyle) {
        Color.White.copy(alpha = 0.44f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.48f)
    }
    val nextPreviewColor = if (darkOverlayStyle) {
        Color.White.copy(alpha = 0.42f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.50f)
    }
    val featherScrim = if (darkOverlayStyle) Color.Black.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.26f)
    val softFeatherBrush = remember(featherScrim) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0f to Color.Transparent,
                0.28f to featherScrim,
                0.72f to featherScrim,
                1f to Color.Transparent
            )
        )
    }
    val textShadow = remember(darkOverlayStyle) {
        if (darkOverlayStyle) Shadow(color = Color.Black.copy(alpha = 0.45f), blurRadius = 8f) else null
    }

    AnimatedVisibility(
        visible = !activeText.isNullOrBlank(),
        enter = fadeIn(tween(180)) + expandVertically(tween(180)),
        exit = fadeOut(tween(140)) + shrinkVertically(tween(140)),
        modifier = modifier
    ) {
        if (!activeText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(softFeatherBrush)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick
                    )
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    AnimatedContent(
                        targetState = activeText,
                        transitionSpec = {
                            (slideInVertically(animationSpec = spring(stiffness = Spring.StiffnessMedium)) { it / 3 } + fadeIn(tween(115)))
                                .togetherWith(slideOutVertically(animationSpec = spring(stiffness = Spring.StiffnessMedium)) { -it / 3 } + fadeOut(tween(90)))
                        },
                        label = "KuGouInlineLyricActiveTransition"
                    ) { currentText ->
                        val wordLine = activeWordLine
                        if (wordLine != null && wordLine.plainLineText() == currentText && wordLine.words.isNotEmpty()) {
                            val styled = buildAnnotatedString {
                                wordLine.words.forEachIndexed { idx, w ->
                                    val spoken = adjustedTimeMs >= w.timestamp
                                    val isCurrentWord = adjustedTimeMs in w.timestamp..w.endtime
                                    val wordColor = when {
                                        isCurrentWord -> karaokeStartColor
                                        spoken -> primaryTextColor
                                        else -> unSpokenColor
                                    }
                                    val weight = if (spoken) FontWeight.Bold else FontWeight.Medium
                                    withStyle(SpanStyle(fontWeight = weight, color = wordColor, shadow = textShadow)) {
                                        append(w.text)
                                    }
                                    if (!w.isPart && idx < wordLine.words.lastIndex) {
                                        append(" ")
                                    }
                                }
                            }
                            Text(
                                text = styled,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.5.sp,
                                    letterSpacing = 0.15.sp
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        } else {
                            // Progressive KuGou-style horizontal karaoke fill across line-timed lyrics
                            val lineStart = activeLine?.timestamp ?: 0L
                            val lineEnd = (nextSyncedLine?.timestamp ?: activeLine?.endTime ?: (lineStart + 3200L))
                                .coerceAtLeast(lineStart + 500L)
                            val lineProgress = if (activeLine != null) {
                                ((adjustedTimeMs - lineStart).toFloat() / (lineEnd - lineStart).toFloat())
                                    .coerceIn(0.05f, 1f)
                            } else 1f
                            val fadeTail = (lineProgress + 0.08f).coerceAtMost(1f)
                            val karaokeBrush = Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0f to karaokeStartColor,
                                    lineProgress to karaokeEndColor,
                                    fadeTail to unSpokenColor,
                                    1f to unSpokenColor
                                )
                            )
                            val textStyle = if (activeLine != null) {
                                TextStyle(
                                    brush = karaokeBrush,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.15.sp,
                                    shadow = textShadow
                                )
                            } else {
                                TextStyle(
                                    color = primaryTextColor,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.15.sp,
                                    shadow = textShadow
                                )
                            }
                            Text(
                                text = currentText,
                                style = textStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    if (!nextText.isNullOrBlank()) {
                        Text(
                            text = nextText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Normal,
                                letterSpacing = 0.1.sp,
                                shadow = textShadow
                            ),
                            color = nextPreviewColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun WordByWordLyricLine.plainLineText(): String = buildString {
    words.forEachIndexed { idx, w ->
        append(w.text)
        if (!w.isPart && idx < words.lastIndex) append(' ')
    }
}.trim()
