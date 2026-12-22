/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.components.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon

/**
 * Computes calm, smooth download progress (`0f..1f` if determinate, or `null` while connecting).
 */
@Composable
fun rememberSmoothedDownloadProgress(
    isDownloading: Boolean,
    rawProgress: Float?,
    label: String = "downloadProgress"
): Float? {
    if (!isDownloading) return null
    val determinateTarget = rawProgress?.takeIf { it >= 0f }?.coerceIn(0f, 1f) ?: return null
    val animated by animateFloatAsState(
        targetValue = determinateTarget,
        animationSpec = tween(durationMillis = 220, easing = LinearEasing),
        label = label
    )
    return animated
}

/**
 * Summarizes overall active download progress (`null` if no determinate downloads yet).
 */
fun computeAggregateDownloadProgress(progressMap: Map<String, Float>): Float? {
    if (progressMap.isEmpty()) return null
    val determinate = progressMap.values.filter { it >= 0f }
    if (determinate.isEmpty()) return null
    return (determinate.sum() / progressMap.size.toFloat()).coerceIn(0f, 1f)
}

/**
 * Formats a downloaded audio file size into a compact human-readable label (e.g. `6.4 MB`).
 * Returns an empty string when [bytes] is non-positive / unavailable.
 */
fun formatDownloadFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    return when {
        bytes >= 1_073_741_824L -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)
        bytes >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

/**
 * Shows the download icon itself inside a circular progress ring while downloading,
 * `download_done` once completed, and standard `download` when idle.
 */
@Composable
fun CircularDownloadStatusIcon(
    isDownloaded: Boolean,
    isDownloading: Boolean,
    progress: Float? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = tint.copy(alpha = 0.22f),
    modifier: Modifier = Modifier,
    ringSize: Dp = 24.dp,
    iconSize: Dp = 14.dp,
    strokeWidth: Dp = 2.2.dp,
    idleIconSize: Dp = 20.dp
) {
    val smoothedProgress = rememberSmoothedDownloadProgress(
        isDownloading = isDownloading,
        rawProgress = progress
    )

    if (isDownloading) {
        Box(
            modifier = modifier.size(ringSize),
            contentAlignment = Alignment.Center
        ) {
            if (smoothedProgress != null) {
                CircularProgressIndicator(
                    progress = { smoothedProgress },
                    modifier = Modifier.fillMaxSize(),
                    color = tint,
                    trackColor = trackColor,
                    strokeWidth = strokeWidth,
                    strokeCap = StrokeCap.Round
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.fillMaxSize(),
                    color = tint,
                    trackColor = trackColor,
                    strokeWidth = strokeWidth,
                    strokeCap = StrokeCap.Round
                )
            }
            Icon(
                imageVector = MaterialSymbolIcon("download"),
                contentDescription = stringResource(R.string.streaming_downloading),
                tint = tint,
                modifier = Modifier.size(iconSize)
            )
        }
    } else if (isDownloaded) {
        Icon(
            imageVector = MaterialSymbolIcon("download_done", filled = true),
            contentDescription = stringResource(R.string.streaming_downloaded),
            tint = tint,
            modifier = modifier.size(idleIconSize)
        )
    } else {
        Icon(
            imageVector = MaterialSymbolIcon("download"),
            contentDescription = stringResource(R.string.streaming_download),
            tint = tint,
            modifier = modifier.size(idleIconSize)
        )
    }
}

/**
 * Full-card download fill & calm sweep overlay so active downloads animate smoothly across the
 * whole song card (`Library`, `Home`, `Search`).
 */
@Composable
fun DownloadCardProgressFill(
    isDownloading: Boolean,
    progress: Float?,
    modifier: Modifier = Modifier,
    fillColor: Color = MaterialTheme.colorScheme.primaryContainer,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    if (!isDownloading) return
    val smoothedProgress = rememberSmoothedDownloadProgress(
        isDownloading = true,
        rawProgress = progress,
        label = "cardDownloadFill"
    )
    val infiniteTransition = rememberInfiniteTransition(label = "downloadCardSweep")
    val sweepOffset by infiniteTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "downloadCardSweepOffset"
    )

    Box(
        modifier = modifier.drawWithCache {
            val fillWidth = if (smoothedProgress != null) {
                size.width * smoothedProgress.coerceIn(0.02f, 1f)
            } else {
                0f
            }
            val sweepBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    fillColor.copy(alpha = 0.24f),
                    accentColor.copy(alpha = 0.14f),
                    fillColor.copy(alpha = 0.24f),
                    Color.Transparent
                ),
                startX = size.width * (sweepOffset - 0.35f),
                endX = size.width * (sweepOffset + 0.35f)
            )
            onDrawBehind {
                if (fillWidth > 0f) {
                    drawRect(
                        color = fillColor.copy(alpha = 0.28f),
                        size = size.copy(width = fillWidth)
                    )
                    val edgeWidth = minOf(24.dp.toPx(), fillWidth)
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.16f),
                                Color.Transparent
                            ),
                            startX = (fillWidth - edgeWidth).coerceAtLeast(0f),
                            endX = fillWidth
                        ),
                        topLeft = Offset((fillWidth - edgeWidth).coerceAtLeast(0f), 0f),
                        size = size.copy(width = edgeWidth)
                    )
                }
                drawRect(brush = sweepBrush)
            }
        }
    )
}

/**
 * Calm, accurate bottom progress indicator inside downloading song cards.
 */
@Composable
fun DownloadCardBottomProgressBar(
    isDownloading: Boolean,
    progress: Float?,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.18f)
) {
    if (!isDownloading) return
    val smoothedProgress = rememberSmoothedDownloadProgress(
        isDownloading = true,
        rawProgress = progress,
        label = "bottomDownloadBar"
    )
    if (smoothedProgress != null) {
        LinearProgressIndicator(
            progress = { smoothedProgress },
            modifier = modifier
                .fillMaxWidth()
                .height(3.dp)
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = color,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round,
            drawStopIndicator = {}
        )
    } else {
        LinearProgressIndicator(
            modifier = modifier
                .fillMaxWidth()
                .height(3.dp)
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = color,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round
        )
    }
}

/**
 * Circular download overlay badge used on bottom-bar / navigation-rail Library icons while
 * downloads are actively running, so users see real circular progress from Home or any screen.
 */
@Composable
fun NavigationBarDownloadProgressIcon(
    tint: Color,
    progress: Float?,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp
) {
    val smoothed = rememberSmoothedDownloadProgress(
        isDownloading = true,
        rawProgress = progress,
        label = "navDownloadProgress"
    )
    val track = tint.copy(alpha = 0.24f)

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        if (smoothed != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 2.2.dp.toPx()
                drawArc(
                    color = track,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
                drawArc(
                    color = tint,
                    startAngle = -90f,
                    sweepAngle = 360f * smoothed,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        } else {
            CircularProgressIndicator(
                modifier = Modifier.fillMaxSize(),
                color = tint,
                trackColor = track,
                strokeWidth = 2.2.dp,
                strokeCap = StrokeCap.Round
            )
        }
        Icon(
            imageVector = MaterialSymbolIcon("download"),
            contentDescription = stringResource(R.string.streaming_downloading),
            tint = tint,
            modifier = Modifier.size(size * 0.56f)
        )
    }
}
