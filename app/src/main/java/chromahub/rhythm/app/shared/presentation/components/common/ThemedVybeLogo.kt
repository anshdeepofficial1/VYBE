/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.components.common

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.presentation.theme.dynamic.LocalRhythmDynamicTheme
import chromahub.rhythm.app.shared.presentation.theme.dynamic.LocalVybeLogoPack
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemePack
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeRegistry
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class VybeLogoVisualSpec(
    val darkStops: List<Color>,
    val lightStops: List<Color>,
    val accentColor: Color,
    val splashTagline: String,
    val hasChromaticSplit: Boolean = false,
    val cyanSplitColor: Color = Color(0xFF06B6D4),
    val crimsonSplitColor: Color = Color(0xFFF43F5E)
)

object VybeLogoThemeResolver {
    fun specFor(packId: String?): VybeLogoVisualSpec? = when (packId?.lowercase()) {
        RhythmThemeRegistry.ID_DOOM -> VybeLogoVisualSpec(
            darkStops = listOf(Color(0xFFD1FAE5), Color(0xFF10B981), Color(0xFF059669)),
            lightStops = listOf(Color(0xFF065F46), Color(0xFF047857), Color(0xFF10B981)),
            accentColor = Color(0xFF10B981),
            splashTagline = "Latverian Audio Engine"
        )
        RhythmThemeRegistry.ID_WINTER -> VybeLogoVisualSpec(
            darkStops = listOf(Color(0xFFFFFFFF), Color(0xFFE0F2FE), Color(0xFF7DD3FC)),
            lightStops = listOf(Color(0xFF0C4A6E), Color(0xFF0284C7), Color(0xFF38BDF8)),
            accentColor = Color(0xFF38BDF8),
            splashTagline = "Winter Edition • Stay Cozy"
        )
        RhythmThemeRegistry.ID_GOTHAM -> VybeLogoVisualSpec(
            darkStops = listOf(Color(0xFFF8FAFC), Color(0xFF94A3B8), Color(0xFFFACC15)),
            lightStops = listOf(Color(0xFF1E293B), Color(0xFF475569), Color(0xFFB45309)),
            accentColor = Color(0xFFFACC15),
            splashTagline = "Gotham After Dark"
        )
        RhythmThemeRegistry.ID_SPIDER_VERSE -> VybeLogoVisualSpec(
            darkStops = listOf(Color(0xFFFFFFFF), Color(0xFFF1F5F9)),
            lightStops = listOf(Color(0xFF0F172A), Color(0xFF1E293B)),
            accentColor = Color(0xFFF43F5E),
            splashTagline = "Multiverse Sound",
            hasChromaticSplit = true
        )
        RhythmThemeRegistry.ID_DUNE -> VybeLogoVisualSpec(
            darkStops = listOf(Color(0xFFFEF3C7), Color(0xFFF59E0B), Color(0xFFB45309)),
            lightStops = listOf(Color(0xFF78350F), Color(0xFFB45309), Color(0xFFD97706)),
            accentColor = Color(0xFFF59E0B),
            splashTagline = "Sounds of Arrakis"
        )
        RhythmThemeRegistry.ID_PANDORA -> VybeLogoVisualSpec(
            darkStops = listOf(Color(0xFFE0F7FA), Color(0xFF22D3EE), Color(0xFF818CF8)),
            lightStops = listOf(Color(0xFF0E7490), Color(0xFF0891B2), Color(0xFF6366F1)),
            accentColor = Color(0xFF22D3EE),
            splashTagline = "Pandora Bioluminescence"
        )
        RhythmThemeRegistry.ID_GALACTIC -> VybeLogoVisualSpec(
            darkStops = listOf(Color(0xFFFFFFFF), Color(0xFFCBD5E1), Color(0xFF93C5FD)),
            lightStops = listOf(Color(0xFF0F172A), Color(0xFF1D4ED8), Color(0xFFDC2626)),
            accentColor = Color(0xFF93C5FD),
            splashTagline = "Galactic Transmission"
        )
        RhythmThemeRegistry.ID_HOGWARTS -> VybeLogoVisualSpec(
            darkStops = listOf(Color(0xFFFFFBEB), Color(0xFFFDE68A), Color(0xFFF59E0B)),
            lightStops = listOf(Color(0xFF1E1B4B), Color(0xFFB45309), Color(0xFFD97706)),
            accentColor = Color(0xFFF59E0B),
            splashTagline = "Enchanted Great Hall"
        )
        else -> null
    }
}

@Composable
fun ThemedVybeWordmark(
    modifier: Modifier = Modifier,
    @DrawableRes drawableRes: Int = R.drawable.vybe_wordmark,
    contentDescription: String? = "VYBE",
    defaultTint: Color = MaterialTheme.colorScheme.onBackground,
    contentScale: ContentScale = ContentScale.Fit,
    alpha: Float = 1f,
    chromaticOffset: Dp = 1.5.dp,
    logoPackOverride: RhythmThemePack? = LocalVybeLogoPack.current
) {
    val spec = remember(logoPackOverride?.id) {
        VybeLogoThemeResolver.specFor(logoPackOverride?.id)
    }

    if (spec == null) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = contentDescription,
            contentScale = contentScale,
            colorFilter = ColorFilter.tint(defaultTint.copy(alpha = defaultTint.alpha * alpha)),
            modifier = modifier
        )
        return
    }

    // Use high-contrast stops if rendered on light surface or dark expected ink
    val useDarkInk = defaultTint.luminance() < 0.35f && MaterialTheme.colorScheme.background.luminance() > 0.45f
    val colors = if (useDarkInk) spec.lightStops else spec.darkStops
    val gradientBrush = remember(colors) {
        Brush.linearGradient(colors = colors)
    }

    Box(
        modifier = modifier.alpha(alpha),
        contentAlignment = Alignment.Center
    ) {
        if (spec.hasChromaticSplit) {
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = null,
                contentScale = contentScale,
                colorFilter = ColorFilter.tint(spec.cyanSplitColor.copy(alpha = 0.85f)),
                modifier = Modifier
                    .fillMaxSize()
                    .offset(x = -chromaticOffset, y = -chromaticOffset * 0.65f)
            )
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = null,
                contentScale = contentScale,
                colorFilter = ColorFilter.tint(spec.crimsonSplitColor.copy(alpha = 0.85f)),
                modifier = Modifier
                    .fillMaxSize()
                    .offset(x = chromaticOffset, y = chromaticOffset * 0.65f)
            )
        }

        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = contentDescription,
            contentScale = contentScale,
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    drawRect(brush = gradientBrush, blendMode = BlendMode.SrcIn)
                }
        )
    }
}

/**
 * Full-screen ambient startup canvas drawn behind the VYBE opening splash logo when a themed logo is active.
 */
@Composable
fun ThemedSplashBackgroundCanvas(
    introProgress: Float,
    logoPack: RhythmThemePack?,
    modifier: Modifier = Modifier
) {
    val packId = logoPack?.id ?: return
    val dynamicTheme = LocalRhythmDynamicTheme.current
    val effectsEnabled = dynamicTheme?.effectsEnabled ?: true
    val infinite = rememberInfiniteTransition(label = "themedSplashAmbient")
    val animPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "splashPhase"
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "splashPulse"
    )

    val gothamBeamPath = remember { Path() }
    val doomDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f) }
    val doomGlowColor = Color(0xFF10B981)
    val pandoraGlowColor = Color(0xFF22D3EE)
    val gothamBeamBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                Color(0xFFFACC15).copy(alpha = 0.14f),
                Color(0xFFFACC15).copy(alpha = 0.24f)
            )
        )
    }
    val staticBgBrush = remember(packId) {
        when (packId) {
            RhythmThemeRegistry.ID_DOOM -> Brush.verticalGradient(
                listOf(Color(0xFF040A07), Color(0xFF091F14), Color(0xFF030806))
            )
            RhythmThemeRegistry.ID_WINTER -> Brush.verticalGradient(
                listOf(Color(0xFF051224), Color(0xFF0B2D4F), Color(0xFF124A63))
            )
            RhythmThemeRegistry.ID_SPIDER_VERSE -> Brush.linearGradient(
                listOf(Color(0xFF160A2A), Color(0xFF080C1C))
            )
            RhythmThemeRegistry.ID_DUNE -> Brush.verticalGradient(
                listOf(Color(0xFF1C1006), Color(0xFF2B190B), Color(0xFF0E0804))
            )
            RhythmThemeRegistry.ID_PANDORA -> Brush.verticalGradient(
                listOf(Color(0xFF04101C), Color(0xFF072C3D), Color(0xFF030B14))
            )
            RhythmThemeRegistry.ID_GALACTIC -> Brush.verticalGradient(
                listOf(Color(0xFF020408), Color(0xFF0D1629), Color(0xFF020408))
            )
            RhythmThemeRegistry.ID_HOGWARTS -> Brush.verticalGradient(
                listOf(Color(0xFF060917), Color(0xFF0F172A), Color(0xFF1E1B4B))
            )
            else -> null
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas
        val cx = w / 2f
        val cy = h * 0.46f

        when (packId) {
            RhythmThemeRegistry.ID_DOOM -> {
                staticBgBrush?.let { drawRect(brush = it) }
                val glowRadius = (w * 0.55f * pulse).coerceAtLeast(1f)
                // Layered translucent glow circles avoid allocating Brush.radialGradient on every frame
                drawCircle(
                    color = doomGlowColor.copy(alpha = 0.08f * introProgress),
                    center = Offset(cx, cy),
                    radius = glowRadius
                )
                drawCircle(
                    color = doomGlowColor.copy(alpha = 0.14f * introProgress),
                    center = Offset(cx, cy),
                    radius = glowRadius * 0.55f
                )
                val ringR = (54.dp.toPx() + introProgress * 88.dp.toPx()).coerceAtLeast(1f)
                rotate(degrees = if (effectsEnabled) animPhase * 360f else 0f, pivot = Offset(cx, cy)) {
                    drawCircle(
                        color = doomGlowColor.copy(alpha = 0.36f * introProgress),
                        radius = ringR,
                        center = Offset(cx, cy),
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = doomDashEffect
                        )
                    )
                }
                rotate(degrees = if (effectsEnabled) -animPhase * 180f else 0f, pivot = Offset(cx, cy)) {
                    drawCircle(
                        color = Color(0xFF6EE7B7).copy(alpha = 0.22f * introProgress),
                        radius = ringR * 0.72f,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.25.dp.toPx())
                    )
                }
            }

            RhythmThemeRegistry.ID_WINTER -> {
                staticBgBrush?.let { drawRect(brush = it) }
                val sweepX = if (effectsEnabled) (animPhase * (w + 260f)) - 130f else w * 0.45f
                drawLine(
                    color = Color(0xFF67E8F9).copy(alpha = 0.14f * introProgress),
                    start = Offset(sweepX - 180f, 0f),
                    end = Offset(sweepX + 180f, h * 0.7f),
                    strokeWidth = 140.dp.toPx(),
                    cap = StrokeCap.Round
                )
                for (i in 0 until 20) {
                    val fx = ((i * 67f + (if (effectsEnabled) animPhase * 90f else 0f)) % w)
                    val fy = ((i * 97f + (if (effectsEnabled) animPhase * h else 0f)) % h)
                    val r = (1.5f + (i % 3) * 0.9f).dp.toPx()
                    drawCircle(
                        color = Color.White.copy(alpha = (0.35f + (i % 4) * 0.14f) * introProgress),
                        radius = r,
                        center = Offset(fx, fy)
                    )
                }
            }

            RhythmThemeRegistry.ID_GOTHAM -> {
                drawRect(color = Color(0xFF0A0B0F))
                val beamTilt = if (effectsEnabled) sin(animPhase * 2 * PI.toFloat()) * 0.22f else 0f
                rotate(degrees = beamTilt * 24f, pivot = Offset(cx, h * 1.05f)) {
                    gothamBeamPath.reset()
                    gothamBeamPath.moveTo(cx - 24.dp.toPx(), h * 1.05f)
                    gothamBeamPath.lineTo(cx + 24.dp.toPx(), h * 1.05f)
                    gothamBeamPath.lineTo(cx + w * 0.36f, -40f)
                    gothamBeamPath.lineTo(cx - w * 0.36f, -40f)
                    gothamBeamPath.close()
                    drawPath(
                        path = gothamBeamPath,
                        brush = gothamBeamBrush,
                        alpha = introProgress
                    )
                }
                for (i in 0 until 20) {
                    val rx = ((i * 53f + (if (effectsEnabled) animPhase * 40f else 0f)) % w)
                    val ry = ((i * 89f + (if (effectsEnabled) animPhase * h * 2.2f else 0f)) % h)
                    drawLine(
                        color = Color(0xFFCBD5E1).copy(alpha = 0.16f * introProgress),
                        start = Offset(rx, ry),
                        end = Offset(rx - 4.dp.toPx(), ry + 16.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }

            RhythmThemeRegistry.ID_SPIDER_VERSE -> {
                staticBgBrush?.let { drawRect(brush = it) }
                for (gx in 0..5) {
                    for (gy in 0..5) {
                        if (gx + gy <= 6) {
                            drawCircle(
                                color = Color(0xFFF43F5E).copy(alpha = 0.18f * introProgress),
                                radius = 2.4.dp.toPx(),
                                center = Offset(24.dp.toPx() + gx * 18.dp.toPx(), 42.dp.toPx() + gy * 18.dp.toPx())
                            )
                        }
                    }
                }
                val webLen = introProgress
                drawLine(Color.White.copy(alpha = 0.28f), Offset(w, 0f), Offset(w - 130.dp.toPx() * webLen, 96.dp.toPx() * webLen), 1.4.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.28f), Offset(w, 0f), Offset(w - 165.dp.toPx() * webLen, 36.dp.toPx() * webLen), 1.4.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.28f), Offset(w, 0f), Offset(w - 60.dp.toPx() * webLen, 145.dp.toPx() * webLen), 1.4.dp.toPx(), cap = StrokeCap.Round)
            }

            RhythmThemeRegistry.ID_DUNE -> {
                staticBgBrush?.let { drawRect(brush = it) }
                drawCircle(
                    color = Color(0xFFF59E0B).copy(alpha = 0.24f * introProgress),
                    radius = (112.dp.toPx() * introProgress).coerceAtLeast(1f),
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.5.dp.toPx())
                )
                for (i in 0 until 18) {
                    val sx = ((i * 71f + (if (effectsEnabled) animPhase * w else 0f)) % w)
                    val sy = ((i * 59f + sin(animPhase * 6.28f + i) * 16f + h) % h)
                    drawCircle(
                        color = Color(0xFFFBBF24).copy(alpha = 0.30f * introProgress),
                        radius = 1.8.dp.toPx(),
                        center = Offset(sx, sy)
                    )
                }
            }

            RhythmThemeRegistry.ID_PANDORA -> {
                staticBgBrush?.let { drawRect(brush = it) }
                val pandoraRad = (140.dp.toPx() * pulse).coerceAtLeast(1f)
                drawCircle(
                    color = pandoraGlowColor.copy(alpha = 0.08f * introProgress),
                    center = Offset(cx, cy),
                    radius = pandoraRad
                )
                drawCircle(
                    color = pandoraGlowColor.copy(alpha = 0.14f * introProgress),
                    center = Offset(cx, cy),
                    radius = pandoraRad * 0.55f
                )
                for (i in 0 until 16) {
                    val sx = (((i * 79f) % w) + cos(animPhase * 6.28f + i) * 14f).coerceIn(0f, w)
                    val sy = ((i * 113f + h - (if (effectsEnabled) animPhase * h else 0f)) % h)
                    drawCircle(
                        color = (if (i % 2 == 0) Color(0xFF22D3EE) else Color(0xFFA78BFA))
                            .copy(alpha = 0.42f * introProgress),
                        radius = (2f + (i % 3) * 0.9f).dp.toPx(),
                        center = Offset(sx, sy)
                    )
                }
            }

            RhythmThemeRegistry.ID_GALACTIC -> {
                staticBgBrush?.let { drawRect(brush = it) }
                for (i in 0 until 22) {
                    val angle = (i * 13.7f)
                    val dist = (45f + ((i * 41f + (if (effectsEnabled) animPhase * 260f else 80f)) % (w * 0.6f).coerceAtLeast(1f)))
                    val sx = cx + cos(angle) * dist
                    val sy = cy + sin(angle) * dist
                    drawLine(
                        color = Color(0xFF93C5FD).copy(alpha = 0.35f * introProgress),
                        start = Offset(sx, sy),
                        end = Offset(sx + cos(angle) * 12.dp.toPx(), sy + sin(angle) * 12.dp.toPx()),
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            RhythmThemeRegistry.ID_HOGWARTS -> {
                staticBgBrush?.let { drawRect(brush = it) }
                val glowR = (w * 0.48f * pulse).coerceAtLeast(1f)
                drawCircle(
                    color = Color(0xFFF59E0B).copy(alpha = 0.16f * introProgress),
                    radius = glowR,
                    center = Offset(cx, cy)
                )
                for (i in 0 until 14) {
                    val sx = w * (0.1f + ((i * 37) % 80) / 100f)
                    val sy = h * (0.12f + ((i * 23) % 72) / 100f)
                    drawCircle(
                        color = Color(0xFFFDE68A).copy(alpha = (0.35f + 0.3f * sin(animPhase * 6.28f + i)) * introProgress),
                        radius = (1.2f + (i % 2) * 0.9f).dp.toPx(),
                        center = Offset(sx, sy)
                    )
                }
            }
        }
    }
}
