/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.components.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.shared.presentation.theme.dynamic.ActiveRhythmTheme
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeEffectTrigger
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeEffectType
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemePack
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Returns an accent color tailored for active progress indicators and scrubber bars when a
 * dynamic Rhythm theme is active, falling back to [defaultColor] otherwise.
 */
fun rhythmThemeProgressColor(
    activeTheme: ActiveRhythmTheme?,
    defaultColor: Color
): Color {
    if (activeTheme == null || !activeTheme.isTakeoverActive) return defaultColor
    return when (activeTheme.pack.effectType) {
        RhythmThemeEffectType.DOOM_GLITCH -> RhythmThemeEffectTrigger.currentDoomVariant().seedColor
        RhythmThemeEffectType.GOTHAM_RAIN_AND_SPOTLIGHT -> Color(0xFFF5C451)
        RhythmThemeEffectType.SPIDER_VERSE_CHROMATIC -> Color(0xFFFF2A6D)
        RhythmThemeEffectType.DUNE_SPICE_SHIMMER -> Color(0xFFE6B87D)
        RhythmThemeEffectType.PANDORA_BIOLUMINESCENCE -> Color(0xFF00F5D4)
        RhythmThemeEffectType.GALACTIC_HYPERSPACE -> Color(0xFF38BDF8)
        RhythmThemeEffectType.WINTER_SNOW_AND_SPARKLE -> {
            if (activeTheme.isNewYearSparkleActive) Color(0xFFFFD54F) else Color(0xFF38BDF8)
        }
        RhythmThemeEffectType.WIZARDING_MAGIC -> Color(0xFFF59E0B)
        RhythmThemeEffectType.NONE -> defaultColor
    }
}

/**
 * M3-Expressive atmospheric banner rendered on Home (and inside the Live Theme Preview dialog)
 * showcasing each theme pack's signature lighting, motif, tag, and instant burst trigger.
 */
@Composable
fun RhythmHomeMoodBanner(
    activeTheme: ActiveRhythmTheme,
    onTriggerEffect: () -> Unit,
    modifier: Modifier = Modifier,
    onClickBanner: (() -> Unit)? = null,
    overrideSubtitle: String? = null,
    onDismiss: (() -> Unit)? = null
) {
    val pack = activeTheme.pack
    val isDarkBg = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val primaryAccent = rhythmThemeProgressColor(activeTheme, pack.seedColor)
    val secondaryAccent = pack.secondaryAccentColor

    // Live midnight countdown on Dec 31 when Winter New Year sparkle is active
    var countdownText by remember(pack.id, activeTheme.isNewYearSparkleActive) {
        mutableStateOf<String?>(null)
    }
    LaunchedEffect(pack.id, activeTheme.isNewYearSparkleActive) {
        if (pack.effectType != RhythmThemeEffectType.WINTER_SNOW_AND_SPARKLE) {
            countdownText = null
            return@LaunchedEffect
        }
        while (true) {
            val now = LocalDateTime.now()
            val today = now.toLocalDate()
            countdownText = when {
                today.monthValue == 12 && today.dayOfMonth == 31 -> {
                    val midnight = today.plusDays(1).atStartOfDay()
                    val secs = Duration.between(now, midnight).seconds.coerceAtLeast(0L)
                    val h = secs / 3600L
                    val m = (secs % 3600L) / 60L
                    val s = secs % 60L
                    String.format(Locale.US, "New Year in %02d:%02d:%02d", h, m, s)
                }
                today.monthValue == 1 && today.dayOfMonth == 1 -> "Happy New Year!"
                else -> null
            }
            if (countdownText == null) break
            delay(1_000L)
        }
    }

    val motionTransition = rememberInfiniteTransition(label = "themeBannerPhase")
    val phase by motionTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bannerAnimPhase"
    )

    val containerBg = if (isDarkBg) {
        pack.darkSurfaceTint ?: MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val shape = RoundedCornerShape(28.dp)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .border(
                width = 1.dp,
                brush = Brush.horizontalGradient(
                    listOf(
                        primaryAccent.copy(alpha = if (isDarkBg) 0.36f else 0.28f),
                        secondaryAccent.copy(alpha = if (isDarkBg) 0.22f else 0.18f),
                        Color.Transparent
                    )
                ),
                shape = shape
            )
            .clickable { onClickBanner?.invoke() ?: onTriggerEffect() },
        shape = shape,
        color = containerBg,
        tonalElevation = 2.dp
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Scoped signature backdrop art for this pack (clean geometry & gradients only)
            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .clip(shape)
            ) {
                if (size.minDimension <= 1f) return@Canvas
                val baseWashAlpha = if (isDarkBg) 0.22f else 0.14f
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            primaryAccent.copy(alpha = baseWashAlpha),
                            secondaryAccent.copy(alpha = baseWashAlpha * 0.5f),
                            Color.Transparent
                        )
                    )
                )

                when (pack.effectType) {
                    RhythmThemeEffectType.GOTHAM_RAIN_AND_SPOTLIGHT -> {
                        val sweep = 0.45f + sin(phase * 2f * PI.toFloat()) * 0.22f
                        drawLine(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    primaryAccent.copy(alpha = if (isDarkBg) 0.26f else 0.18f),
                                    Color.Transparent
                                ),
                                start = Offset(size.width * 0.20f, -10.dp.toPx()),
                                end = Offset(size.width * sweep, size.height * 1.25f)
                            ),
                            start = Offset(size.width * 0.20f, -10.dp.toPx()),
                            end = Offset(size.width * sweep, size.height * 1.25f),
                            strokeWidth = size.width * 0.22f,
                            cap = StrokeCap.Round
                        )
                    }
                    RhythmThemeEffectType.SPIDER_VERSE_CHROMATIC -> {
                        val step = 12.dp.toPx()
                        for (ix in 0..7) {
                            for (iy in 0..4) {
                                val alpha = ((0.18f - ix * 0.018f).coerceAtLeast(0.03f)) *
                                    if (isDarkBg) 1f else 0.7f
                                drawCircle(
                                    color = secondaryAccent.copy(alpha = alpha),
                                    radius = 1.6.dp.toPx(),
                                    center = Offset(size.width - (ix + 1) * step, (iy + 1) * step)
                                )
                            }
                        }
                    }
                    RhythmThemeEffectType.DUNE_SPICE_SHIMMER -> {
                        val duneR = (size.width * 0.55f).coerceAtLeast(1f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    primaryAccent.copy(alpha = if (isDarkBg) 0.30f else 0.20f),
                                    secondaryAccent.copy(alpha = 0.08f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.85f, size.height * 0.88f),
                                radius = duneR
                            ),
                            radius = duneR,
                            center = Offset(size.width * 0.85f, size.height * 0.88f)
                        )
                    }
                    RhythmThemeEffectType.PANDORA_BIOLUMINESCENCE -> {
                        val pulse = 0.75f + 0.25f * sin(phase * 2f * PI.toFloat())
                        val pandoraR = (size.width * 0.45f).coerceAtLeast(1f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    primaryAccent.copy(alpha = 0.22f * pulse),
                                    secondaryAccent.copy(alpha = 0.14f * pulse),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.78f, size.height * 0.32f),
                                radius = pandoraR
                            ),
                            radius = pandoraR,
                            center = Offset(size.width * 0.78f, size.height * 0.32f)
                        )
                    }
                    RhythmThemeEffectType.GALACTIC_HYPERSPACE -> {
                        for (i in 0..14) {
                            val px = ((i * 67 + 19) % 100) / 100f * size.width
                            val py = ((i * 43 + 11) % 100) / 100f * size.height
                            drawCircle(
                                color = Color.White.copy(alpha = if (isDarkBg) 0.45f else 0.25f),
                                radius = (1.0f + (i % 2) * 0.6f).dp.toPx(),
                                center = Offset(px, py)
                            )
                        }
                    }
                    RhythmThemeEffectType.DOOM_GLITCH -> {
                        for (y in 1..6) {
                            val yy = size.height * (y / 7f)
                            drawLine(
                                color = primaryAccent.copy(alpha = 0.10f),
                                start = Offset(0f, yy),
                                end = Offset(size.width, yy),
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                    }
                    RhythmThemeEffectType.WIZARDING_MAGIC -> {
                        val candleGlowR = (size.width * 0.40f).coerceAtLeast(1f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    primaryAccent.copy(alpha = if (isDarkBg) 0.24f else 0.16f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.80f, size.height * 0.28f),
                                radius = candleGlowR
                            ),
                            radius = candleGlowR,
                            center = Offset(size.width * 0.80f, size.height * 0.28f)
                        )
                        for (i in 0..8) {
                            val sx = ((i * 53 + 17) % 100) / 100f * size.width
                            val sy = ((i * 37 + 9) % 100) / 100f * size.height
                            drawCircle(
                                color = Color(0xFFFDE68A).copy(alpha = if (isDarkBg) 0.55f else 0.35f),
                                radius = (1.0f + (i % 2) * 0.7f).dp.toPx(),
                                center = Offset(sx, sy)
                            )
                        }
                    }
                    else -> Unit
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val badgeLabel = pack.tagLabel.ifBlank { pack.id.uppercase(Locale.US) }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(primaryAccent.copy(alpha = if (isDarkBg) 0.20f else 0.16f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(primaryAccent)
                                )
                                Text(
                                    text = badgeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDarkBg) primaryAccent else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (pack.scheduleLabel.isNotBlank()) {
                            Text(
                                text = pack.scheduleLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f, fill = false),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = stringResource(pack.titleRes),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )

                    val resolvedSub = overrideSubtitle
                        ?: countdownText
                        ?: pack.descriptionRes?.let { stringResource(it) }
                        ?: ""
                    if (resolvedSub.isNotBlank()) {
                        Text(
                            text = resolvedSub,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = onTriggerEffect,
                        modifier = Modifier.size(38.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = primaryAccent.copy(alpha = 0.22f),
                            contentColor = if (isDarkBg) primaryAccent else MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Icon(
                            imageVector = MaterialSymbolIcon("auto_awesome", filled = true),
                            contentDescription = stringResource(R.string.exp_rhythm_themes_test_effect),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (onDismiss != null) {
                        androidx.compose.material3.IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = MaterialSymbolIcon("close"),
                                contentDescription = stringResource(R.string.rhythm_themes_hide_banner_cd),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Wraps the Player artwork container with non-intrusive, theme-specific perimeter accents
 * (Spider-Verse comic RGB offset, Dune rotating Astrolabe ring, Pandora Eywa aura, Galactic corner reticles,
 * Gotham spotlight halo, Doom scanner rim, Winter frost shimmer) while preserving [artworkShape] clipping.
 */
@Composable
fun RhythmPlayerArtworkEffect(
    activeTheme: ActiveRhythmTheme?,
    isPlaying: Boolean,
    artworkShape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    if (activeTheme == null || !activeTheme.isTakeoverActive || !activeTheme.effectsEnabled) {
        Box(modifier = modifier, content = content)
        return
    }

    val effectType = activeTheme.pack.effectType
    val primaryAccent = rhythmThemeProgressColor(activeTheme, activeTheme.pack.seedColor)
    val secondaryAccent = activeTheme.pack.secondaryAccentColor

    // Continuous angle state for Dune Astrolabe / gentle pulse, advances only when isPlaying
    var animClock by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(effectType, isPlaying) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val prev = lastNanos
                lastNanos = now
                if (prev > 0L && (isPlaying || effectType == RhythmThemeEffectType.PANDORA_BIOLUMINESCENCE)) {
                    val dt = ((now - prev) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    animClock += dt * (if (isPlaying) 1f else 0.35f)
                }
            }
        }
    }

    Box(modifier = modifier) {
        // 1. Back-layer halo / offset comic drop card behind artwork
        when (effectType) {
            RhythmThemeEffectType.SPIDER_VERSE_CHROMATIC -> {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .offset(x = (-4).dp, y = (-4).dp)
                        .border(2.dp, Color(0xFF05D9E8).copy(alpha = 0.72f), artworkShape)
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .offset(x = 4.dp, y = 4.dp)
                        .border(2.dp, Color(0xFFFF2A6D).copy(alpha = 0.72f), artworkShape)
                )
            }
            RhythmThemeEffectType.GOTHAM_RAIN_AND_SPOTLIGHT -> {
                Canvas(modifier = Modifier.matchParentSize()) {
                    if (size.minDimension <= 1f) return@Canvas
                    val r = (size.width * 0.78f).coerceAtLeast(1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFF5C451).copy(alpha = 0.24f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.08f),
                            radius = r
                        ),
                        radius = r,
                        center = Offset(size.width * 0.5f, size.height * 0.08f)
                    )
                }
            }
            RhythmThemeEffectType.PANDORA_BIOLUMINESCENCE -> {
                val breath = 0.72f + 0.28f * sin(animClock * 1.8f)
                Canvas(modifier = Modifier.matchParentSize()) {
                    if (size.minDimension <= 1f) return@Canvas
                    val r = (size.width * 0.68f).coerceAtLeast(1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                primaryAccent.copy(alpha = 0.26f * breath),
                                secondaryAccent.copy(alpha = 0.16f * breath),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.5f),
                            radius = r
                        ),
                        radius = r,
                        center = Offset(size.width * 0.5f, size.height * 0.5f)
                    )
                }
            }
            else -> Unit
        }

        // 2. Actual album artwork content (completely unobstructed!)
        content()

        // 3. Crisp perimeter accent overlay matching artworkShape or tactical corners
        Canvas(modifier = Modifier.matchParentSize()) {
            if (size.minDimension <= 1f) return@Canvas
            when (effectType) {
                RhythmThemeEffectType.DUNE_SPICE_SHIMMER -> {
                    val angleDeg = (animClock * 14f) % 360f
                    val ringRadius = (minOf(size.width, size.height) * 0.5f) - 2.dp.toPx()
                    val center = Offset(size.width * 0.5f, size.height * 0.5f)
                    rotate(degrees = angleDeg, pivot = center) {
                        drawCircle(
                            color = primaryAccent.copy(alpha = 0.42f),
                            radius = ringRadius,
                            center = center,
                            style = Stroke(width = 1.4.dp.toPx())
                        )
                        for (i in 0 until 8) {
                            val theta = (i * 45.0) * PI / 180.0
                            val rIn = ringRadius - 5.dp.toPx()
                            val rOut = ringRadius + 2.dp.toPx()
                            drawLine(
                                color = secondaryAccent.copy(alpha = 0.85f),
                                start = Offset(
                                    center.x + (cos(theta) * rIn).toFloat(),
                                    center.y + (sin(theta) * rIn).toFloat()
                                ),
                                end = Offset(
                                    center.x + (cos(theta) * rOut).toFloat(),
                                    center.y + (sin(theta) * rOut).toFloat()
                                ),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
                RhythmThemeEffectType.GALACTIC_HYPERSPACE -> {
                    val bracketLen = 18.dp.toPx()
                    val strokePx = 2.4.dp.toPx()
                    val c = primaryAccent.copy(alpha = 0.88f)
                    val redTick = Color(0xFFEF4444).copy(alpha = 0.85f)
                    // Top-left
                    drawLine(c, Offset(4f, 4f), Offset(4f + bracketLen, 4f), strokePx, StrokeCap.Round)
                    drawLine(c, Offset(4f, 4f), Offset(4f, 4f + bracketLen), strokePx, StrokeCap.Round)
                    // Top-right
                    drawLine(redTick, Offset(size.width - 4f, 4f), Offset(size.width - 4f - bracketLen, 4f), strokePx, StrokeCap.Round)
                    drawLine(redTick, Offset(size.width - 4f, 4f), Offset(size.width - 4f, 4f + bracketLen), strokePx, StrokeCap.Round)
                    // Bottom-left
                    drawLine(c, Offset(4f, size.height - 4f), Offset(4f + bracketLen, size.height - 4f), strokePx, StrokeCap.Round)
                    drawLine(c, Offset(4f, size.height - 4f), Offset(4f, size.height - 4f - bracketLen), strokePx, StrokeCap.Round)
                    // Bottom-right
                    drawLine(c, Offset(size.width - 4f, size.height - 4f), Offset(size.width - 4f - bracketLen, size.height - 4f), strokePx, StrokeCap.Round)
                    drawLine(c, Offset(size.width - 4f, size.height - 4f), Offset(size.width - 4f, size.height - 4f - bracketLen), strokePx, StrokeCap.Round)
                }
                RhythmThemeEffectType.DOOM_GLITCH -> {
                    val outline = artworkShape.createOutline(size, layoutDirection, this)
                    drawOutline(
                        outline = outline,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                primaryAccent.copy(alpha = 0.72f),
                                Color(0xFFCBD5E1).copy(alpha = 0.45f),
                                primaryAccent.copy(alpha = 0.72f)
                            )
                        ),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
                RhythmThemeEffectType.GOTHAM_RAIN_AND_SPOTLIGHT -> {
                    val outline = artworkShape.createOutline(size, layoutDirection, this)
                    drawOutline(
                        outline = outline,
                        color = primaryAccent.copy(alpha = 0.35f),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
                RhythmThemeEffectType.PANDORA_BIOLUMINESCENCE -> {
                    val outline = artworkShape.createOutline(size, layoutDirection, this)
                    drawOutline(
                        outline = outline,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                primaryAccent.copy(alpha = 0.65f),
                                secondaryAccent.copy(alpha = 0.55f)
                            )
                        ),
                        style = Stroke(width = 1.8.dp.toPx())
                    )
                }
                RhythmThemeEffectType.WINTER_SNOW_AND_SPARKLE -> {
                    val outline = artworkShape.createOutline(size, layoutDirection, this)
                    drawOutline(
                        outline = outline,
                        color = primaryAccent.copy(alpha = 0.42f),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
                RhythmThemeEffectType.WIZARDING_MAGIC -> {
                    val outline = artworkShape.createOutline(size, layoutDirection, this)
                    drawOutline(
                        outline = outline,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color(0xFFFDE68A).copy(alpha = 0.65f),
                                primaryAccent.copy(alpha = 0.48f),
                                secondaryAccent.copy(alpha = 0.42f)
                            )
                        ),
                        style = Stroke(width = 1.8.dp.toPx())
                    )
                }
                else -> Unit
            }
        }
    }
}

/**
 * Compact 44x58 portrait movie / seasonal poster thumbnail rendered via custom Canvas silhouettes,
 * emblems, and atmospheric lighting so each theme pack displays a rich recognizable poster card
 * instead of a plain color dot.
 */
@Composable
fun RhythmThemeMiniPoster(
    pack: RhythmThemePack,
    modifier: Modifier = Modifier
) {
    val posterShape = RoundedCornerShape(10.dp)
    val scratchPath = remember { Path() }
    val scratchPath2 = remember { Path() }
    Box(
        modifier = modifier
            .width(44.dp)
            .height(58.dp)
            .clip(posterShape)
            .border(1.dp, pack.seedColor.copy(alpha = 0.42f), posterShape)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas
            when (pack.effectType) {
                RhythmThemeEffectType.DOOM_GLITCH -> {
                    // Latverian Emerald Citadel + Masked Hood Silhouette
                    drawRect(
                        brush = Brush.verticalGradient(
                            listOf(Color(0xFF042012), Color(0xFF082E1B), Color(0xFF020D08))
                        )
                    )
                    val doomR = (w * 0.55f).coerceAtLeast(1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color(0xFF00E676).copy(alpha = 0.45f), Color.Transparent),
                            center = Offset(w * 0.5f, h * 0.42f),
                            radius = doomR
                        ),
                        radius = doomR,
                        center = Offset(w * 0.5f, h * 0.42f)
                    )
                    // Hooded cloak + steel mask faceplate
                    scratchPath.reset()
                    scratchPath.moveTo(w * 0.14f, h)
                    scratchPath.lineTo(w * 0.25f, h * 0.42f)
                    scratchPath.quadraticTo(w * 0.5f, h * 0.18f, w * 0.75f, h * 0.42f)
                    scratchPath.lineTo(w * 0.86f, h)
                    scratchPath.close()
                    drawPath(scratchPath, color = Color(0xFF064E3B))
                    drawOval(
                        color = Color(0xFF94A3B8),
                        topLeft = Offset(w * 0.34f, h * 0.36f),
                        size = Size(w * 0.32f, h * 0.28f)
                    )
                    // Glowing emerald mask eyes
                    drawCircle(Color(0xFF00FF87), radius = 1.8.dp.toPx(), center = Offset(w * 0.43f, h * 0.47f))
                    drawCircle(Color(0xFF00FF87), radius = 1.8.dp.toPx(), center = Offset(w * 0.57f, h * 0.47f))
                }
                RhythmThemeEffectType.GOTHAM_RAIN_AND_SPOTLIGHT -> {
                    // Rainy Gotham Skyline + Bat Searchlight + Cowl Silhouette
                    drawRect(
                        brush = Brush.verticalGradient(
                            listOf(Color(0xFF0B111E), Color(0xFF1E293B), Color(0xFF090D16))
                        )
                    )
                    // Golden Bat Searchlight Beam
                    scratchPath.reset()
                    scratchPath.moveTo(w * 0.16f, h)
                    scratchPath.lineTo(w * 0.58f, h * 0.14f)
                    scratchPath.lineTo(w * 0.92f, h * 0.26f)
                    scratchPath.lineTo(w * 0.32f, h)
                    scratchPath.close()
                    drawPath(scratchPath, color = Color(0xFFF5C451).copy(alpha = 0.32f))
                    drawCircle(Color(0xFFF5C451).copy(alpha = 0.55f), radius = 7.dp.toPx(), center = Offset(w * 0.72f, h * 0.24f))
                    // Jagged skyline silhouettes + sharp Batman cowl center
                    drawRect(Color(0xFF0F172A), topLeft = Offset(0f, h * 0.70f), size = Size(w * 0.24f, h * 0.30f))
                    drawRect(Color(0xFF0F172A), topLeft = Offset(w * 0.76f, h * 0.66f), size = Size(w * 0.24f, h * 0.34f))
                    scratchPath2.reset()
                    scratchPath2.moveTo(w * 0.18f, h)
                    scratchPath2.lineTo(w * 0.32f, h * 0.58f)
                    scratchPath2.lineTo(w * 0.34f, h * 0.42f) // Left ear
                    scratchPath2.lineTo(w * 0.42f, h * 0.54f)
                    scratchPath2.lineTo(w * 0.58f, h * 0.54f)
                    scratchPath2.lineTo(w * 0.66f, h * 0.42f) // Right ear
                    scratchPath2.lineTo(w * 0.68f, h * 0.58f)
                    scratchPath2.lineTo(w * 0.82f, h)
                    scratchPath2.close()
                    drawPath(scratchPath2, color = Color(0xFF020617))
                }
                RhythmThemeEffectType.SPIDER_VERSE_CHROMATIC -> {
                    // Multiverse Crimson-Ink Comic Backdrop + Webs + Expressive Mask Eyes
                    drawRect(
                        brush = Brush.linearGradient(
                            listOf(Color(0xFF1A0B2E), Color(0xFF991B1B), Color(0xFF0F172A))
                        )
                    )
                    // Corner web lines
                    val origin = Offset(w, 0f)
                    drawLine(Color.White.copy(alpha = 0.28f), origin, Offset(w * 0.75f, h * 0.55f), 0.9.dp.toPx())
                    drawLine(Color.White.copy(alpha = 0.28f), origin, Offset(w * 0.45f, h * 0.55f), 0.9.dp.toPx())
                    drawLine(Color.White.copy(alpha = 0.28f), origin, Offset(w * 0.15f, h * 0.55f), 0.9.dp.toPx())
                    // Suit Mask + Cyan/Magenta comic rim + Angular White Eyes
                    drawOval(
                        color = Color(0xFFDC2626),
                        topLeft = Offset(w * 0.22f, h * 0.24f),
                        size = Size(w * 0.56f, h * 0.54f)
                    )
                    scratchPath.reset()
                    scratchPath.moveTo(w * 0.28f, h * 0.44f)
                    scratchPath.lineTo(w * 0.45f, h * 0.50f)
                    scratchPath.lineTo(w * 0.35f, h * 0.57f)
                    scratchPath.close()
                    scratchPath2.reset()
                    scratchPath2.moveTo(w * 0.72f, h * 0.44f)
                    scratchPath2.lineTo(w * 0.55f, h * 0.50f)
                    scratchPath2.lineTo(w * 0.65f, h * 0.57f)
                    scratchPath2.close()
                    drawPath(scratchPath, Color(0xFF0F172A), style = Stroke(width = 2.dp.toPx()))
                    drawPath(scratchPath2, Color(0xFF0F172A), style = Stroke(width = 2.dp.toPx()))
                    drawPath(scratchPath, Color.White)
                    drawPath(scratchPath2, Color.White)
                }
                RhythmThemeEffectType.DUNE_SPICE_SHIMMER -> {
                    // Arrakis Sunset + Oversized Moon + Dunes + Falling Bomb Streak
                    drawRect(
                        brush = Brush.verticalGradient(
                            listOf(Color(0xFF2B170A), Color(0xFF9A3412), Color(0xFFE6B87D))
                        )
                    )
                    drawCircle(Color(0xFFFDE68A).copy(alpha = 0.85f), radius = 10.dp.toPx(), center = Offset(w * 0.54f, h * 0.36f))
                    scratchPath.reset()
                    scratchPath.moveTo(0f, h * 0.76f)
                    scratchPath.quadraticTo(w * 0.45f, h * 0.56f, w, h * 0.70f)
                    scratchPath.lineTo(w, h)
                    scratchPath.lineTo(0f, h)
                    scratchPath.close()
                    drawPath(scratchPath, color = Color(0xFF451A03))
                    // Diagonal falling spice meteor/bomb
                    drawLine(
                        Color(0xFFFFEDD5),
                        Offset(w * 0.22f, h * 0.14f),
                        Offset(w * 0.42f, h * 0.30f),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                RhythmThemeEffectType.PANDORA_BIOLUMINESCENCE -> {
                    // Pandora Abyss + Glowing Tree of Souls & Woodsprites
                    drawRect(
                        brush = Brush.verticalGradient(
                            listOf(Color(0xFF041226), Color(0xFF0B253A), Color(0xFF1E1B4B))
                        )
                    )
                    val pandoraR = (w * 0.6f).coerceAtLeast(1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color(0xFF00F5D4).copy(alpha = 0.45f), Color(0xFFA855F7).copy(alpha = 0.22f), Color.Transparent),
                            center = Offset(w * 0.5f, h * 0.48f),
                            radius = pandoraR
                        ),
                        radius = pandoraR,
                        center = Offset(w * 0.5f, h * 0.48f)
                    )
                    // Luminous Willow Crown & Trunk
                    drawLine(Color(0xFF0F172A), Offset(w * 0.5f, h * 0.96f), Offset(w * 0.5f, h * 0.52f), strokeWidth = 4.dp.toPx())
                    for (b in 0..4) {
                        val bx = w * (0.20f + b * 0.15f)
                        drawLine(
                            Color(0xFF00F5D4).copy(alpha = 0.72f),
                            Offset(w * 0.5f, h * 0.44f),
                            Offset(bx, h * 0.74f),
                            strokeWidth = 1.4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                    drawCircle(Color.White, 1.8.dp.toPx(), Offset(w * 0.26f, h * 0.26f))
                    drawCircle(Color(0xFF00F5D4), 1.5.dp.toPx(), Offset(w * 0.78f, h * 0.34f))
                }
                RhythmThemeEffectType.GALACTIC_HYPERSPACE -> {
                    // Deep Space Station Silhouette + Crossed Lightsaber Beams
                    drawRect(
                        brush = Brush.verticalGradient(
                            listOf(Color(0xFF030712), Color(0xFF0F172A), Color(0xFF1E1B4B))
                        )
                    )
                    drawCircle(Color(0xFF334155).copy(alpha = 0.6f), radius = 12.dp.toPx(), center = Offset(w * 0.74f, h * 0.26f))
                    drawCircle(Color.White.copy(alpha = 0.85f), 1.1.dp.toPx(), Offset(w * 0.22f, h * 0.18f))
                    drawCircle(Color(0xFF38BDF8), 1.3.dp.toPx(), Offset(w * 0.34f, h * 0.30f))
                    // Crossed Icy Blue & Crimson Plasma Blades
                    drawLine(Color(0xFF38BDF8), Offset(w * 0.24f, h * 0.84f), Offset(w * 0.76f, h * 0.38f), strokeWidth = 3.2.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(w * 0.24f, h * 0.84f), Offset(w * 0.76f, h * 0.38f), strokeWidth = 1.2.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(Color(0xFFEF4444), Offset(w * 0.76f, h * 0.84f), Offset(w * 0.24f, h * 0.38f), strokeWidth = 3.2.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(Color.White, Offset(w * 0.76f, h * 0.84f), Offset(w * 0.24f, h * 0.38f), strokeWidth = 1.2.dp.toPx(), cap = StrokeCap.Round)
                }
                RhythmThemeEffectType.WINTER_SNOW_AND_SPARKLE -> {
                    // Aurora Borealis + Snowy Pine Peaks + Warm Gold Star
                    drawRect(
                        brush = Brush.verticalGradient(
                            listOf(Color(0xFF0A192F), Color(0xFF0369A1), Color(0xFF0C4A6E))
                        )
                    )
                    // Aurora Glow Ribbon
                    val winterR = (w * 0.58f).coerceAtLeast(1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color(0xFF38BDF8).copy(alpha = 0.50f), Color.Transparent),
                            center = Offset(w * 0.5f, h * 0.26f),
                            radius = winterR
                        ),
                        radius = winterR,
                        center = Offset(w * 0.5f, h * 0.26f)
                    )
                    // Pine Silhouette
                    scratchPath.reset()
                    scratchPath.moveTo(w * 0.5f, h * 0.44f)
                    scratchPath.lineTo(w * 0.74f, h * 0.78f)
                    scratchPath.lineTo(w * 0.62f, h * 0.78f)
                    scratchPath.lineTo(w * 0.82f, h)
                    scratchPath.lineTo(w * 0.18f, h)
                    scratchPath.lineTo(w * 0.38f, h * 0.78f)
                    scratchPath.lineTo(w * 0.26f, h * 0.78f)
                    scratchPath.close()
                    drawPath(scratchPath, Color(0xFF064E3B))
                    drawCircle(Color(0xFFFFD54F), 2.2.dp.toPx(), Offset(w * 0.5f, h * 0.36f))
                    drawCircle(Color.White.copy(alpha = 0.9f), 1.4.dp.toPx(), Offset(w * 0.24f, h * 0.22f))
                    drawCircle(Color.White.copy(alpha = 0.85f), 1.2.dp.toPx(), Offset(w * 0.78f, h * 0.48f))
                }
                RhythmThemeEffectType.WIZARDING_MAGIC -> {
                    drawRect(
                        brush = Brush.verticalGradient(
                            listOf(Color(0xFF060917), Color(0xFF0F172A), Color(0xFF1E1B4B))
                        )
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color(0xFFF59E0B).copy(alpha = 0.46f), Color.Transparent),
                            center = Offset(w * 0.5f, h * 0.34f),
                            radius = (w * 0.55f).coerceAtLeast(1f)
                        ),
                        radius = (w * 0.55f).coerceAtLeast(1f),
                        center = Offset(w * 0.5f, h * 0.34f)
                    )
                    for (c in intArrayOf(24, 50, 76)) {
                        val cx = w * (c / 100f)
                        val cy = h * (if (c == 50) 0.46f else 0.60f)
                        drawLine(Color(0xFFFFFBEB), Offset(cx, cy), Offset(cx, cy + 12.dp.toPx()), strokeWidth = 2.6.dp.toPx())
                        drawCircle(Color(0xFFFDE68A), 2.4.dp.toPx(), Offset(cx, cy - 2.dp.toPx()))
                    }
                    drawCircle(Color.White.copy(alpha = 0.85f), 1.1.dp.toPx(), Offset(w * 0.2f, h * 0.18f))
                    drawCircle(Color(0xFF93C5FD).copy(alpha = 0.85f), 1.2.dp.toPx(), Offset(w * 0.82f, h * 0.22f))
                }
                RhythmThemeEffectType.NONE -> {
                    drawRect(pack.seedColor)
                }
            }
        }
    }
}
