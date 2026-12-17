/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.components.theme

import android.content.Context
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import chromahub.rhythm.app.shared.presentation.theme.dynamic.ActiveRhythmTheme
import chromahub.rhythm.app.shared.presentation.theme.dynamic.LocalRhythmDynamicTheme
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeEffectTrigger
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeEffectType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private const val MIN_TAKEOVER_SEC = 1.0f
private const val MAX_TAKEOVER_SEC = 2.2f

private const val DOOM_GLITCH_AGSL = """
uniform float2 viewSize;
uniform float timeSec;
uniform float intensity;

half4 main(float2 fragCoord) {
    if (intensity <= 0.005) {
        return half4(0.0);
    }
    float2 uv = fragCoord / max(viewSize, float2(1.0));
    float band = floor(uv.y * 46.0);
    float bandHash = fract(sin(band * 127.1 + floor(timeSec * 24.0) * 311.7) * 43758.5453);
    float scanLine = 0.5 + 0.5 * sin(fragCoord.y * 1.45 + timeSec * 18.0);
    float edgeMask = smoothstep(0.20, 0.0, uv.x) + smoothstep(0.80, 1.0, uv.x)
                   + smoothstep(0.12, 0.0, uv.y) + smoothstep(0.88, 1.0, uv.y);

    float sliceHit = step(0.83, bandHash);
    float alpha = (sliceHit * 0.13 + scanLine * 0.04 * edgeMask) * intensity;
    half3 col = mix(half3(0.0, 0.90, 0.46), half3(0.41, 0.94, 0.68), half(fract(bandHash * 7.3)));
    return half4(col * half(alpha), half(alpha));
}
"""

/**
 * Touch-transparent root overlay rendering seasonal/event visual effects for the active Rhythm Theme.
 * Automatically pauses when Battery Saver or system reduce-motion is active, or when lifecycle is backgrounded.
 */
@Composable
fun RhythmThemeEffectOverlay(
    batterySaverEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val activeTheme = LocalRhythmDynamicTheme.current ?: return
    if (!activeTheme.effectsEnabled || batterySaverEnabled) return

    RhythmThemeEffectSurface(
        activeTheme = activeTheme,
        modifier = modifier,
        armGlobalTriggers = true,
        localBurstTick = 0
    )
}

/**
 * Shared shader and particle surface for both the root app overlay and the isolated Live Preview dialog.
 */
@Composable
fun RhythmThemeEffectSurface(
    activeTheme: ActiveRhythmTheme,
    modifier: Modifier = Modifier,
    armGlobalTriggers: Boolean = false,
    localBurstTick: Int = 0
) {
    if (!activeTheme.effectsEnabled) return

    val context = LocalContext.current
    val animatorDisabled = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
    if (animatorDisabled) return

    val previewTick by RhythmThemeEffectTrigger.previewTick.collectAsState()
    val doomGlitchTick by RhythmThemeEffectTrigger.doomGlitchTick.collectAsState()
    val navGlitchTick by RhythmThemeEffectTrigger.navGlitchTick.collectAsState()

    Box(modifier = modifier.fillMaxSize()) {
        when (activeTheme.pack.effectType) {
            RhythmThemeEffectType.NONE -> Unit
            RhythmThemeEffectType.DOOM_GLITCH -> {
                DoomGlitchOverlay(
                    packId = activeTheme.pack.id,
                    previewTick = if (armGlobalTriggers) previewTick else 0,
                    actionGlitchTick = if (armGlobalTriggers) doomGlitchTick else 0,
                    navGlitchTick = if (armGlobalTriggers) navGlitchTick else 0,
                    armGlobalTriggers = armGlobalTriggers,
                    localBurstTick = localBurstTick
                )
            }
            RhythmThemeEffectType.WINTER_SNOW_AND_SPARKLE -> {
                WinterEffectOverlay(
                    isNewYearSparkleActive = activeTheme.isNewYearSparkleActive,
                    previewTick = if (armGlobalTriggers) previewTick else 0,
                    localBurstTick = localBurstTick
                )
            }
            RhythmThemeEffectType.GOTHAM_RAIN_AND_SPOTLIGHT -> {
                GothamRainOverlay(
                    armGlobalTriggers = armGlobalTriggers,
                    previewTick = if (armGlobalTriggers) previewTick else 0,
                    actionTick = if (armGlobalTriggers) doomGlitchTick else 0,
                    navTick = if (armGlobalTriggers) navGlitchTick else 0,
                    localBurstTick = localBurstTick
                )
            }
            RhythmThemeEffectType.SPIDER_VERSE_CHROMATIC -> {
                SpiderVerseChromaticOverlay(
                    armGlobalTriggers = armGlobalTriggers,
                    previewTick = if (armGlobalTriggers) previewTick else 0,
                    actionTick = if (armGlobalTriggers) doomGlitchTick else 0,
                    navTick = if (armGlobalTriggers) navGlitchTick else 0,
                    localBurstTick = localBurstTick
                )
            }
            RhythmThemeEffectType.DUNE_SPICE_SHIMMER -> {
                DuneSpiceOverlay(
                    armGlobalTriggers = armGlobalTriggers,
                    previewTick = if (armGlobalTriggers) previewTick else 0,
                    actionTick = if (armGlobalTriggers) doomGlitchTick else 0,
                    navTick = if (armGlobalTriggers) navGlitchTick else 0,
                    localBurstTick = localBurstTick
                )
            }
            RhythmThemeEffectType.PANDORA_BIOLUMINESCENCE -> {
                PandoraBioluminescenceOverlay(
                    armGlobalTriggers = armGlobalTriggers,
                    previewTick = if (armGlobalTriggers) previewTick else 0,
                    actionTick = if (armGlobalTriggers) doomGlitchTick else 0,
                    navTick = if (armGlobalTriggers) navGlitchTick else 0,
                    localBurstTick = localBurstTick
                )
            }
            RhythmThemeEffectType.GALACTIC_HYPERSPACE -> {
                GalacticHyperspaceOverlay(
                    armGlobalTriggers = armGlobalTriggers,
                    previewTick = if (armGlobalTriggers) previewTick else 0,
                    actionTick = if (armGlobalTriggers) doomGlitchTick else 0,
                    navTick = if (armGlobalTriggers) navGlitchTick else 0,
                    localBurstTick = localBurstTick
                )
            }
        }
    }
}

private enum class DoomParticleShape {
    SHARD,
    DIAMOND_STAR,
    SPARK_STREAK,
    GLITCH_BLOCK,
    ENERGY_CROSS
}

private data class GlitchSlice(
    val yFraction: Float,
    val heightDp: Float,
    val xOffsetFraction: Float,
    val widthFraction: Float,
    val color: Color
)

private class DoomGasCloud(
    val anchorX: Float,
    val anchorY: Float,
    val radiusFraction: Float,
    val driftX: Float,
    val driftY: Float,
    val phase: Float,
    val peakAlpha: Float,
    val coreColor: Color
)

private class DoomEnergyParticle(
    var x: Float,
    var y: Float,
    val sizeDp: Float,
    val aspect: Float,
    val vx: Float,
    val vy: Float,
    val phase: Float,
    var rotationDeg: Float,
    val spinDegPerSec: Float,
    val shape: DoomParticleShape,
    val color: Color
)

private fun buildRandomGasClouds(rng: Random, variantColor: Color): List<DoomGasCloud> {
    val style = rng.nextInt(3)
    val palette = listOf(
        variantColor,
        Color(0xFF00E676),
        Color(0xFF00C853),
        Color(0xFF1B5E20),
        Color(0xFF69F0AE)
    )
    val cloudCount = rng.nextInt(5, 10)
    return List(cloudCount) { idx ->
        val (ax, ay) = when (style) {
            0 -> (0.06f + rng.nextFloat() * 0.88f) to (0.58f + rng.nextFloat() * 0.36f)
            1 -> {
                val left = idx % 2 == 0
                val top = (idx / 2) % 2 == 0
                val x = if (left) rng.nextFloat() * 0.28f else 0.72f + rng.nextFloat() * 0.28f
                val y = if (top) rng.nextFloat() * 0.28f else 0.72f + rng.nextFloat() * 0.28f
                x to y
            }
            else -> (0.08f + rng.nextFloat() * 0.84f) to (0.08f + rng.nextFloat() * 0.84f)
        }
        DoomGasCloud(
            anchorX = ax,
            anchorY = ay,
            radiusFraction = 0.28f + rng.nextFloat() * 0.34f,
            driftX = (rng.nextFloat() - 0.5f) * 0.14f,
            driftY = if (style == 0) -0.05f - rng.nextFloat() * 0.08f else (rng.nextFloat() - 0.5f) * 0.10f,
            phase = rng.nextFloat() * (2f * PI.toFloat()),
            peakAlpha = 0.14f + rng.nextFloat() * 0.15f,
            coreColor = palette[rng.nextInt(palette.size)]
        )
    }
}

private fun buildRandomParticles(rng: Random, variantColor: Color): List<DoomEnergyParticle> {
    val flowMode = rng.nextInt(3)
    val colors = listOf(
        variantColor,
        Color(0xFF69F0AE),
        Color(0xFF00E676),
        Color(0xFFB9F6CA),
        Color(0xFF00C853),
        Color(0xFFAEEA00)
    )
    val shapes = DoomParticleShape.entries
    val count = rng.nextInt(28, 46)
    return List(count) {
        val (vx, vy) = when (flowMode) {
            0 -> ((rng.nextFloat() - 0.5f) * 0.11f) to (-0.09f - rng.nextFloat() * 0.20f)
            1 -> (0.08f + rng.nextFloat() * 0.16f) * (if (rng.nextBoolean()) 1f else -1f) to
                ((rng.nextFloat() - 0.5f) * 0.14f)
            else -> {
                val angle = rng.nextFloat() * (2f * PI.toFloat())
                val speed = 0.09f + rng.nextFloat() * 0.18f
                (cos(angle) * speed) to (sin(angle) * speed)
            }
        }
        DoomEnergyParticle(
            x = rng.nextFloat(),
            y = rng.nextFloat(),
            sizeDp = 2.6f + rng.nextFloat() * 4.8f,
            aspect = 1.3f + rng.nextFloat() * 1.4f,
            vx = vx,
            vy = vy,
            phase = rng.nextFloat() * (2f * PI.toFloat()),
            rotationDeg = rng.nextFloat() * 360f,
            spinDegPerSec = (rng.nextFloat() - 0.5f) * 140f,
            shape = shapes[rng.nextInt(shapes.size)],
            color = colors[rng.nextInt(colors.size)]
        )
    }
}

@Composable
private fun DoomGlitchOverlay(
    packId: String,
    previewTick: Int,
    actionGlitchTick: Int,
    navGlitchTick: Int,
    armGlobalTriggers: Boolean = true,
    localBurstTick: Int = 0
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isDarkBackground = MaterialTheme.colorScheme.background.luminance() < 0.5f

    var hasPlayedLaunchGlitch by rememberSaveable(packId, armGlobalTriggers) { mutableStateOf(false) }
    var lastHandledPreviewTick by remember { mutableIntStateOf(previewTick) }
    var lastHandledActionTick by remember { mutableIntStateOf(actionGlitchTick) }
    var lastHandledNavTick by remember { mutableIntStateOf(navGlitchTick) }
    var lastHandledLocalTick by remember { mutableIntStateOf(localBurstTick) }
    var activeBurstToken by remember { mutableIntStateOf(0) }
    var handledBurstToken by remember { mutableIntStateOf(0) }
    var activeBurstIsFullTakeover by remember { mutableStateOf(true) }
    var burstSeed by remember { mutableLongStateOf(20261218L) }

    var burstIntensity by remember { mutableFloatStateOf(0f) }
    var slicePhaseIntensity by remember { mutableFloatStateOf(0f) }
    var sliceStep by remember { mutableIntStateOf(0) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var renderSlicesAsNeutral by remember { mutableStateOf(false) }

    val gasClouds = remember { mutableStateListOf<DoomGasCloud>() }
    val doomParticles = remember { mutableStateListOf<DoomEnergyParticle>() }
    val scratchPath = remember { Path() }

    DisposableEffect(context, armGlobalTriggers) {
        RhythmThemeGlitchAudio.preload(context)
        if (armGlobalTriggers) {
            RhythmThemeEffectTrigger.setDoomArmed(true)
        }
        onDispose {
            if (armGlobalTriggers) {
                RhythmThemeEffectTrigger.setDoomArmed(false)
                RhythmThemeEffectTrigger.setDoomTakeoverActive(false)
            }
        }
    }

    LaunchedEffect(hasPlayedLaunchGlitch, previewTick, actionGlitchTick, navGlitchTick, localBurstTick) {
        var shouldTrigger = false
        var triggerFullTakeover = false

        if (!hasPlayedLaunchGlitch) {
            hasPlayedLaunchGlitch = true
            shouldTrigger = true
            triggerFullTakeover = true
        }
        if (previewTick != lastHandledPreviewTick) {
            lastHandledPreviewTick = previewTick
            shouldTrigger = true
            triggerFullTakeover = true
        }
        if (localBurstTick != lastHandledLocalTick) {
            lastHandledLocalTick = localBurstTick
            shouldTrigger = true
            triggerFullTakeover = true
        }
        if (actionGlitchTick != lastHandledActionTick) {
            lastHandledActionTick = actionGlitchTick
            shouldTrigger = true
            triggerFullTakeover = true
        }
        if (navGlitchTick != lastHandledNavTick) {
            lastHandledNavTick = navGlitchTick
            if (!shouldTrigger) {
                shouldTrigger = true
                triggerFullTakeover = false
            }
        }

        if (shouldTrigger) {
            activeBurstIsFullTakeover = triggerFullTakeover
            burstSeed = Random.nextLong()
            activeBurstToken++
        }
    }

    LaunchedEffect(lifecycleOwner, activeBurstToken, armGlobalTriggers) {
        if (activeBurstToken == 0 || handledBurstToken == activeBurstToken) return@LaunchedEffect
        val isFullTakeover = activeBurstIsFullTakeover
        val seedForBurst = burstSeed
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (handledBurstToken == activeBurstToken) return@repeatOnLifecycle
            handledBurstToken = activeBurstToken

            val burstRng = Random(seedForBurst)
            val stingDurationMs = RhythmThemeGlitchAudio.playNextTurn(context, fullTakeover = isFullTakeover)
            val burstDurationSec = if (isFullTakeover) {
                (stingDurationMs / 1000f).coerceIn(MIN_TAKEOVER_SEC, MAX_TAKEOVER_SEC)
            } else {
                0.42f + burstRng.nextFloat() * 0.24f
            }
            val cadenceStyle = burstRng.nextInt(3)
            val sliceCadenceSec = 0.038f + burstRng.nextFloat() * 0.026f

            var burstTime = 0f
            var lastNanos = 0L
            var sliceAccum = 0f
            renderSlicesAsNeutral = !isFullTakeover

            try {
                if (isFullTakeover) {
                    val variantColor = if (armGlobalTriggers) {
                        RhythmThemeEffectTrigger.advanceDoomVariant(burstRng)
                        RhythmThemeEffectTrigger.currentDoomVariant().seedColor
                    } else {
                        Color(0xFF00E676)
                    }
                    gasClouds.clear()
                    gasClouds.addAll(buildRandomGasClouds(burstRng, variantColor))
                    doomParticles.clear()
                    doomParticles.addAll(buildRandomParticles(burstRng, variantColor))
                    if (armGlobalTriggers) {
                        RhythmThemeEffectTrigger.setDoomTakeoverActive(true)
                    }
                } else {
                    gasClouds.clear()
                    doomParticles.clear()
                    burstIntensity = 0f
                    if (armGlobalTriggers) {
                        RhythmThemeEffectTrigger.setDoomTakeoverActive(false)
                    }
                }

                while (burstTime < burstDurationSec) {
                    withFrameNanos { now ->
                        val prev = lastNanos
                        lastNanos = now
                        val dt = if (prev > 0L) {
                            ((now - prev) / 1_000_000_000f).coerceIn(0f, 0.05f)
                        } else {
                            0.016f
                        }
                        burstTime += dt
                        elapsedSec += dt
                        sliceAccum += dt
                        if (sliceAccum >= sliceCadenceSec) {
                            sliceAccum = 0f
                            sliceStep++
                        }

                        val progress = (burstTime / burstDurationSec).coerceIn(0f, 1f)
                        if (isFullTakeover) {
                            val gasEnvelope = when {
                                progress < 0.14f -> progress / 0.14f
                                progress > 0.74f -> (1f - progress) / 0.26f
                                else -> 1f
                            }.coerceIn(0f, 1f)

                            val sliceEnvelope = when (cadenceStyle) {
                                0 -> {
                                    val entry = if (progress < 0.32f) (1f - progress / 0.32f) else 0f
                                    val exit = if (progress > 0.74f) sin(((progress - 0.74f) / 0.26f) * PI.toFloat()) else 0f
                                    maxOf(entry, exit * 0.9f)
                                }
                                1 -> {
                                    val first = if (progress < 0.26f) 1f - progress / 0.26f else 0f
                                    val mid = if (progress in 0.42f..0.64f) sin(((progress - 0.42f) / 0.22f) * PI.toFloat()) else 0f
                                    val tail = if (progress > 0.80f) 1f - (progress - 0.80f) / 0.20f else 0f
                                    maxOf(first, mid * 0.95f, tail * 0.85f)
                                }
                                else -> {
                                    val wave = 0.35f + 0.65f * abs(sin(progress * 4.5f * PI.toFloat()))
                                    wave * gasEnvelope
                                }
                            }.coerceIn(0f, 1f)

                            slicePhaseIntensity = sliceEnvelope
                            burstIntensity = gasEnvelope

                            doomParticles.forEach { p ->
                                p.x = (p.x + (p.vx + cos(elapsedSec * 4.2f + p.phase) * 0.035f) * dt + 1f) % 1f
                                p.y = (p.y + p.vy * dt + 1f) % 1f
                                p.rotationDeg = (p.rotationDeg + p.spinDegPerSec * dt) % 360f
                            }
                        } else {
                            burstIntensity = 0f
                            val navWave = abs(sin(progress * 3.0f * PI.toFloat()))
                            slicePhaseIntensity = ((1f - progress * 0.45f) * (0.45f + 0.55f * navWave)).coerceIn(0f, 1f)
                        }
                    }
                }
            } finally {
                burstIntensity = 0f
                slicePhaseIntensity = 0f
                renderSlicesAsNeutral = false
                gasClouds.clear()
                doomParticles.clear()
                if (isFullTakeover && armGlobalTriggers) {
                    RhythmThemeEffectTrigger.setDoomTakeoverActive(false)
                }
            }
        }
    }

    val slices = remember(sliceStep, slicePhaseIntensity, renderSlicesAsNeutral, isDarkBackground, burstSeed) {
        if (slicePhaseIntensity <= 0.04f) {
            emptyList()
        } else {
            val rng = Random(burstSeed xor (sliceStep * 7919L + 17L))
            val count = (4 + (slicePhaseIntensity * 11).toInt()).coerceIn(3, 15)
            List(count) { idx ->
                val sliceColor = if (renderSlicesAsNeutral) {
                    when (idx % 3) {
                        0 -> (if (isDarkBackground) Color.White else Color.Black).copy(alpha = 0.22f * slicePhaseIntensity)
                        1 -> Color(0xFF9E9E9E).copy(alpha = 0.20f * slicePhaseIntensity)
                        else -> (if (isDarkBackground) Color(0xFF141414) else Color(0xFFE0E0E0)).copy(alpha = 0.30f * slicePhaseIntensity)
                    }
                } else {
                    when (idx % 3) {
                        0 -> Color(0xFF00E676).copy(alpha = 0.28f * slicePhaseIntensity)
                        1 -> Color(0xFF69F0AE).copy(alpha = 0.22f * slicePhaseIntensity)
                        else -> Color(0xFF041C0F).copy(alpha = 0.30f * slicePhaseIntensity)
                    }
                }
                val isEdgeAccent = idx % 2 == 0
                GlitchSlice(
                    yFraction = rng.nextFloat(),
                    heightDp = 1.5f + rng.nextFloat() * 5.2f,
                    xOffsetFraction = if (isEdgeAccent) {
                        if (rng.nextBoolean()) 0f else 0.70f + rng.nextFloat() * 0.22f
                    } else {
                        rng.nextFloat() * 0.45f
                    },
                    widthFraction = if (isEdgeAccent) 0.14f + rng.nextFloat() * 0.24f else 0.36f + rng.nextFloat() * 0.64f,
                    color = sliceColor
                )
            }
        }
    }

    val shaderState = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        rememberDoomAgslShader()
    } else {
        null
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (size.minDimension <= 1f) return@Canvas
        if (burstIntensity <= 0.01f && slicePhaseIntensity <= 0.01f) return@Canvas

        if (!renderSlicesAsNeutral && burstIntensity > 0.01f) {
            val maxDim = maxOf(size.width, size.height).coerceAtLeast(1f)
            gasClouds.forEach { cloud ->
                val cx = (cloud.anchorX + cloud.driftX * elapsedSec + sin(elapsedSec * 1.8f + cloud.phase) * 0.03f) * size.width
                val cy = (cloud.anchorY + cloud.driftY * (burstIntensity * 0.65f) + cos(elapsedSec * 1.4f + cloud.phase) * 0.025f) * size.height
                val radiusPx = (cloud.radiusFraction * maxDim * (0.85f + 0.25f * burstIntensity)).coerceAtLeast(1f)
                val alpha = (cloud.peakAlpha * burstIntensity).coerceIn(0f, 0.34f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            cloud.coreColor.copy(alpha = alpha),
                            cloud.coreColor.copy(alpha = alpha * 0.42f),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = radiusPx
                    ),
                    radius = radiusPx,
                    center = Offset(cx, cy)
                )
            }

            doomParticles.forEach { particle ->
                val center = Offset(particle.x * size.width, particle.y * size.height)
                val flicker = 0.58f + 0.42f * abs(sin(elapsedSec * 5.6f + particle.phase))
                val basePx = particle.sizeDp.dp.toPx() * (0.78f + 0.32f * burstIntensity)
                val particleAlpha = (burstIntensity * flicker * 0.90f).coerceIn(0f, 0.92f)
                drawVariedDoomParticle(
                    particle = particle,
                    center = center,
                    baseSizePx = basePx,
                    alpha = particleAlpha,
                    scratchPath = scratchPath
                )
            }
        }

        if (!renderSlicesAsNeutral &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            shaderState != null &&
            slicePhaseIntensity > 0.02f
        ) {
            drawDoomAgslPass(
                shader = shaderState.first,
                paint = shaderState.second,
                timeSec = elapsedSec,
                intensity = slicePhaseIntensity
            )
        }

        if (slicePhaseIntensity > 0.02f) {
            if (!renderSlicesAsNeutral) {
                val edgeAlpha = 0.12f * slicePhaseIntensity
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF00E676).copy(alpha = edgeAlpha),
                            Color.Transparent,
                            Color.Transparent,
                            Color(0xFF00C853).copy(alpha = edgeAlpha * 0.85f)
                        )
                    )
                )
            }
            slices.forEach { slice ->
                drawRect(
                    color = slice.color,
                    topLeft = Offset(slice.xOffsetFraction * size.width, slice.yFraction * size.height),
                    size = Size(slice.widthFraction * size.width, slice.heightDp.dp.toPx())
                )
            }
        }
    }
}

private fun DrawScope.drawVariedDoomParticle(
    particle: DoomEnergyParticle,
    center: Offset,
    baseSizePx: Float,
    alpha: Float,
    scratchPath: Path
) {
    val drawColor = particle.color.copy(alpha = alpha)
    when (particle.shape) {
        DoomParticleShape.SHARD -> {
            val h = baseSizePx * 1.45f
            val w = baseSizePx * 0.72f
            rotate(degrees = particle.rotationDeg, pivot = center) {
                scratchPath.reset()
                scratchPath.moveTo(center.x, center.y - h)
                scratchPath.lineTo(center.x + w, center.y + h * 0.7f)
                scratchPath.lineTo(center.x - w * 0.55f, center.y + h * 0.45f)
                scratchPath.close()
                drawPath(path = scratchPath, color = drawColor)
            }
        }
        DoomParticleShape.DIAMOND_STAR -> {
            val v = baseSizePx * particle.aspect
            val h = baseSizePx * 0.65f
            rotate(degrees = particle.rotationDeg, pivot = center) {
                scratchPath.reset()
                scratchPath.moveTo(center.x, center.y - v)
                scratchPath.lineTo(center.x + h, center.y)
                scratchPath.lineTo(center.x, center.y + v)
                scratchPath.lineTo(center.x - h, center.y)
                scratchPath.close()
                drawPath(path = scratchPath, color = drawColor)
            }
        }
        DoomParticleShape.SPARK_STREAK -> {
            val motionAngle = atan2(particle.vy, particle.vx)
            val halfLen = baseSizePx * 1.75f
            val dx = cos(motionAngle) * halfLen
            val dy = sin(motionAngle) * halfLen
            drawLine(
                color = drawColor,
                start = Offset(center.x - dx, center.y - dy),
                end = Offset(center.x + dx, center.y + dy),
                strokeWidth = (baseSizePx * 0.42f).coerceAtLeast(1.5f),
                cap = StrokeCap.Butt
            )
        }
        DoomParticleShape.GLITCH_BLOCK -> {
            val w = baseSizePx * 1.8f
            val h = baseSizePx * 0.62f
            rotate(degrees = particle.rotationDeg, pivot = center) {
                drawRect(
                    color = drawColor,
                    topLeft = Offset(center.x - w * 0.5f, center.y - h * 0.5f),
                    size = Size(w, h)
                )
            }
        }
        DoomParticleShape.ENERGY_CROSS -> {
            val arm = baseSizePx * 1.25f
            val stroke = (baseSizePx * 0.34f).coerceAtLeast(1.2f)
            rotate(degrees = particle.rotationDeg, pivot = center) {
                drawLine(
                    color = drawColor,
                    start = Offset(center.x - arm, center.y),
                    end = Offset(center.x + arm, center.y),
                    strokeWidth = stroke,
                    cap = StrokeCap.Butt
                )
                drawLine(
                    color = drawColor,
                    start = Offset(center.x, center.y - arm),
                    end = Offset(center.x, center.y + arm),
                    strokeWidth = stroke,
                    cap = StrokeCap.Butt
                )
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun rememberDoomAgslShader(): Pair<RuntimeShader, Paint>? {
    return remember {
        runCatching {
            val shader = RuntimeShader(DOOM_GLITCH_AGSL)
            val paint = Paint().apply { this.shader = shader }
            shader to paint
        }.getOrNull()
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawDoomAgslPass(
    shader: RuntimeShader,
    paint: Paint,
    timeSec: Float,
    intensity: Float
) {
    if (size.minDimension <= 1f) return
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        if (!native.isHardwareAccelerated) return@drawIntoCanvas
        runCatching {
            shader.setFloatUniform("viewSize", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
            shader.setFloatUniform("timeSec", timeSec)
            shader.setFloatUniform("intensity", intensity)
            native.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}

private class SnowParticle(
    var x: Float,
    var y: Float,
    val radiusDp: Float,
    val speedY: Float,
    val swayAmp: Float,
    val swayFreq: Float,
    val phase: Float,
    val baseAlpha: Float,
    val isIceTint: Boolean
)

private class SparkleParticle(
    var x: Float,
    var y: Float,
    val sizeDp: Float,
    val driftY: Float,
    val twinkleSpeed: Float,
    val phase: Float,
    val color: Color
)

@Composable
private fun WinterEffectOverlay(
    isNewYearSparkleActive: Boolean,
    previewTick: Int,
    localBurstTick: Int = 0
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val isLightBackground = MaterialTheme.colorScheme.background.luminance() > 0.5f

    val snowflakes = remember {
        val rng = Random(20261225)
        List(30) {
            SnowParticle(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                radiusDp = 1.6f + rng.nextFloat() * 2.5f,
                speedY = 0.042f + rng.nextFloat() * 0.068f,
                swayAmp = 0.008f + rng.nextFloat() * 0.015f,
                swayFreq = 0.7f + rng.nextFloat() * 1.1f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                baseAlpha = 0.22f + rng.nextFloat() * 0.34f,
                isIceTint = it % 3 == 0
            )
        }
    }

    val sparkles = remember {
        val rng = Random(20270101)
        val colors = listOf(
            Color(0xFFFFD54F),
            Color(0xFFFFECB3),
            Color(0xFF80DEEA)
        )
        List(16) { idx ->
            SparkleParticle(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                sizeDp = 4.5f + rng.nextFloat() * 4.5f,
                driftY = 0.018f + rng.nextFloat() * 0.028f,
                twinkleSpeed = 2.0f + rng.nextFloat() * 2.6f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                color = colors[idx % colors.size]
            )
        }
    }

    var simTime by remember { mutableFloatStateOf(0f) }
    var lastFrameNanos by remember { mutableLongStateOf(0L) }
    var previewBoostRemainingSec by remember { mutableFloatStateOf(0f) }
    var lastPreviewTick by remember { mutableIntStateOf(previewTick) }
    var lastLocalTick by remember { mutableIntStateOf(localBurstTick) }
    val sparklePath = remember { Path() }

    LaunchedEffect(previewTick, localBurstTick) {
        if (previewTick != lastPreviewTick || localBurstTick != lastLocalTick) {
            lastPreviewTick = previewTick
            lastLocalTick = localBurstTick
            previewBoostRemainingSec = 3.5f
        }
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            lastFrameNanos = 0L
            while (true) {
                withFrameNanos { now ->
                    val prev = lastFrameNanos
                    lastFrameNanos = now
                    if (prev > 0L) {
                        val dt = ((now - prev) / 1_000_000_000f).coerceIn(0f, 0.05f)
                        simTime += dt
                        if (previewBoostRemainingSec > 0f) {
                            previewBoostRemainingSec = (previewBoostRemainingSec - dt).coerceAtLeast(0f)
                        }
                        val speedScale = if (previewBoostRemainingSec > 0f) 1.55f else 1f
                        snowflakes.forEach { p ->
                            p.y += p.speedY * speedScale * dt
                            if (p.y > 1.04f) {
                                p.y = -0.04f
                            }
                        }
                        if (isNewYearSparkleActive || previewBoostRemainingSec > 0f) {
                            sparkles.forEach { s ->
                                s.y -= s.driftY * dt
                                if (s.y < -0.05f) {
                                    s.y = 1.05f
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val showSparkles = isNewYearSparkleActive || previewBoostRemainingSec > 0f

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (size.minDimension <= 1f) return@Canvas
        val t = simTime
        val primaryFlakeColor = if (isLightBackground) Color(0xFF0284C7) else Color.White
        val iceFlakeColor = if (isLightBackground) Color(0xFF38BDF8) else Color(0xFFB3E5FC)
        val lightAlphaBoost = if (isLightBackground) 0.78f else 1.0f

        snowflakes.forEach { p ->
            val swayedX = (p.x + sin(t * p.swayFreq + p.phase) * p.swayAmp).coerceIn(0f, 1f)
            val center = Offset(swayedX * size.width, p.y * size.height)
            val r = p.radiusDp.dp.toPx()
            val color = (if (p.isIceTint) iceFlakeColor else primaryFlakeColor)
                .copy(alpha = (p.baseAlpha * lightAlphaBoost).coerceIn(0.08f, 0.65f))
            drawCircle(
                color = color,
                radius = r,
                center = center
            )
        }

        if (showSparkles) {
            sparkles.forEach { s ->
                val pulse = 0.25f + 0.75f * abs(sin(t * s.twinkleSpeed + s.phase))
                val cx = s.x * size.width
                val cy = s.y * size.height
                val arm = s.sizeDp.dp.toPx() * (0.65f + 0.45f * pulse)
                val inner = arm * 0.24f
                val sparkleColor = (if (isLightBackground) Color(0xFFF59E0B) else s.color)
                    .copy(alpha = (0.58f * pulse).coerceIn(0.10f, 0.70f))

                sparklePath.reset()
                sparklePath.moveTo(cx, cy - arm)
                sparklePath.lineTo(cx + inner, cy - inner)
                sparklePath.lineTo(cx + arm, cy)
                sparklePath.lineTo(cx + inner, cy + inner)
                sparklePath.lineTo(cx, cy + arm)
                sparklePath.lineTo(cx - inner, cy + inner)
                sparklePath.lineTo(cx - arm, cy)
                sparklePath.lineTo(cx - inner, cy - inner)
                sparklePath.close()

                drawPath(path = sparklePath, color = sparkleColor)
            }
        }
    }
}

// ============================================================================
// CINEMATIC MOVIE SHADERS & SIGNATURE INTERACTIVE OVERLAYS
// ============================================================================

private const val GOTHAM_RAIN_AGSL = """
uniform float2 viewSize;
uniform float timeSec;
uniform float intensity;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(viewSize, float2(1.0));
    float2 slantUv = float2(uv.x + uv.y * 0.21, uv.y);
    float col1 = floor(slantUv.x * 110.0);
    float h1 = fract(sin(col1 * 127.1) * 43758.5453);
    float speed1 = 1.65 + h1 * 1.1;
    float yLoop1 = fract(slantUv.y * 2.2 - timeSec * speed1 + h1 * 9.0);
    float streak1 = smoothstep(0.0, 0.08, yLoop1) * smoothstep(0.26, 0.08, yLoop1);
    float mask1 = step(0.84, fract(sin(col1 * 78.233) * 19341.2));

    float mist = smoothstep(0.55, 1.0, uv.y) * 0.08;
    float lightning = intensity * (0.14 + 0.10 * sin(timeSec * 42.0)) * smoothstep(0.65, 0.0, uv.y);

    float alpha = streak1 * mask1 * 0.085 + mist + lightning;
    half3 coldRain = half3(0.58, 0.68, 0.82);
    half3 flashCol = half3(0.92, 0.96, 1.0);
    half3 outCol = mix(coldRain, flashCol, half(clamp(intensity * 0.85, 0.0, 1.0)));
    return half4(outCol * half(alpha), half(alpha));
}
"""

private const val SPIDER_VERSE_AGSL = """
uniform float2 viewSize;
uniform float timeSec;
uniform float intensity;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(viewSize, float2(1.0));
    float corner = smoothstep(0.58, 0.0, length(uv - float2(0.92, 0.08)))
                 + smoothstep(0.55, 0.0, length(uv - float2(0.08, 0.92)));
    float2 grid = fract(fragCoord / 16.0) - 0.5;
    float dotMask = smoothstep(0.28, 0.14, length(grid));
    float dotAlpha = dotMask * corner * (0.075 + 0.08 * intensity);

    if (intensity <= 0.005) {
        half3 baseDotCol = mix(half3(0.02, 0.85, 0.91), half3(1.0, 0.16, 0.43), half(step(0.5, uv.y)));
        return half4(baseDotCol * half(dotAlpha), half(dotAlpha));
    }

    float band = floor(uv.y * 28.0);
    float bandHash = fract(sin(band * 91.7 + floor(timeSec * 20.0) * 173.3) * 43758.5453);
    float bandHit = step(0.76, bandHash);
    float edgeMask = smoothstep(0.22, 0.0, uv.x) + smoothstep(0.78, 1.0, uv.x);
    float glitchAlpha = bandHit * (0.14 + 0.12 * edgeMask) * intensity;
    half3 cyan = half3(0.02, 0.85, 0.91);
    half3 magenta = half3(1.0, 0.16, 0.43);
    half3 glitchCol = mix(cyan, magenta, half(step(0.5, fract(bandHash * 5.3))));

    float totalAlpha = clamp(dotAlpha + glitchAlpha, 0.0, 0.45);
    return half4(glitchCol * half(totalAlpha), half(totalAlpha));
}
"""

private const val DUNE_SHIMMER_AGSL = """
uniform float2 viewSize;
uniform float timeSec;
uniform float intensity;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(viewSize, float2(1.0));
    float horizonBand = smoothstep(0.58, 1.0, uv.y);
    float wave = 0.5 + 0.5 * sin(uv.y * 42.0 - timeSec * 4.6 + sin(uv.x * 11.0 + timeSec * 2.1) * 1.4);
    float alpha = horizonBand * (0.038 + 0.032 * wave) + intensity * horizonBand * 0.09;
    half3 sand = half3(0.90, 0.72, 0.49);
    half3 spice = half3(0.85, 0.47, 0.21);
    half3 outCol = mix(sand, spice, half(clamp(intensity * 0.7 + wave * 0.35, 0.0, 1.0)));
    return half4(outCol * half(alpha), half(alpha));
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun rememberRuntimeShaderState(shaderSource: String): Pair<RuntimeShader, Paint>? {
    return remember(shaderSource) {
        runCatching {
            val shader = RuntimeShader(shaderSource)
            val paint = Paint().apply { this.shader = shader }
            shader to paint
        }.getOrNull()
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawAgslPass(
    shader: RuntimeShader,
    paint: Paint,
    timeSec: Float,
    intensity: Float
) {
    if (size.minDimension <= 1f) return
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        if (!native.isHardwareAccelerated) return@drawIntoCanvas
        runCatching {
            shader.setFloatUniform("viewSize", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
            shader.setFloatUniform("timeSec", timeSec)
            shader.setFloatUniform("intensity", intensity)
            native.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}

private data class MovieBurstState(
    val burstProgress: Float,
    val simTimeSec: Float,
    val burstSeed: Long,
    val isAmbientBurst: Boolean
)

@Composable
private fun rememberMovieBurstState(
    armGlobalTriggers: Boolean,
    previewTick: Int,
    actionTick: Int,
    navTick: Int,
    localBurstTick: Int,
    burstDurationSec: Float,
    ambientIntervalMinSec: Float = 5.5f,
    ambientIntervalMaxSec: Float = 9.5f,
    onMajorBurstStart: () -> Unit = {}
): State<MovieBurstState> {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state = remember { mutableStateOf(MovieBurstState(0f, 0f, 101L, false)) }
    var lastPreview by remember { mutableIntStateOf(previewTick) }
    var lastAction by remember { mutableIntStateOf(actionTick) }
    var lastNav by remember { mutableIntStateOf(navTick) }
    var lastLocal by remember { mutableIntStateOf(localBurstTick) }
    var burstRemaining by remember { mutableFloatStateOf(0f) }
    var currentSeed by remember { mutableLongStateOf(System.nanoTime()) }
    var currentIsAmbient by remember { mutableStateOf(false) }

    DisposableEffect(armGlobalTriggers) {
        if (armGlobalTriggers) {
            RhythmThemeEffectTrigger.setMovieBurstArmed(true)
        }
        onDispose {
            if (armGlobalTriggers) {
                RhythmThemeEffectTrigger.setMovieBurstArmed(false)
            }
        }
    }

    LaunchedEffect(previewTick, actionTick, navTick, localBurstTick) {
        var isMajor = false
        var shouldTrigger = false
        if (previewTick != lastPreview) {
            lastPreview = previewTick
            shouldTrigger = true
            isMajor = true
        }
        if (localBurstTick != lastLocal) {
            lastLocal = localBurstTick
            shouldTrigger = true
            isMajor = true
        }
        if (actionTick != lastAction) {
            lastAction = actionTick
            shouldTrigger = true
            isMajor = true
        }
        if (navTick != lastNav) {
            lastNav = navTick
            shouldTrigger = true
        }
        if (shouldTrigger) {
            currentSeed = Random.nextLong()
            currentIsAmbient = false
            burstRemaining = burstDurationSec
            if (isMajor) {
                onMajorBurstStart()
            }
        }
    }

    LaunchedEffect(lifecycleOwner, burstDurationSec, ambientIntervalMinSec, ambientIntervalMaxSec) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = 0L
            var simTime = state.value.simTimeSec
            val rng = Random(System.nanoTime())
            var nextAmbientIn = 1.6f + rng.nextFloat() * 1.4f
            while (true) {
                withFrameNanos { now ->
                    val prev = lastNanos
                    if (prev == 0L) {
                        lastNanos = now
                        return@withFrameNanos
                    }
                    // Cap ambient updates to ~60Hz max so 120Hz displays do not burn extra frames when idle
                    val rawDt = (now - prev) / 1_000_000_000f
                    if (burstRemaining <= 0f && rawDt < 0.015f) {
                        return@withFrameNanos
                    }
                    lastNanos = now
                    val dt = rawDt.coerceIn(0f, 0.05f)
                    simTime += dt
                    if (burstRemaining > 0f) {
                        burstRemaining = (burstRemaining - dt).coerceAtLeast(0f)
                    } else {
                        nextAmbientIn -= dt
                        if (nextAmbientIn <= 0f) {
                            currentSeed = rng.nextLong()
                            currentIsAmbient = true
                            burstRemaining = burstDurationSec
                            val span = (ambientIntervalMaxSec - ambientIntervalMinSec).coerceAtLeast(1f)
                            nextAmbientIn = ambientIntervalMinSec + rng.nextFloat() * span
                        }
                    }
                    val progress = if (burstRemaining > 0f && burstDurationSec > 0f) {
                        (burstRemaining / burstDurationSec).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    state.value = MovieBurstState(
                        burstProgress = progress,
                        simTimeSec = simTime,
                        burstSeed = currentSeed,
                        isAmbientBurst = currentIsAmbient
                    )
                }
            }
        }
    }

    return state
}

@Suppress("DEPRECATION")
private fun triggerDoubleThumperHaptic(context: Context) {
    runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return

        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(
                VibrationEffect.createWaveform(
                    longArrayOf(0L, 26L, 72L, 38L),
                    intArrayOf(0, 140, 0, 210),
                    -1
                )
            )
        } else {
            vibrator.vibrate(longArrayOf(0L, 26L, 72L, 38L), -1)
        }
    }
}

private class GothamRainDrop(
    var x: Float,
    var y: Float,
    val lengthDp: Float,
    val speed: Float,
    val alpha: Float,
    val thicknessDp: Float
)

@Composable
private fun GothamRainOverlay(
    armGlobalTriggers: Boolean,
    previewTick: Int,
    actionTick: Int,
    navTick: Int,
    localBurstTick: Int
) {
    val haptic = LocalHapticFeedback.current
    val isLightBackground = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val motionState by rememberMovieBurstState(
        armGlobalTriggers = armGlobalTriggers,
        previewTick = previewTick,
        actionTick = actionTick,
        navTick = navTick,
        localBurstTick = localBurstTick,
        burstDurationSec = 0.78f,
        ambientIntervalMinSec = 4.5f,
        ambientIntervalMaxSec = 8.5f,
        onMajorBurstStart = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    )

    val drops = remember {
        val rng = Random(20260218)
        List(38) {
            GothamRainDrop(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                lengthDp = 16f + rng.nextFloat() * 24f,
                speed = 0.54f + rng.nextFloat() * 0.55f,
                alpha = 0.08f + rng.nextFloat() * 0.14f,
                thicknessDp = 0.8f + rng.nextFloat() * 0.7f
            )
        }
    }

    val lightningPath = remember { Path() }
    val branchPath1 = remember { Path() }
    val branchPath2 = remember { Path() }

    val rainShader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        rememberRuntimeShaderState(GOTHAM_RAIN_AGSL)
    } else {
        null
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (size.minDimension <= 1f) return@Canvas
        val t = motionState.simTimeSec
        val burst = motionState.burstProgress
        val flash = if (burst > 0f) {
            val flicker = when {
                burst > 0.86f -> 1.0f
                burst in 0.62f..0.76f -> 0.88f
                burst in 0.34f..0.46f -> 0.45f
                else -> 0.18f
            }
            (burst * flicker).coerceIn(0f, 1f)
        } else {
            0f
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && rainShader != null) {
            drawAgslPass(rainShader.first, rainShader.second, t, flash)
        }

        // Sweeping Gotham Searchlight cone from top-left header
        val sweep = sin(t * 0.52f) * 0.24f
        val beamOrigin = Offset(size.width * 0.18f, -size.height * 0.04f)
        val beamEnd = Offset(size.width * (0.58f + sweep), size.height * 0.76f)
        val beamColor = if (isLightBackground) Color(0xFFB45309) else Color(0xFFF5C451)
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(
                    beamColor.copy(alpha = (0.06f + flash * 0.12f).coerceIn(0f, 0.22f)),
                    beamColor.copy(alpha = 0.025f),
                    Color.Transparent
                ),
                start = beamOrigin,
                end = beamEnd
            ),
            start = beamOrigin,
            end = beamEnd,
            strokeWidth = size.width * 0.34f,
            cap = StrokeCap.Round
        )

        if (flash > 0.02f) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFE2E8F0).copy(alpha = flash * 0.22f),
                        Color.Transparent
                    )
                ),
                size = Size(size.width, size.height * 0.55f)
            )

            // Forked Taara / Bijli Lightning Strike hitting random screen targets (or player zone on actions)
            val boltRng = Random(motionState.burstSeed xor 0x607A3L)
            val startX = size.width * (0.12f + boltRng.nextFloat() * 0.76f)
            val targetX = if (!motionState.isAmbientBurst) {
                size.width * (0.28f + boltRng.nextFloat() * 0.44f)
            } else {
                startX + (boltRng.nextFloat() - 0.5f) * size.width * 0.35f
            }
            val startY = 0f
            val endY = if (!motionState.isAmbientBurst) {
                size.height * (0.68f + boltRng.nextFloat() * 0.24f)
            } else {
                size.height * (0.38f + boltRng.nextFloat() * 0.48f)
            }
            val segments = 10
            lightningPath.reset()
            branchPath1.reset()
            branchPath2.reset()
            var prevPt = Offset(startX, startY)
            lightningPath.moveTo(prevPt.x, prevPt.y)

            for (i in 1..segments) {
                val frac = i / segments.toFloat()
                val jitter = (boltRng.nextFloat() - 0.5f) * size.width * 0.14f * (1f - frac * 0.35f)
                val nx = (startX + (targetX - startX) * frac + jitter).coerceIn(12f, size.width - 12f)
                val ny = startY + (endY - startY) * frac
                lightningPath.lineTo(nx, ny)

                if (i == 3) {
                    val bDir = if (boltRng.nextBoolean()) 1f else -1f
                    var bx = nx
                    var by = ny
                    branchPath1.moveTo(bx, by)
                    for (j in 1..4) {
                        bx += bDir * size.width * (0.04f + boltRng.nextFloat() * 0.05f)
                        by += (endY - startY) * 0.07f
                        branchPath1.lineTo(bx, by)
                    }
                }
                if (i == 6) {
                    val bDir = if (boltRng.nextBoolean()) -1f else 1f
                    var bx = nx
                    var by = ny
                    branchPath2.moveTo(bx, by)
                    for (j in 1..3) {
                        bx += bDir * size.width * (0.035f + boltRng.nextFloat() * 0.04f)
                        by += (endY - startY) * 0.06f
                        branchPath2.lineTo(bx, by)
                    }
                }
                prevPt = Offset(nx, ny)
            }

            val boltAura = Color(0xFFBAE6FD).copy(alpha = (flash * 0.55f).coerceIn(0f, 0.65f))
            val boltCore = Color.White.copy(alpha = (flash * 0.96f).coerceIn(0f, 0.98f))
            drawPath(lightningPath, color = boltAura, style = Stroke(width = 11.dp.toPx(), cap = StrokeCap.Round))
            drawPath(branchPath1, color = boltAura, style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round))
            drawPath(branchPath2, color = boltAura, style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round))

            drawPath(lightningPath, color = boltCore, style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round))
            drawPath(branchPath1, color = boltCore, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
            drawPath(branchPath2, color = boltCore, style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round))

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFF5C451).copy(alpha = flash * 0.42f), Color.Transparent),
                    center = prevPt,
                    radius = 52.dp.toPx()
                ),
                radius = 52.dp.toPx(),
                center = prevPt
            )
        }

        val rainTint = if (isLightBackground) Color(0xFF475569) else Color(0xFF94A3B8)
        drops.forEach { d ->
            val yPos = (d.y + t * d.speed) % 1.08f - 0.04f
            val xPos = (d.x - t * d.speed * 0.18f % 1f + 1f) % 1f
            val startX = xPos * size.width
            val startY = yPos * size.height
            val lenPx = d.lengthDp.dp.toPx()
            drawLine(
                color = rainTint.copy(alpha = (d.alpha + flash * 0.14f).coerceIn(0.04f, 0.40f)),
                start = Offset(startX, startY),
                end = Offset(startX - lenPx * 0.19f, startY + lenPx),
                strokeWidth = d.thicknessDp.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun SpiderVerseChromaticOverlay(
    armGlobalTriggers: Boolean,
    previewTick: Int,
    actionTick: Int,
    navTick: Int,
    localBurstTick: Int
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isLightBackground = MaterialTheme.colorScheme.background.luminance() > 0.5f

    LaunchedEffect(Unit) {
        RhythmThemeGlitchAudio.preload(context)
    }

    val motionState by rememberMovieBurstState(
        armGlobalTriggers = armGlobalTriggers,
        previewTick = previewTick,
        actionTick = actionTick,
        navTick = navTick,
        localBurstTick = localBurstTick,
        burstDurationSec = 0.85f,
        ambientIntervalMinSec = 6.5f,
        ambientIntervalMaxSec = 11.0f,
        onMajorBurstStart = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            RhythmThemeGlitchAudio.playNextTurn(context, fullTakeover = false)
        }
    )

    val spiderShader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        rememberRuntimeShaderState(SPIDER_VERSE_AGSL)
    } else {
        null
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (size.minDimension <= 1f) return@Canvas
        val t = motionState.simTimeSec
        val burst = motionState.burstProgress
        val cyan = Color(0xFF05D9E8)
        val magenta = Color(0xFFFF2A6D)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && spiderShader != null) {
            drawAgslPass(spiderShader.first, spiderShader.second, t, burst)
        } else {
            // Pre-API-33 subtle corner Ben-Day halftone grid
            val step = 18.dp.toPx()
            val dotRadius = 1.8.dp.toPx()
            for (ix in 0..4) {
                for (iy in 0..4) {
                    val alpha = (0.14f - (ix + iy) * 0.015f).coerceAtLeast(0.02f)
                    drawCircle(
                        color = cyan.copy(alpha = alpha),
                        radius = dotRadius,
                        center = Offset(size.width - (ix + 0.8f) * step, (iy + 1.2f) * step)
                    )
                    drawCircle(
                        color = magenta.copy(alpha = alpha),
                        radius = dotRadius,
                        center = Offset((ix + 0.8f) * step, size.height - (iy + 1.2f) * step)
                    )
                }
            }
        }

        if (burst > 0.02f) {
            // 1. Spider-Man Shooting Web Strand + Snapping Radial Web Net!
            val webRng = Random(motionState.burstSeed xor 0x1610L)
            val corner = webRng.nextInt(4)
            val origin = when (corner) {
                0 -> Offset(0f, size.height * 0.12f)
                1 -> Offset(size.width, size.height * 0.14f)
                2 -> Offset(0f, size.height * 0.78f)
                else -> Offset(size.width, size.height * 0.76f)
            }
            val impact = Offset(
                size.width * (0.28f + webRng.nextFloat() * 0.44f),
                size.height * (0.26f + webRng.nextFloat() * 0.46f)
            )
            val elapsed = 1f - burst // 0 -> 1 over burst life
            val shootFrac = (elapsed / 0.34f).coerceIn(0f, 1f)
            val fadeAlpha = (burst * 1.45f).coerceIn(0f, 1f)
            val currentTip = Offset(
                origin.x + (impact.x - origin.x) * shootFrac,
                origin.y + (impact.y - origin.y) * shootFrac
            )
            val strandColor = (if (isLightBackground) Color(0xFF0F172A) else Color.White).copy(alpha = 0.86f * fadeAlpha)
            // Subtle RGB ink rim beside main web strand
            drawLine(
                color = cyan.copy(alpha = 0.42f * fadeAlpha),
                start = origin + Offset(-2.dp.toPx(), -1.5.dp.toPx()),
                end = currentTip + Offset(-2.dp.toPx(), -1.5.dp.toPx()),
                strokeWidth = 2.6.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = magenta.copy(alpha = 0.42f * fadeAlpha),
                start = origin + Offset(2.dp.toPx(), 1.5.dp.toPx()),
                end = currentTip + Offset(2.dp.toPx(), 1.5.dp.toPx()),
                strokeWidth = 2.6.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = strandColor,
                start = origin,
                end = currentTip,
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )

            if (shootFrac > 0.72f) {
                val netOpen = ((elapsed - 0.24f) / 0.25f).coerceIn(0f, 1f)
                val netRadius = 68.dp.toPx() * netOpen
                val spokes = 7
                val baseAngle = kotlin.math.atan2(impact.y - origin.y, impact.x - origin.x)
                val spokeAlpha = 0.72f * fadeAlpha
                val ringAlpha = 0.62f * fadeAlpha
                for (idx in 0 until spokes) {
                    val a = baseAngle + ((idx - spokes / 2) * 0.42f)
                    drawLine(
                        color = strandColor.copy(alpha = spokeAlpha),
                        start = impact,
                        end = Offset(impact.x + cos(a) * netRadius, impact.y + sin(a) * netRadius),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                for (rIdx in 0 until 3) {
                    val ringFrac = when (rIdx) {
                        0 -> 0.38f
                        1 -> 0.68f
                        else -> 0.96f
                    }
                    for (idx in 0 until spokes - 1) {
                        val a1 = baseAngle + ((idx - spokes / 2) * 0.42f)
                        val a2 = baseAngle + (((idx + 1) - spokes / 2) * 0.42f)
                        val p1 = Offset(impact.x + cos(a1) * netRadius * ringFrac, impact.y + sin(a1) * netRadius * ringFrac)
                        val p2 = Offset(impact.x + cos(a2) * netRadius * ringFrac, impact.y + sin(a2) * netRadius * ringFrac)
                        drawLine(
                            color = strandColor.copy(alpha = ringAlpha),
                            start = p1,
                            end = p2,
                            strokeWidth = 1.25.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            // 2. Chromatic RGB Tear Slices on major bursts
            if (!motionState.isAmbientBurst) {
                val step = (t * 22f).toInt()
                val rng = Random(step.toLong() * 397L + 1610L)
                for (i in 0 until 7) {
                    val y = rng.nextFloat() * size.height
                    val h = (2.2f + rng.nextFloat() * 4.6f).dp.toPx()
                    val w = (0.18f + rng.nextFloat() * 0.42f) * size.width
                    val x = rng.nextFloat() * (size.width - w).coerceAtLeast(1f)
                    val shift = (5f + 12f * burst).dp.toPx()
                    val baseAlpha = (0.26f * burst * if (isLightBackground) 0.8f else 1f).coerceIn(0f, 0.34f)
                    drawRect(
                        color = cyan.copy(alpha = baseAlpha),
                        topLeft = Offset((x - shift).coerceAtLeast(0f), y),
                        size = Size(w, h)
                    )
                    drawRect(
                        color = magenta.copy(alpha = baseAlpha),
                        topLeft = Offset((x + shift).coerceAtMost(size.width - w), y + 1.dp.toPx()),
                        size = Size(w, h)
                    )
                }
            }
        }
    }
}

private class SpiceEmber(
    var x: Float,
    var y: Float,
    val radiusDp: Float,
    val speedY: Float,
    val speedX: Float,
    val phase: Float,
    val isAmber: Boolean
)

@Composable
private fun DuneSpiceOverlay(
    armGlobalTriggers: Boolean,
    previewTick: Int,
    actionTick: Int,
    navTick: Int,
    localBurstTick: Int
) {
    val context = LocalContext.current
    val isLightBackground = MaterialTheme.colorScheme.background.luminance() > 0.5f

    val motionState by rememberMovieBurstState(
        armGlobalTriggers = armGlobalTriggers,
        previewTick = previewTick,
        actionTick = actionTick,
        navTick = navTick,
        localBurstTick = localBurstTick,
        burstDurationSec = 1.05f,
        ambientIntervalMinSec = 6.0f,
        ambientIntervalMaxSec = 10.5f,
        onMajorBurstStart = { triggerDoubleThumperHaptic(context) }
    )

    val embers = remember {
        val rng = Random(20261212)
        List(32) { idx ->
            SpiceEmber(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                radiusDp = 1.2f + rng.nextFloat() * 2.2f,
                speedY = 0.032f + rng.nextFloat() * 0.052f,
                speedX = 0.014f + rng.nextFloat() * 0.025f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                isAmber = idx % 3 != 0
            )
        }
    }

    val duneShader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        rememberRuntimeShaderState(DUNE_SHIMMER_AGSL)
    } else {
        null
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (size.minDimension <= 1f) return@Canvas
        val t = motionState.simTimeSec
        val burst = motionState.burstProgress
        val sandColor = if (isLightBackground) Color(0xFFB45309) else Color(0xFFE6B87D)
        val spiceColor = if (isLightBackground) Color(0xFFC2410C) else Color(0xFFD97736)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && duneShader != null) {
            drawAgslPass(duneShader.first, duneShader.second, t, burst)
        } else {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.Transparent,
                        sandColor.copy(alpha = 0.06f + burst * 0.10f)
                    )
                )
            )
        }

        // Arrakis Incandescent Orbital Bombs / Bombardment Meteors streaking across sky
        if (burst > 0.02f) {
            val bombRng = Random(motionState.burstSeed xor 0xA88AC15L)
            val elapsed = 1f - burst // 0 -> 1
            val bombCount = if (motionState.isAmbientBurst) 2 else 3
            for (b in 0 until bombCount) {
                val delayFrac = b * 0.14f
                val localP = ((elapsed - delayFrac) / 0.62f).coerceIn(0f, 1.35f)
                val startX = size.width * (0.08f + bombRng.nextFloat() * 0.72f)
                val driftDx = size.width * (0.28f + bombRng.nextFloat() * 0.22f)
                val endY = size.height * (0.62f + bombRng.nextFloat() * 0.24f)
                val travelFrac = localP.coerceIn(0f, 1f)
                val headX = startX + driftDx * travelFrac
                val headY = -20.dp.toPx() + (endY + 20.dp.toPx()) * travelFrac

                if (localP > 0f && localP <= 1f) {
                    val tailX = headX - driftDx * 0.26f
                    val tailY = headY - endY * 0.22f
                    val bombAlpha = (1f - (localP * 0.3f)).coerceIn(0f, 1f)
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.Transparent, spiceColor.copy(alpha = 0.65f * bombAlpha), Color(0xFFFFEDD5)),
                            start = Offset(tailX, tailY),
                            end = Offset(headX, headY)
                        ),
                        start = Offset(tailX, tailY),
                        end = Offset(headX, headY),
                        strokeWidth = 4.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFFFFBEB), spiceColor.copy(alpha = 0.7f), Color.Transparent),
                            center = Offset(headX, headY),
                            radius = 16.dp.toPx()
                        ),
                        radius = 16.dp.toPx(),
                        center = Offset(headX, headY)
                    )
                }

                // Impact shockwave when projectile reaches horizon
                if (localP >= 0.88f) {
                    val impactP = ((localP - 0.88f) / 0.45f).coerceIn(0f, 1f)
                    val impactCenter = Offset(startX + driftDx, endY)
                    val ringR = (10f + impactP * 58f).dp.toPx().coerceAtLeast(1f)
                    val ringAlpha = (1f - impactP) * 0.52f
                    drawCircle(
                        color = spiceColor.copy(alpha = ringAlpha),
                        radius = ringR,
                        center = impactCenter,
                        style = Stroke(width = 2.6.dp.toPx())
                    )
                    val impactGlowR = (ringR * 1.4f).coerceAtLeast(1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(sandColor.copy(alpha = ringAlpha * 0.65f), Color.Transparent),
                            center = impactCenter,
                            radius = impactGlowR
                        ),
                        radius = impactGlowR,
                        center = impactCenter
                    )
                }
            }
        }

        val speedBoost = 1f + burst * 2.4f
        embers.forEach { e ->
            val driftY = (1f - ((e.y + t * e.speedY * speedBoost) % 1.06f)) + 0.03f
            val driftX = (e.x + t * e.speedX * speedBoost + sin(t * 1.4f + e.phase) * 0.018f) % 1f
            val twinkle = 0.42f + 0.58f * abs(sin(t * 1.9f + e.phase))
            val alpha = (twinkle * (0.28f + burst * 0.35f)).coerceIn(0.06f, 0.68f)
            drawCircle(
                color = (if (e.isAmber) sandColor else spiceColor).copy(alpha = alpha),
                radius = e.radiusDp.dp.toPx(),
                center = Offset(driftX * size.width, driftY * size.height)
            )
        }
    }
}

private class WoodspriteSpore(
    var x: Float,
    var y: Float,
    val radiusDp: Float,
    val speedY: Float,
    val swayAmp: Float,
    val phase: Float,
    val isCyan: Boolean
)

@Composable
private fun PandoraBioluminescenceOverlay(
    armGlobalTriggers: Boolean,
    previewTick: Int,
    actionTick: Int,
    navTick: Int,
    localBurstTick: Int
) {
    val haptic = LocalHapticFeedback.current
    val isLightBackground = MaterialTheme.colorScheme.background.luminance() > 0.5f

    val motionState by rememberMovieBurstState(
        armGlobalTriggers = armGlobalTriggers,
        previewTick = previewTick,
        actionTick = actionTick,
        navTick = navTick,
        localBurstTick = localBurstTick,
        burstDurationSec = 0.90f,
        onMajorBurstStart = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    )

    val spores = remember {
        val rng = Random(20261219)
        List(24) { idx ->
            WoodspriteSpore(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                radiusDp = 2.0f + rng.nextFloat() * 3.0f,
                speedY = 0.022f + rng.nextFloat() * 0.038f,
                swayAmp = 0.016f + rng.nextFloat() * 0.022f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                isCyan = idx % 3 != 0
            )
        }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (size.minDimension <= 1f) return@Canvas
        val t = motionState.simTimeSec
        val burst = motionState.burstProgress
        val cyan = if (isLightBackground) Color(0xFF0D9488) else Color(0xFF00F5D4)
        val violet = if (isLightBackground) Color(0xFF7E22CE) else Color(0xFFA855F7)

        val breath = 0.65f + 0.35f * sin(t * 1.4f)
        val cyanOrbR = (size.width * 0.52f).coerceAtLeast(1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    cyan.copy(alpha = 0.09f * breath),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.14f, size.height * 0.22f),
                radius = cyanOrbR
            ),
            radius = cyanOrbR,
            center = Offset(size.width * 0.14f, size.height * 0.22f)
        )
        val violetOrbR = (size.width * 0.56f).coerceAtLeast(1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    violet.copy(alpha = 0.085f * breath),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.88f, size.height * 0.78f),
                radius = violetOrbR
            ),
            radius = violetOrbR,
            center = Offset(size.width * 0.88f, size.height * 0.78f)
        )

        if (burst > 0.02f) {
            val expand = 1f - burst
            val rippleRadius = maxOf(size.width, size.height) * (0.12f + expand * 0.88f)
            val center = Offset(size.width * 0.5f, size.height * 0.56f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        cyan.copy(alpha = burst * 0.20f),
                        violet.copy(alpha = burst * 0.12f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = rippleRadius.coerceAtLeast(1f)
                ),
                radius = rippleRadius,
                center = center,
                style = Stroke(width = (3f + burst * 6f).dp.toPx())
            )
        }

        // Hanging glowing Eywa willow wisps along top edges
        for (v in 0..5) {
            val vx = size.width * (0.08f + v * 0.17f)
            val sway = sin(t * 0.9f + v) * 8.dp.toPx()
            val len = (36f + (v % 3) * 18f).dp.toPx()
            drawLine(
                brush = Brush.verticalGradient(
                    listOf((if (v % 2 == 0) cyan else violet).copy(alpha = 0.22f), Color.Transparent)
                ),
                start = Offset(vx, 0f),
                end = Offset(vx + sway, len),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        spores.forEach { s ->
            val cy = (1f - ((s.y + t * s.speedY) % 1.08f)) + 0.04f
            val cx = (s.x + sin(t * 1.25f + s.phase) * s.swayAmp).coerceIn(0f, 1f)
            val center = Offset(cx * size.width, cy * size.height)
            val coreColor = if (s.isCyan) cyan else violet
            val glowAlpha = (0.36f + 0.24f * abs(sin(t * 2.1f + s.phase)) + burst * 0.22f).coerceIn(0.12f, 0.78f)
            val r = s.radiusDp.dp.toPx()
            // Woodsprite flowing flagella tendrils
            val tendrilLen = r * 4.2f
            val tendrilSway = sin(t * 3.4f + s.phase) * r * 1.6f
            drawLine(
                color = coreColor.copy(alpha = glowAlpha * 0.34f),
                start = center,
                end = Offset(center.x + tendrilSway, center.y + tendrilLen),
                strokeWidth = 1.1.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = coreColor.copy(alpha = glowAlpha * 0.30f),
                radius = r * 2.9f,
                center = center
            )
            drawCircle(
                color = Color.White.copy(alpha = glowAlpha * 0.88f),
                radius = r * 0.88f,
                center = center
            )
        }
    }
}

private class StarSpec(
    val angle: Float,
    val baseRadius: Float,
    val speed: Float,
    val sizeDp: Float,
    val isCrimson: Boolean
)

@Composable
private fun GalacticHyperspaceOverlay(
    armGlobalTriggers: Boolean,
    previewTick: Int,
    actionTick: Int,
    navTick: Int,
    localBurstTick: Int
) {
    val haptic = LocalHapticFeedback.current
    val isLightBackground = MaterialTheme.colorScheme.background.luminance() > 0.5f

        val motionState by rememberMovieBurstState(
        armGlobalTriggers = armGlobalTriggers,
        previewTick = previewTick,
        actionTick = actionTick,
        navTick = navTick,
        localBurstTick = localBurstTick,
        burstDurationSec = 0.68f,
        ambientIntervalMinSec = 5.5f,
        ambientIntervalMaxSec = 9.5f,
        onMajorBurstStart = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    )

    val stars = remember {
        val rng = Random(20260504)
        List(38) { idx ->
            StarSpec(
                angle = rng.nextFloat() * (2f * PI.toFloat()),
                baseRadius = 0.08f + rng.nextFloat() * 0.88f,
                speed = 0.045f + rng.nextFloat() * 0.075f,
                sizeDp = 1.0f + rng.nextFloat() * 1.4f,
                isCrimson = idx % 10 == 0
            )
        }
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (size.minDimension <= 1f) return@Canvas
        val t = motionState.simTimeSec
        val burst = motionState.burstProgress
        val centerX = size.width * 0.5f
        val centerY = size.height * 0.48f
        val maxRad = maxOf(size.width, size.height) * 0.72f
        val icyBlue = if (isLightBackground) Color(0xFF0284C7) else Color(0xFF38BDF8)
        val crimson = if (isLightBackground) Color(0xFFDC2626) else Color(0xFFEF4444)
        val whiteStar = if (isLightBackground) Color(0xFF0F172A) else Color(0xFFF8FAFC)

        val warpMultiplier = 1f + burst * 4.5f
        stars.forEach { star ->
            val normDist = ((star.baseRadius + t * star.speed * warpMultiplier) % 1f)
            val radPx = normDist * maxRad
            val x = centerX + cos(star.angle) * radPx
            val y = centerY + sin(star.angle) * radPx
            val starColor = when {
                star.isCrimson -> crimson
                normDist > 0.55f -> icyBlue
                else -> whiteStar
            }
            val alpha = ((0.18f + normDist * 0.42f) + burst * 0.30f).coerceIn(0.08f, 0.78f)

            if (burst > 0.04f) {
                val tailLen = (14f + 78f * normDist * burst).dp.toPx()
                val tx = centerX + cos(star.angle) * (radPx - tailLen).coerceAtLeast(0f)
                val ty = centerY + sin(star.angle) * (radPx - tailLen).coerceAtLeast(0f)
                drawLine(
                    color = starColor.copy(alpha = alpha),
                    start = Offset(tx, ty),
                    end = Offset(x, y),
                    strokeWidth = (star.sizeDp * (0.9f + burst * 0.9f)).dp.toPx(),
                    cap = StrokeCap.Round
                )
            } else {
                drawCircle(
                    color = starColor.copy(alpha = alpha),
                    radius = star.sizeDp.dp.toPx(),
                    center = Offset(x, y)
                )
            }
        }

        // Crossing Crimson & Icy-Blue Laser Blaster Bolts
        if (burst > 0.04f) {
            val laserRng = Random(motionState.burstSeed xor 0xE3918E5L)
            val elapsed = 1f - burst
            for (k in 0 until 2) {
                val fromLeft = (k == 0) xor laserRng.nextBoolean()
                val boltColor = if (k == 0) crimson else icyBlue
                val y0 = size.height * (0.14f + laserRng.nextFloat() * 0.58f)
                val dy = (laserRng.nextFloat() - 0.5f) * size.height * 0.35f
                val p = ((elapsed - k * 0.14f) / 0.52f).coerceIn(0f, 1f)
                if (p > 0f && p < 1f) {
                    val sx = if (fromLeft) -40f + (size.width + 120f) * p else (size.width + 40f) - (size.width + 120f) * p
                    val sy = y0 + dy * p
                    val dir = if (fromLeft) 1f else -1f
                    val len = 62.dp.toPx()
                    drawLine(
                        color = boltColor.copy(alpha = 0.42f * burst),
                        start = Offset(sx - dir * len, sy - dy * 0.12f),
                        end = Offset(sx, sy),
                        strokeWidth = 7.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.92f * burst),
                        start = Offset(sx - dir * len * 0.85f, sy - dy * 0.10f),
                        end = Offset(sx, sy),
                        strokeWidth = 2.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}
