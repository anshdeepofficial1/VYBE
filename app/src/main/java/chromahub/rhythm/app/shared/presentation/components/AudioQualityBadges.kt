/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.components

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import chromahub.rhythm.app.R
import chromahub.rhythm.app.features.streaming.data.provider.ResolvedPlaybackFormat
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import chromahub.rhythm.app.infrastructure.service.player.AudioCacheManager
import chromahub.rhythm.app.shared.data.model.PlaybackQualityInfo
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.util.AudioFormatDetector
import chromahub.rhythm.app.util.AudioQualityDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Quality level for badge styling
 */
private enum class QualityLevel {
    EXCELLENT,  // Studio Master, Dolby Atmos/TrueHD, DTS-HD MA
    GOOD,       // Hi-Res Lossless, CD Quality Lossless
    STANDARD    // Dolby Digital, DTS, High-quality lossy
}

private data class LossyTier(val label: String, val iconRes: Int, val level: QualityLevel)

private fun lossyTier(description: String, label: String = ""): LossyTier {
    val bitrate = Regex("""(?<!\d)(\d{2,3})\s*(?:k|kbps)""", RegexOption.IGNORE_CASE)
        .find("$description $label")
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
        ?: 0
    val deliveredLabel = if (bitrate > 0) "$bitrate kbps" else "Lossy"
    return when {
        bitrate >= 256 || label.contains("HQ", ignoreCase = true) ->
            LossyTier(deliveredLabel, R.drawable.ic_hq, QualityLevel.GOOD)
        bitrate in 1..112 || label.contains("LQ", ignoreCase = true) ->
            LossyTier(deliveredLabel, R.drawable.ic_lq, QualityLevel.STANDARD)
        else -> LossyTier(deliveredLabel, R.drawable.ic_sq, QualityLevel.STANDARD)
    }
}

private fun PlaybackQualityInfo.toAudioQuality(): AudioQualityDetector.AudioQuality =
    AudioQualityDetector.AudioQuality(
        qualityType = qualityType,
        qualityLabel = qualityLabel,
        qualityDescription = qualityDescription,
        isLossless = isLossless,
        isHiRes = isHiRes,
        isDolby = isDolby,
        isDTS = isDTS,
        bitDepthEstimate = decodedBitDepth,
        category = qualityCategory.ifBlank {
            if (qualityType == AudioQualityDetector.QualityType.LOSSY_COMPRESSED) "Lossy" else "Lossless"
        }
    )

/**
 * Resolves the verified quality for both local and streaming songs. Unresolved streaming songs
 * without cached or recorded format metadata return [AudioQualityDetector.QualityType.UNKNOWN] so
 * no guessed "SQ" tag is painted before the real stream is discovered.
 */
private suspend fun resolveSongAudioQuality(
    context: Context,
    song: Song,
    playbackQuality: PlaybackQualityInfo?
): AudioQualityDetector.AudioQuality? {
    if (playbackQuality != null) {
        return playbackQuality.toAudioQuality()
    }
    return withContext(Dispatchers.IO) {
        try {
            val isStreamingScheme = song.uri.scheme.equals("streaming", ignoreCase = true)
            val resolvedFormat = if (isStreamingScheme) ResolvedPlaybackFormat.get(song.id) else null
            val cachedMeta = if (isStreamingScheme && resolvedFormat == null) {
                AudioCacheManager.getAnyCachedFormat(context, song.id)
            } else null

            if (isStreamingScheme && resolvedFormat == null && cachedMeta == null) {
                return@withContext AudioQualityDetector.detectQuality("Unknown", 0, 0)
            }

            val effectiveCodec = song.codec?.takeIf {
                it.isNotBlank() && !it.equals("Unknown", ignoreCase = true)
            } ?: resolvedFormat?.codec ?: cachedMeta?.codec
            val effectiveBitrateBps = song.bitrate?.takeIf { it > 0 }
                ?: resolvedFormat?.bitrate?.takeIf { it > 0 }
                ?: cachedMeta?.bitrate?.takeIf { it > 0 }
                ?: 0
            val effectiveSampleRate = song.sampleRate?.takeIf { it > 0 }
                ?: resolvedFormat?.sampleRate?.takeIf { it > 0 }
                ?: cachedMeta?.sampleRate?.takeIf { it > 0 }
                ?: 0
            val effectiveBitDepth = resolvedFormat?.bitDepth?.takeIf { it > 0 }
                ?: cachedMeta?.bitDepth?.takeIf { it > 0 }
                ?: 0

            if (isStreamingScheme &&
                effectiveCodec.isNullOrBlank() &&
                effectiveBitrateBps <= 0 &&
                effectiveSampleRate <= 0
            ) {
                return@withContext AudioQualityDetector.detectQuality("Unknown", 0, 0)
            }

            val enrichedSong = song.copy(
                codec = effectiveCodec ?: song.codec,
                bitrate = if (effectiveBitrateBps > 0) effectiveBitrateBps else song.bitrate,
                sampleRate = if (effectiveSampleRate > 0) effectiveSampleRate else song.sampleRate
            )
            val formatInfo = AudioFormatDetector.detectFormat(context, enrichedSong.uri, enrichedSong)
            val bitrateKbps = if (effectiveBitrateBps > 0) effectiveBitrateBps / 1000 else formatInfo.bitrateKbps.coerceAtLeast(0)
            val sampleRateHz = if (effectiveSampleRate > 0) effectiveSampleRate else formatInfo.sampleRateHz.coerceAtLeast(0)
            val bitDepth = maxOf(effectiveBitDepth, formatInfo.bitDepth)
            val channelCount = (enrichedSong.channels ?: 0).takeIf { it > 0 }
                ?: formatInfo.channelCount.takeIf { it > 0 }
                ?: 2

            AudioQualityDetector.detectQuality(
                codec = formatInfo.codec,
                sampleRateHz = sampleRateHz,
                bitrateKbps = bitrateKbps,
                bitDepth = bitDepth,
                channelCount = channelCount
            )
        } catch (e: Exception) {
            Log.e("AudioQualityBadges", "Failed to detect audio quality for ${song.id}", e)
            null
        }
    }
}

private fun qualityIconResource(quality: AudioQualityDetector.AudioQuality): Int? = when (quality.qualityType) {
    AudioQualityDetector.QualityType.DSD_HIGH_RES,
    AudioQualityDetector.QualityType.HI_RES_STUDIO_MASTER,
    AudioQualityDetector.QualityType.HI_RES_LOSSLESS -> R.drawable.ic_high_res
    AudioQualityDetector.QualityType.DOLBY_ATMOS,
    AudioQualityDetector.QualityType.DOLBY_LOSSLESS,
    AudioQualityDetector.QualityType.DOLBY_LOSSY_SURROUND -> R.drawable.ic_dolby
    AudioQualityDetector.QualityType.DTS_SURROUND -> R.drawable.ic_dts
    AudioQualityDetector.QualityType.MPEG_H_3D,
    AudioQualityDetector.QualityType.LOSSLESS_SURROUND -> R.drawable.ic_surround_sound
    AudioQualityDetector.QualityType.CD_QUALITY_LOSSLESS -> R.drawable.ic_hd
    AudioQualityDetector.QualityType.LOSSY_COMPRESSED ->
        lossyTier(quality.qualityDescription, quality.qualityLabel).iconRes
    AudioQualityDetector.QualityType.UNKNOWN -> null
}

@Composable
fun AudioQualityIcon(
    song: StreamingSong,
    modifier: Modifier = Modifier,
    iconSize: Dp = 32.dp,
    padding: Dp = 8.dp
) {
    val context = LocalContext.current
    val resolvedFormatVersion by ResolvedPlaybackFormat.version.collectAsState()
    var audioQuality by remember(song.id) { mutableStateOf<AudioQualityDetector.AudioQuality?>(null) }

    LaunchedEffect(song.id, resolvedFormatVersion, song.codec, song.bitrate, song.sampleRate, song.streamingUrl) {
        val playbackUri = song.getPlaybackUri().ifBlank { "streaming://track/${song.id}" }
        val tempSong = Song(
            id = song.id,
            title = song.title,
            artist = song.artist,
            album = song.album,
            albumId = song.albumId.orEmpty(),
            duration = song.duration,
            uri = playbackUri.toUri(),
            artworkUri = song.artworkUri?.takeIf { it.isNotBlank() }?.let(Uri::parse),
            albumArtist = song.albumArtist,
            trackNumber = song.trackNumber ?: 0,
            year = song.year ?: 0,
            genre = song.genre,
            bitrate = song.bitrate,
            sampleRate = song.sampleRate,
            channels = song.channels,
            codec = song.codec
        )
        audioQuality = resolveSongAudioQuality(context, tempSong, playbackQuality = null)
    }

    audioQuality?.let { quality ->
        if (quality.qualityType != AudioQualityDetector.QualityType.UNKNOWN) {
            qualityIconResource(quality)?.let { res ->
                Icon(
                    painter = painterResource(id = res),
                    contentDescription = quality.qualityLabel,
                    modifier = modifier
                        .padding(padding)
                        .size(iconSize),
                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )
            }
        }
    }
}

@Composable
fun AudioQualityIcon(
    song: Song,
    modifier: Modifier = Modifier,
    playbackQuality: PlaybackQualityInfo? = null,
    onClick: (() -> Unit)? = null,
    iconSize: Dp = 32.dp,
    padding: Dp = 8.dp,
    tint: Color? = null,
    autoHideAfterMs: Long = 0L,
    revealTrigger: Int = 0
) {
    val context = LocalContext.current
    val resolvedFormatVersion by ResolvedPlaybackFormat.version.collectAsState()
    var audioQuality by remember(song.id) { mutableStateOf<AudioQualityDetector.AudioQuality?>(null) }

    LaunchedEffect(song.id, playbackQuality, resolvedFormatVersion, song.codec, song.bitrate, song.sampleRate) {
        audioQuality = resolveSongAudioQuality(context, song, playbackQuality)
    }

    var autoHideVisible by remember(song.id) { mutableStateOf(false) }
    LaunchedEffect(song.id, audioQuality != null, revealTrigger) {
        if (autoHideAfterMs > 0L && audioQuality != null) {
            autoHideVisible = true
            delay(autoHideAfterMs)
            autoHideVisible = false
        }
    }

    audioQuality?.let { quality ->
        val shouldShowIcon = quality.qualityType != AudioQualityDetector.QualityType.UNKNOWN
        if (shouldShowIcon) {
            val iconRes = playbackQuality?.iconResId?.takeIf { it != 0 } ?: qualityIconResource(quality)
            iconRes?.let { res ->
                val qualityIcon = @Composable {
                    Icon(
                        painter = painterResource(id = res),
                        contentDescription = quality.qualityLabel,
                        modifier = Modifier
                            .clip(CircleShape)
                            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                            .padding(padding)
                            .size(iconSize),
                        tint = tint ?: MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                }
                if (autoHideAfterMs > 0L) {
                    AnimatedVisibility(
                        visible = autoHideVisible,
                        enter = fadeIn(animationSpec = tween(400)),
                        exit = fadeOut(animationSpec = tween(600)),
                        modifier = modifier
                    ) {
                        qualityIcon()
                    }
                } else {
                    Box(modifier = modifier) { qualityIcon() }
                }
            }
        }
    }
}

@Composable
fun AudioQualityBadges(
    song: Song,
    modifier: Modifier = Modifier,
    playbackQuality: PlaybackQualityInfo? = null,
    onClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val resolvedFormatVersion by ResolvedPlaybackFormat.version.collectAsState()
    var audioQuality by remember(song.id) { mutableStateOf<AudioQualityDetector.AudioQuality?>(null) }

    LaunchedEffect(song.id, playbackQuality, resolvedFormatVersion, song.codec, song.bitrate, song.sampleRate) {
        audioQuality = resolveSongAudioQuality(context, song, playbackQuality)
    }

    audioQuality?.let { quality ->
        val shouldShowBadges = quality.qualityType != AudioQualityDetector.QualityType.UNKNOWN
        if (shouldShowBadges) {
            Row(
                modifier = modifier.padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (quality.qualityType) {
                    AudioQualityDetector.QualityType.DSD_HIGH_RES -> {
                        QualityBadge(
                            text = quality.qualityLabel,
                            icon = R.drawable.ic_high_res,
                            qualityLevel = QualityLevel.EXCELLENT,
                            onClick = onClick
                        )
                    }

                    AudioQualityDetector.QualityType.HI_RES_STUDIO_MASTER -> {
                        QualityBadge(
                            text = stringResource(R.string.audioquality_studio_master),
                            icon = R.drawable.ic_high_res,
                            qualityLevel = QualityLevel.EXCELLENT,
                            onClick = onClick
                        )
                    }

                    AudioQualityDetector.QualityType.DOLBY_ATMOS -> {
                        QualityBadge(
                            text = "DOLBY ATMOS",
                            icon = R.drawable.ic_dolby,
                            qualityLevel = QualityLevel.EXCELLENT,
                            onClick = onClick
                        )
                    }

                    AudioQualityDetector.QualityType.DOLBY_LOSSLESS -> {
                        QualityBadge(
                            text = "DOLBY TRUEHD",
                            icon = R.drawable.ic_dolby,
                            qualityLevel = QualityLevel.EXCELLENT,
                            onClick = onClick
                        )
                    }

                    AudioQualityDetector.QualityType.DOLBY_LOSSY_SURROUND -> {
                        val badgeText = when {
                            quality.qualityLabel.contains("Plus", ignoreCase = true) -> "DOLBY DIGITAL+"
                            quality.qualityLabel.contains("AC-4", ignoreCase = true) -> "DOLBY AC-4"
                            else -> "DOLBY D"
                        }
                        QualityBadge(
                            text = badgeText,
                            icon = R.drawable.ic_dolby,
                            qualityLevel = QualityLevel.GOOD,
                            onClick = onClick
                        )
                    }

                    AudioQualityDetector.QualityType.MPEG_H_3D -> {
                        QualityBadge(
                            text = "MPEG-H 3D",
                            icon = R.drawable.ic_surround_sound,
                            qualityLevel = QualityLevel.EXCELLENT,
                            onClick = onClick
                        )
                    }

                    AudioQualityDetector.QualityType.DTS_SURROUND -> {
                        val badgeText = when {
                            quality.qualityLabel.contains("X", ignoreCase = true) -> "DTS:X"
                            quality.isLossless -> "DTS-HD MA"
                            else -> "DTS"
                        }
                        QualityBadge(
                            text = badgeText,
                            icon = R.drawable.ic_dts,
                            qualityLevel = if (quality.isLossless) QualityLevel.EXCELLENT else QualityLevel.STANDARD,
                            onClick = onClick
                        )
                    }

                    AudioQualityDetector.QualityType.LOSSLESS_SURROUND -> {
                        QualityBadge(
                            text = quality.qualityLabel.uppercase(),
                            icon = R.drawable.ic_surround_sound,
                            qualityLevel = QualityLevel.EXCELLENT,
                            onClick = onClick
                        )
                    }

                    AudioQualityDetector.QualityType.HI_RES_LOSSLESS -> {
                        QualityBadge(
                            text = stringResource(R.string.audioquality_hi_res_lossless),
                            icon = R.drawable.ic_high_res,
                            qualityLevel = QualityLevel.GOOD,
                            onClick = onClick
                        )
                    }

                    AudioQualityDetector.QualityType.CD_QUALITY_LOSSLESS -> {
                        QualityBadge(
                            text = stringResource(R.string.audioquality_lossless),
                            icon = R.drawable.ic_hd,
                            qualityLevel = QualityLevel.GOOD,
                            onClick = onClick
                        )
                    }

                    AudioQualityDetector.QualityType.LOSSY_COMPRESSED -> {
                        val tier = lossyTier(quality.qualityDescription, quality.qualityLabel)
                        QualityBadge(
                            text = tier.label,
                            icon = tier.iconRes,
                            qualityLevel = tier.level,
                            onClick = onClick
                        )
                    }

                    AudioQualityDetector.QualityType.UNKNOWN -> {}
                }
            }
        }
    }
}

/**
 * Material 3 Expressive Badge with flat container colors and no visual chrome
 */
@Composable
private fun QualityBadge(
    text: String,
    icon: Any,
    qualityLevel: QualityLevel,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        visible = true
    }
    val (containerColor, contentColor) = when (qualityLevel) {
        QualityLevel.EXCELLENT -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        QualityLevel.GOOD -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        QualityLevel.STANDARD -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    }
    val badgeShape = RoundedCornerShape(10.dp)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(220)) + scaleIn(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            initialScale = 0.94f
        ),
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .clip(badgeShape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            shape = badgeShape,
            color = containerColor,
            contentColor = contentColor,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (icon) {
                    is MaterialSymbolIcon -> {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = contentColor
                        )
                    }
                    is Int -> {
                        Icon(
                            painter = painterResource(id = icon),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = contentColor
                        )
                    }
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.6.sp
                    ),
                    color = contentColor
                )
            }
        }
    }
}

/**
 * Legacy badge composable for backwards compatibility
 */
@Composable
private fun LegacyQualityBadge(
    text: String,
    icon: MaterialSymbolIcon,
    qualityLevel: QualityLevel,
    modifier: Modifier = Modifier
) {
    val (containerColor, contentColor) = when (qualityLevel) {
        QualityLevel.EXCELLENT ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        QualityLevel.GOOD ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        QualityLevel.STANDARD ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    }

    AssistChip(
        onClick = { },
        label = {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
            )
        },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = containerColor,
            labelColor = contentColor,
            leadingIconContentColor = contentColor
        ),
        border = null,
        modifier = modifier.height(28.dp)
    )
}
