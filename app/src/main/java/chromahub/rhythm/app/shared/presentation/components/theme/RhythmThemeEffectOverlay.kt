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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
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
import kotlin.math.sqrt
import kotlin.random.Random

private const val MIN_TAKEOVER_SEC = 1.35f
private const val MAX_TAKEOVER_SEC = 2.6f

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
            RhythmThemeEffectType.WIZARDING_MAGIC -> {
                WizardingMagicOverlay(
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
    var burstProgress by remember { mutableFloatStateOf(0f) }
    var slicePhaseIntensity by remember { mutableFloatStateOf(0f) }
    var sliceStep by remember { mutableIntStateOf(0) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var renderSlicesAsNeutral by remember { mutableStateOf(false) }

    val gasClouds = remember { mutableStateListOf<DoomGasCloud>() }
    val doomParticles = remember { mutableStateListOf<DoomEnergyParticle>() }
    val scratchPath = remember { Path() }
    val riftVoidPath = remember { Path() }
    val riftEdgeLeftPath = remember { Path() }
    val riftEdgeRightPath = remember { Path() }
    val crackPath = remember { Path() }
    val arcPath = remember { Path() }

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
                        burstProgress = progress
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
                burstProgress = 0f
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

            // Earth-ripping / dimensional tear fissure across the screen
            drawDoomDimensionalRift(
                progress = burstProgress,
                burstIntensity = burstIntensity,
                elapsedSec = elapsedSec,
                burstSeed = burstSeed,
                sliceStep = sliceStep,
                riftVoidPath = riftVoidPath,
                riftEdgeLeftPath = riftEdgeLeftPath,
                riftEdgeRightPath = riftEdgeRightPath,
                crackPath = crackPath,
                arcPath = arcPath,
                shardPath = scratchPath
            )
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
                val edgeAlpha = 0.14f * slicePhaseIntensity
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

private fun DrawScope.drawDoomDimensionalRift(
    progress: Float,
    burstIntensity: Float,
    elapsedSec: Float,
    burstSeed: Long,
    sliceStep: Int,
    riftVoidPath: Path,
    riftEdgeLeftPath: Path,
    riftEdgeRightPath: Path,
    crackPath: Path,
    arcPath: Path,
    shardPath: Path
) {
    // Fast rip open (0.04..0.28), hold violently pulsing (0.28..0.68), snap shut (0.68..0.98)
    val openRaw = when {
        progress < 0.04f -> 0f
        progress < 0.28f -> {
            val u = (progress - 0.04f) / 0.24f
            1f - (1f - u) * (1f - u) * (1f - u)
        }
        progress < 0.68f -> 1f + 0.08f * sin((progress - 0.28f) * 28f)
        progress < 0.98f -> {
            val u = (progress - 0.68f) / 0.30f
            (1f - u * u).coerceAtLeast(0f)
        }
        else -> 0f
    }.coerceIn(0f, 1.15f)
    if (openRaw <= 0.02f) return

    val rng = Random(burstSeed xor 0xD00A7EA2L)
    val slantX = (rng.nextFloat() - 0.5f) * size.width * 0.24f
    val centerX = size.width * (0.42f + rng.nextFloat() * 0.16f)
    val startY = size.height * (0.04f + rng.nextFloat() * 0.06f)
    val endY = size.height * (0.90f + rng.nextFloat() * 0.06f)
    val epicenter = Offset(centerX, (startY + endY) * 0.48f)

    // Shockwave energy ring radiating as the earth splits
    val waveProgress = ((progress - 0.06f) / 0.55f).coerceIn(0f, 1f)
    if (waveProgress in 0.01f..0.98f) {
        val maxRingR = size.maxDimension * 0.62f
        val ringR = maxRingR * (1f - (1f - waveProgress) * (1f - waveProgress))
        val ringAlpha = ((1f - waveProgress) * 0.48f * burstIntensity).coerceIn(0f, 0.55f)
        drawCircle(
            color = Color(0xFF00E676).copy(alpha = ringAlpha),
            radius = ringR,
            center = epicenter,
            style = Stroke(width = (3.8f * (1f - waveProgress) + 1.2f).dp.toPx())
        )
        drawCircle(
            color = Color(0xFFB9F6CA).copy(alpha = ringAlpha * 0.7f),
            radius = (ringR * 0.94f).coerceAtLeast(1f),
            center = epicenter,
            style = Stroke(width = 1.2.dp.toPx())
        )
    }

    // Build jagged tectonic fissure spine and opposing torn lips
    val steps = 18
    val maxHalfWidth = size.width * 0.072f * openRaw
    val leftPts = ArrayList<Offset>(steps + 1)
    val rightPts = ArrayList<Offset>(steps + 1)
    val spinePts = ArrayList<Offset>(steps + 1)
    for (i in 0..steps) {
        val frac = i / steps.toFloat()
        val taper = sin(frac * PI.toFloat()).let { it * it }.coerceIn(0f, 1f)
        val jag = if (i == 0 || i == steps) 0f else (rng.nextFloat() - 0.5f) * size.width * 0.085f
        val sx = centerX + slantX * (frac - 0.5f) + jag
        val sy = startY + (endY - startY) * frac
        val asymL = 0.72f + rng.nextFloat() * 0.58f
        val asymR = 0.72f + rng.nextFloat() * 0.58f
        val hwL = maxHalfWidth * taper * asymL
        val hwR = maxHalfWidth * taper * asymR
        spinePts.add(Offset(sx, sy))
        leftPts.add(Offset(sx - hwL, sy))
        rightPts.add(Offset(sx + hwR, sy))
    }

    // Torn obsidian earth crust lips flanking the void
    val crustBand = 12.dp.toPx() * openRaw.coerceAtMost(1f)
    riftVoidPath.reset()
    riftEdgeLeftPath.reset()
    riftEdgeRightPath.reset()

    riftVoidPath.moveTo(leftPts[0].x, leftPts[0].y)
    for (i in 1..steps) riftVoidPath.lineTo(leftPts[i].x, leftPts[i].y)
    for (i in steps downTo 0) riftVoidPath.lineTo(rightPts[i].x, rightPts[i].y)
    riftVoidPath.close()

    riftEdgeLeftPath.moveTo(leftPts[0].x, leftPts[0].y)
    for (i in 1..steps) riftEdgeLeftPath.lineTo(leftPts[i].x, leftPts[i].y)
    for (i in steps downTo 0) {
        val taper = sin((i / steps.toFloat()) * PI.toFloat())
        riftEdgeLeftPath.lineTo(leftPts[i].x - crustBand * (0.5f + 0.8f * taper), leftPts[i].y)
    }
    riftEdgeLeftPath.close()

    riftEdgeRightPath.moveTo(rightPts[0].x, rightPts[0].y)
    for (i in 1..steps) riftEdgeRightPath.lineTo(rightPts[i].x, rightPts[i].y)
    for (i in steps downTo 0) {
        val taper = sin((i / steps.toFloat()) * PI.toFloat())
        riftEdgeRightPath.lineTo(rightPts[i].x + crustBand * (0.5f + 0.8f * taper), rightPts[i].y)
    }
    riftEdgeRightPath.close()

    val glowAlpha = (0.72f * burstIntensity * openRaw.coerceAtMost(1f)).coerceIn(0f, 0.85f)

    // Wide Latverian emerald bloom spilling from the split ground
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF00E676).copy(alpha = glowAlpha * 0.44f),
                Color(0xFF00C853).copy(alpha = glowAlpha * 0.18f),
                Color.Transparent
            ),
            center = epicenter,
            radius = (size.width * 0.72f * openRaw.coerceAtLeast(0.4f))
        ),
        radius = size.width * 0.72f * openRaw.coerceAtLeast(0.4f),
        center = epicenter
    )

    // Secondary jagged earth-fracture veins radiating out from the main tear
    val crackAlpha = (0.85f * burstIntensity * openRaw.coerceAtMost(1f)).coerceIn(0f, 0.90f)
    val crackReach = size.width * 0.36f * (0.35f + 0.65f * openRaw.coerceAtMost(1f))
    val branchIndices = intArrayOf(3, 5, 7, 9, 11, 13, 15)
    for (b in branchIndices.indices) {
        val pIdx = branchIndices[b]
        val side = if (b % 2 == 0) -1f else 1f
        val anchor = if (side < 0f) leftPts[pIdx] else rightPts[pIdx]
        var cx = anchor.x
        var cy = anchor.y
        crackPath.reset()
        crackPath.moveTo(cx, cy)
        val segs = 4 + (b % 2)
        for (s in 1..segs) {
            cx += side * (crackReach / segs) * (0.6f + rng.nextFloat() * 0.8f)
            cy += (rng.nextFloat() - 0.42f) * size.height * 0.068f
            crackPath.lineTo(cx, cy)
        }
        drawPath(
            path = crackPath,
            color = Color(0xFF04140B).copy(alpha = crackAlpha * 0.82f),
            style = Stroke(width = 4.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Miter)
        )
        drawPath(
            path = crackPath,
            color = Color(0xFF00E676).copy(alpha = crackAlpha * 0.72f),
            style = Stroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Miter)
        )
        drawPath(
            path = crackPath,
            color = Color(0xFFCCFF90).copy(alpha = crackAlpha * 0.88f),
            style = Stroke(width = 0.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Miter)
        )
    }

    // Torn obsidian earth crust borders along both lips
    val crustColor = Color(0xFF050F09).copy(alpha = (0.86f * openRaw.coerceAtMost(1f)).coerceIn(0f, 0.90f))
    drawPath(path = riftEdgeLeftPath, color = crustColor)
    drawPath(path = riftEdgeRightPath, color = crustColor)

    // Dimensional void interior glowing green-to-white-hot core
    drawPath(
        path = riftVoidPath,
        brush = Brush.horizontalGradient(
            colors = listOf(
                Color(0xFF00C853).copy(alpha = glowAlpha * 0.85f),
                Color(0xFF00E676).copy(alpha = glowAlpha * 0.96f),
                Color(0xFFE8FFF1).copy(alpha = (glowAlpha * 1.05f).coerceAtMost(0.95f)),
                Color(0xFF00E676).copy(alpha = glowAlpha * 0.96f),
                Color(0xFF00C853).copy(alpha = glowAlpha * 0.85f)
            ),
            startX = centerX - maxHalfWidth.coerceAtLeast(10f),
            endX = centerX + maxHalfWidth.coerceAtLeast(10f)
        )
    )

    // Razor bright metallic green rims highlighting the torn rock lips
    drawPath(
        path = riftVoidPath,
        color = Color(0xFF69F0AE).copy(alpha = (0.88f * burstIntensity * openRaw.coerceAtMost(1f)).coerceIn(0f, 0.94f)),
        style = Stroke(width = 2.2.dp.toPx(), join = StrokeJoin.Miter)
    )

    // Crackling green energy arcs bridging between left and right torn edges
    val arcRng = Random(burstSeed xor (sliceStep * 1337L + 0x55L))
    for (a in 0 until 5) {
        val idx = 2 + arcRng.nextInt(steps - 4)
        val lp = leftPts[idx]
        val rp = rightPts[idx]
        if (abs(rp.x - lp.x) < 6f) continue
        arcPath.reset()
        arcPath.moveTo(lp.x, lp.y)
        val mid1 = Offset(
            lp.x + (rp.x - lp.x) * 0.34f,
            lp.y + (arcRng.nextFloat() - 0.5f) * 26.dp.toPx()
        )
        val mid2 = Offset(
            lp.x + (rp.x - lp.x) * 0.68f,
            rp.y + (arcRng.nextFloat() - 0.5f) * 26.dp.toPx()
        )
        arcPath.lineTo(mid1.x, mid1.y)
        arcPath.lineTo(mid2.x, mid2.y)
        arcPath.lineTo(rp.x, rp.y)
        drawPath(
            path = arcPath,
            color = Color(0xFF00E676).copy(alpha = glowAlpha * 0.65f),
            style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
        )
        drawPath(
            path = arcPath,
            color = Color(0xFFF0FFF6).copy(alpha = glowAlpha * 0.95f),
            style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round)
        )
    }

    // Ejected dark Earth / obsidian rock shards tumbling outward from the split
    val shardTravel = ((progress - 0.08f) / 0.85f).coerceIn(0f, 1f)
    for (s in 0 until 10) {
        val spIdx = 2 + rng.nextInt(steps - 4)
        val origin = spinePts[spIdx]
        val dir = if (s % 2 == 0) -1f else 1f
        val dist = (18f + rng.nextFloat() * 115f).dp.toPx() * (0.2f + 0.8f * shardTravel)
        val vy = (rng.nextFloat() - 0.5f) * 90.dp.toPx() * shardTravel
        val sc = Offset(origin.x + dir * dist, origin.y + vy)
        val sz = (4.5f + rng.nextFloat() * 7.5f).dp.toPx() * (1f - shardTravel * 0.35f)
        val rot = (rng.nextFloat() * 360f) + dir * elapsedSec * (90f + s * 18f)
        val sAlpha = (burstIntensity * (1f - shardTravel * 0.45f)).coerceIn(0f, 0.92f)
        rotate(degrees = rot, pivot = sc) {
            shardPath.reset()
            shardPath.moveTo(sc.x - sz * 0.9f, sc.y - sz * 0.3f)
            shardPath.lineTo(sc.x + sz * 0.8f, sc.y - sz * 0.7f)
            shardPath.lineTo(sc.x + sz * 0.5f, sc.y + sz * 0.85f)
            shardPath.lineTo(sc.x - sz * 0.6f, sc.y + sz * 0.45f)
            shardPath.close()
            drawPath(path = shardPath, color = Color(0xFF07160E).copy(alpha = sAlpha))
            drawPath(
                path = shardPath,
                color = Color(0xFF69F0AE).copy(alpha = sAlpha * 0.85f),
                style = Stroke(width = 1.2.dp.toPx(), join = StrokeJoin.Miter)
            )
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
    val auroraPath = remember { Path() }

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (size.minDimension <= 1f) return@Canvas
        val t = simTime
        val primaryFlakeColor = if (isLightBackground) Color(0xFF0284C7) else Color.White
        val iceFlakeColor = if (isLightBackground) Color(0xFF38BDF8) else Color(0xFFB3E5FC)
        val lightAlphaBoost = if (isLightBackground) 0.72f else 1.0f

        // Silky animated Northern Lights (Aurora Borealis) curtains along top edge
        if (!isLightBackground) {
            for (layer in 0..1) {
                val bandColor = if (layer == 0) Color(0xFF22D3EE) else Color(0xFF34D399)
                val baseH = size.height * (0.09f + layer * 0.04f)
                auroraPath.reset()
                auroraPath.moveTo(0f, 0f)
                val segs = 10
                for (i in 0..segs) {
                    val xf = i / segs.toFloat()
                    val wave = sin(t * (0.45f + layer * 0.22f) + xf * 5.2f + layer * 1.4f) * 18.dp.toPx()
                    auroraPath.lineTo(xf * size.width, baseH + wave)
                }
                auroraPath.lineTo(size.width, 0f)
                auroraPath.close()
                drawPath(
                    path = auroraPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            bandColor.copy(alpha = 0.14f - layer * 0.04f),
                            bandColor.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        startY = 0f,
                        endY = baseH + 24.dp.toPx()
                    )
                )
            }
        }

        // Depth-layered snowfall: soft background bokeh + crisp rotating 6-point crystal flakes foreground
        snowflakes.forEachIndexed { idx, p ->
            val swayedX = (p.x + sin(t * p.swayFreq + p.phase) * p.swayAmp).coerceIn(0f, 1f)
            val center = Offset(swayedX * size.width, p.y * size.height)
            val r = p.radiusDp.dp.toPx()
            val color = (if (p.isIceTint) iceFlakeColor else primaryFlakeColor)
                .copy(alpha = (p.baseAlpha * lightAlphaBoost).coerceIn(0.08f, 0.72f))
            if (idx % 4 == 0 && r > 2.4.dp.toPx()) {
                val arm = r * 1.55f
                rotate(degrees = (t * 28f + p.phase * 40f) % 360f, pivot = center) {
                    for (a in 0 until 3) {
                        val rad = a * (PI.toFloat() / 3f)
                        val dx = cos(rad) * arm
                        val dy = sin(rad) * arm
                        drawLine(
                            color = color,
                            start = Offset(center.x - dx, center.y - dy),
                            end = Offset(center.x + dx, center.y + dy),
                            strokeWidth = 1.0.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                    drawCircle(color = color.copy(alpha = color.alpha * 0.65f), radius = r * 0.45f, center = center)
                }
            } else {
                drawCircle(color = color.copy(alpha = color.alpha * 0.42f), radius = r * 1.65f, center = center)
                drawCircle(color = color, radius = r * 0.85f, center = center)
            }
        }

        // New Year realistic bursting chrysanthemum fireworks + golden twinkle sparkles
        if (showSparkles) {
            val fwCount = 2
            for (fw in 0 until fwCount) {
                val cycle = (t * 0.48f + fw * 0.52f) % 1f
                val fwX = size.width * (if (fw == 0) 0.28f else 0.72f) + sin((t * 0.2f).toInt() * 3.1f + fw) * size.width * 0.10f
                val fwY = size.height * (if (fw == 0) 0.24f else 0.34f)
                val shellColor = if (fw == 0) Color(0xFFFFD54F) else Color(0xFF7DD3FC)
                if (cycle < 0.28f) {
                    val launchP = cycle / 0.28f
                    val ry = size.height * 0.65f - (size.height * 0.65f - fwY) * launchP
                    drawLine(
                        brush = Brush.verticalGradient(listOf(shellColor.copy(alpha = 0.85f), Color.Transparent)),
                        start = Offset(fwX, ry),
                        end = Offset(fwX, ry + 32.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                } else {
                    val burstP = ((cycle - 0.28f) / 0.72f).coerceIn(0f, 1f)
                    val fade = (1f - burstP).let { it * it }
                    val spread = (14f + 78f * (1f - (1f - burstP) * (1f - burstP))).dp.toPx()
                    val gravityDrop = 28.dp.toPx() * burstP * burstP
                    val rays = 14
                    for (rIdx in 0 until rays) {
                        val ang = (rIdx / rays.toFloat()) * (2f * PI.toFloat()) + fw * 0.2f
                        val hx = fwX + cos(ang) * spread
                        val hy = fwY + sin(ang) * spread + gravityDrop
                        val tx = fwX + cos(ang) * spread * 0.68f
                        val ty = fwY + sin(ang) * spread * 0.68f + gravityDrop * 0.6f
                        drawLine(
                            color = shellColor.copy(alpha = 0.78f * fade),
                            start = Offset(tx, ty),
                            end = Offset(hx, hy),
                            strokeWidth = 1.6.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.88f * fade),
                            radius = 1.5.dp.toPx(),
                            center = Offset(hx, hy)
                        )
                    }
                }
            }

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

    val mainBoltPath = remember { Path() }
    val primaryBranches = remember { List(5) { Path() } }
    val secondaryBranches = remember { List(10) { Path() } }

    val rainShader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        rememberRuntimeShaderState(GOTHAM_RAIN_AGSL)
    } else {
        null
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (size.minDimension <= 1f) return@Canvas
        val t = motionState.simTimeSec
        val burst = motionState.burstProgress
        // Realistic cloud-to-ground lightning multi-strobe envelope (leader -> peak strike -> re-strike -> ionization fade)
        val flash = if (burst > 0f) {
            when {
                burst > 0.92f -> ((1f - burst) / 0.08f) * 0.55f // leader flash
                burst > 0.80f -> 1.0f // blinding main return stroke
                burst > 0.72f -> 0.24f // brief dark trough
                burst > 0.58f -> 0.92f // violent second re-strike
                burst > 0.50f -> 0.30f
                burst > 0.36f -> 0.58f // tertiary flicker
                else -> (burst / 0.36f).let { it * it } * 0.38f // decaying ionization afterglow
            }.coerceIn(0f, 1f)
        } else {
            0f
        }
        val skyGlow = if (burst > 0f) (burst * 0.95f + flash * 0.45f).coerceIn(0f, 1f) else 0f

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

        val boltRng = Random(motionState.burstSeed xor 0x607A3L)
        val startX = size.width * (0.16f + boltRng.nextFloat() * 0.68f)

        if (skyGlow > 0.02f) {
            // Layered storm-cloud flash illumination centered above the bolt origin
            val cloudOrigin = Offset(startX, size.height * 0.02f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFEDF4FF).copy(alpha = skyGlow * 0.34f),
                        Color(0xFF93C5FD).copy(alpha = skyGlow * 0.16f),
                        Color.Transparent
                    ),
                    center = cloudOrigin,
                    radius = size.width * 0.85f
                ),
                radius = size.width * 0.85f,
                center = cloudOrigin
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFCBD5E1).copy(alpha = skyGlow * 0.20f),
                        Color.Transparent
                    ),
                    center = Offset((startX + size.width * 0.5f) * 0.5f, size.height * 0.08f),
                    radius = size.width * 0.58f
                ),
                radius = size.width * 0.58f,
                center = Offset((startX + size.width * 0.5f) * 0.5f, size.height * 0.08f)
            )
        }

        if (flash > 0.04f) {
            val endX = if (!motionState.isAmbientBurst) {
                size.width * (0.28f + boltRng.nextFloat() * 0.44f)
            } else {
                (startX + (boltRng.nextFloat() - 0.5f) * size.width * 0.36f)
                    .coerceIn(size.width * 0.08f, size.width * 0.92f)
            }
            val endY = if (!motionState.isAmbientBurst) {
                size.height * (0.68f + boltRng.nextFloat() * 0.24f)
            } else {
                size.height * (0.44f + boltRng.nextFloat() * 0.40f)
            }

            // Recursive midpoint-displacement fractal lightning bolt (realistic micro-jags)
            val mainPts = subdivideLightningPoints(
                start = Offset(startX, -8.dp.toPx()),
                end = Offset(endX, endY),
                displacement = size.width * 0.16f,
                iterations = 5, // 32 crisp organic segments
                rng = boltRng
            )
            mainBoltPath.reset()
            mainBoltPath.moveTo(mainPts[0].x, mainPts[0].y)
            for (i in 1 until mainPts.size) mainBoltPath.lineTo(mainPts[i].x, mainPts[i].y)

            var primaryCount = 0
            var secondaryCount = 0
            val splitIndices = intArrayOf(4, 9, 14, 19, 24)
            for (sIdx in splitIndices) {
                if (primaryCount >= primaryBranches.size || sIdx >= mainPts.size - 2) break
                val originPt = mainPts[sIdx]
                val side = if (boltRng.nextBoolean()) 1f else -1f
                val spanX = side * size.width * (0.10f + boltRng.nextFloat() * 0.16f)
                val spanY = (endY - originPt.y) * (0.26f + boltRng.nextFloat() * 0.28f)
                val bEnd = Offset(
                    (originPt.x + spanX).coerceIn(8f, size.width - 8f),
                    (originPt.y + spanY).coerceAtMost(size.height * 0.94f)
                )
                val bPts = subdivideLightningPoints(
                    start = originPt,
                    end = bEnd,
                    displacement = size.width * 0.055f,
                    iterations = 3,
                    rng = boltRng
                )
                val pPath = primaryBranches[primaryCount++]
                pPath.reset()
                pPath.moveTo(bPts[0].x, bPts[0].y)
                for (i in 1 until bPts.size) pPath.lineTo(bPts[i].x, bPts[i].y)

                // Hair-thin forked sub-tendrils off primary branches
                val subSpawns = if (primaryCount <= 3) 2 else 1
                for (k in 0 until subSpawns) {
                    if (secondaryCount >= secondaryBranches.size) break
                    val anchorIdx = (2 + k * 2).coerceAtMost(bPts.size - 2)
                    val subStart = bPts[anchorIdx]
                    val subSide = if (boltRng.nextBoolean()) side else -side
                    val subEnd = Offset(
                        (subStart.x + subSide * size.width * (0.04f + boltRng.nextFloat() * 0.08f))
                            .coerceIn(6f, size.width - 6f),
                        (subStart.y + size.height * (0.05f + boltRng.nextFloat() * 0.09f))
                            .coerceAtMost(size.height * 0.96f)
                    )
                    val subPts = subdivideLightningPoints(
                        start = subStart,
                        end = subEnd,
                        displacement = size.width * 0.025f,
                        iterations = 2,
                        rng = boltRng
                    )
                    val sPath = secondaryBranches[secondaryCount++]
                    sPath.reset()
                    sPath.moveTo(subPts[0].x, subPts[0].y)
                    for (i in 1 until subPts.size) sPath.lineTo(subPts[i].x, subPts[i].y)
                }
            }

            // 4-layer atmospheric plasma bloom -> electric cyan-violet corona -> ice glow -> white-hot core
            val outerCorona = Color(0xFF7C8CFF).copy(alpha = (flash * 0.22f).coerceIn(0f, 0.28f))
            val ionSheath = Color(0xFF7DD3FC).copy(alpha = (flash * 0.44f).coerceIn(0f, 0.52f))
            val innerGlow = Color(0xFFE0F2FE).copy(alpha = (flash * 0.72f).coerceIn(0f, 0.80f))
            val plasmaCore = Color(0xFFFCFDFF).copy(alpha = (flash * 0.98f).coerceIn(0f, 1.0f))

            drawPath(mainBoltPath, outerCorona, style = Stroke(width = 28.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(mainBoltPath, ionSheath, style = Stroke(width = 13.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(mainBoltPath, innerGlow, style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

            for (i in 0 until primaryCount) {
                drawPath(primaryBranches[i], ionSheath, style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(primaryBranches[i], innerGlow, style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            for (i in 0 until secondaryCount) {
                drawPath(secondaryBranches[i], ionSheath, style = Stroke(width = 3.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }

            // Razor-hot white plasma cores
            drawPath(mainBoltPath, plasmaCore, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            for (i in 0 until primaryCount) {
                drawPath(primaryBranches[i], plasmaCore, style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            for (i in 0 until secondaryCount) {
                drawPath(secondaryBranches[i], plasmaCore.copy(alpha = plasmaCore.alpha * 0.82f), style = Stroke(width = 0.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }

            // Impact ground-flash spark bloom
            val strikePt = mainPts.last()
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = flash * 0.70f),
                        Color(0xFF93C5FD).copy(alpha = flash * 0.36f),
                        Color(0xFFF5C451).copy(alpha = flash * 0.18f),
                        Color.Transparent
                    ),
                    center = strikePt,
                    radius = 64.dp.toPx()
                ),
                radius = 64.dp.toPx(),
                center = strikePt
            )
        }

        val rainTint = if (isLightBackground) Color(0xFF475569) else Color(0xFF94A3B8)
        drops.forEach { d ->
            val yPos = (d.y + t * d.speed) % 1.08f - 0.04f
            val xPos = (d.x - t * d.speed * 0.18f % 1f + 1f) % 1f
            val startXRain = xPos * size.width
            val startYRain = yPos * size.height
            val lenPx = d.lengthDp.dp.toPx()
            val nearBoltBoost = if (flash > 0.08f) {
                val distFrac = abs(startXRain - startX) / size.width.coerceAtLeast(1f)
                (1f - distFrac * 2.2f).coerceIn(0f, 1f) * flash * 0.34f
            } else 0f
            val dropColor = if (nearBoltBoost > 0.08f) Color(0xFFE2EEFF) else rainTint
            drawLine(
                color = dropColor.copy(alpha = (d.alpha + nearBoltBoost).coerceIn(0.04f, 0.56f)),
                start = Offset(startXRain, startYRain),
                end = Offset(startXRain - lenPx * 0.19f, startYRain + lenPx),
                strokeWidth = d.thicknessDp.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

private fun subdivideLightningPoints(
    start: Offset,
    end: Offset,
    displacement: Float,
    iterations: Int,
    rng: Random
): List<Offset> {
    var pts = listOf(start, end)
    var disp = displacement
    repeat(iterations) {
        val next = ArrayList<Offset>(pts.size * 2)
        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            next.add(a)
            val mx = (a.x + b.x) * 0.5f
            val my = (a.y + b.y) * 0.5f
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val nx = -dy / len
            val ny = dx / len
            val offsetAmt = (rng.nextFloat() - 0.5f) * 2f * disp
            next.add(Offset(mx + nx * offsetAmt, my + ny * offsetAmt * 0.45f))
        }
        next.add(pts.last())
        pts = next
        disp *= 0.52f
    }
    return pts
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

    val webCablePath = remember { Path() }
    val webArcPath = remember { Path() }
    val handPath = remember { Path() }

    val motionState by rememberMovieBurstState(
        armGlobalTriggers = armGlobalTriggers,
        previewTick = previewTick,
        actionTick = actionTick,
        navTick = navTick,
        localBurstTick = localBurstTick,
        burstDurationSec = 1.15f,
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
            // 1. Realistic Pressurized Web Shot + Catenary Silk Web + Shooting Gloved Hand ("Thwip" pose!)
            val webRng = Random(motionState.burstSeed xor 0x1610L)
            val corner = webRng.nextInt(4)
            val isLeftOrigin = corner == 0 || corner == 2
            val edgeOrigin = when (corner) {
                0 -> Offset(0f, size.height * 0.16f)
                1 -> Offset(size.width, size.height * 0.18f)
                2 -> Offset(0f, size.height * 0.78f)
                else -> Offset(size.width, size.height * 0.76f)
            }
            val impact = Offset(
                size.width * (0.30f + webRng.nextFloat() * 0.40f),
                size.height * (0.28f + webRng.nextFloat() * 0.42f)
            )
            val elapsed = (1f - burst).coerceIn(0f, 1f) // 0 -> 1 over burst life
            val fadeAlpha = when {
                elapsed < 0.08f -> elapsed / 0.08f
                elapsed > 0.72f -> ((1f - elapsed) / 0.28f).coerceIn(0f, 1f)
                else -> 1f
            }

            // Hand entrance/recoil/retraction envelope
            val handReach = when {
                elapsed < 0.14f -> (elapsed / 0.14f).let { 1f - (1f - it) * (1f - it) }
                elapsed < 0.22f -> 1f - 0.14f * sin(((elapsed - 0.14f) / 0.08f) * PI.toFloat()) // snappy recoil!
                elapsed < 0.50f -> 1f
                elapsed < 0.78f -> (1f - (elapsed - 0.50f) / 0.28f).let { it * it }
                else -> 0f
            }.coerceIn(0f, 1f)

            val shotAngleRad = atan2(impact.y - edgeOrigin.y, impact.x - edgeOrigin.x)
            val dirX = cos(shotAngleRad)
            val dirY = sin(shotAngleRad)
            val perpX = -dirY
            val perpY = dirX

            // Nozzle point advances smoothly from edge into the frame with the gloved hand
            val nozzleAdvance = 72.dp.toPx() * handReach
            val nozzlePt = Offset(edgeOrigin.x + dirX * nozzleAdvance, edgeOrigin.y + dirY * nozzleAdvance)
            val shootFrac = ((elapsed - 0.08f) / 0.24f).coerceIn(0f, 1f)

            if (shootFrac > 0.01f) {
                val tipPt = Offset(
                    nozzlePt.x + (impact.x - nozzlePt.x) * shootFrac,
                    nozzlePt.y + (impact.y - nozzlePt.y) * shootFrac
                )
                val recoilAmp = if (shootFrac < 1f) {
                    14.dp.toPx() * sin(shootFrac * PI.toFloat())
                } else {
                    val afterImpact = ((elapsed - 0.32f) / 0.45f).coerceIn(0f, 1f)
                    10.dp.toPx() * (1f - afterImpact) * sin(afterImpact * 22f)
                }
                val ctrlPt = Offset(
                    (nozzlePt.x + tipPt.x) * 0.5f + perpX * recoilAmp,
                    (nozzlePt.y + tipPt.y) * 0.5f + perpY * recoilAmp
                )

                val webMainColor = (if (isLightBackground) Color(0xFF1E293B) else Color(0xFFF1F5F9))
                val webShadowColor = (if (isLightBackground) Color(0xFF0F172A) else Color.Black)
                    .copy(alpha = 0.34f * fadeAlpha)

                // Main pressurized dual-strand silk cable (shadow + RGB hint + silk body + glossy highlight)
                webCablePath.reset()
                webCablePath.moveTo(nozzlePt.x, nozzlePt.y)
                webCablePath.quadraticTo(ctrlPt.x, ctrlPt.y, tipPt.x, tipPt.y)

                drawPath(
                    path = webCablePath,
                    color = webShadowColor,
                    style = Stroke(width = 4.4.dp.toPx(), cap = StrokeCap.Round)
                )
                if (!motionState.isAmbientBurst) {
                    drawPath(
                        path = webCablePath,
                        color = cyan.copy(alpha = 0.30f * fadeAlpha),
                        style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
                drawPath(
                    path = webCablePath,
                    color = webMainColor.copy(alpha = 0.88f * fadeAlpha),
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                )
                drawPath(
                    path = webCablePath,
                    color = Color.White.copy(alpha = 0.94f * fadeAlpha),
                    style = Stroke(width = 0.95.dp.toPx(), cap = StrokeCap.Round)
                )

                // Pressurized companion twisted silk strand
                val twistAmp = (3.5.dp.toPx() + 4.dp.toPx() * (1f - shootFrac))
                webArcPath.reset()
                webArcPath.moveTo(nozzlePt.x, nozzlePt.y)
                webArcPath.quadraticTo(
                    ctrlPt.x - perpX * twistAmp,
                    ctrlPt.y - perpY * twistAmp,
                    tipPt.x,
                    tipPt.y
                )
                drawPath(
                    path = webArcPath,
                    color = webMainColor.copy(alpha = 0.48f * fadeAlpha),
                    style = Stroke(width = 1.0.dp.toPx(), cap = StrokeCap.Round)
                )

                // Nozzle mist burst when liquid silk fires
                if (elapsed in 0.08f..0.28f) {
                    val puff = ((elapsed - 0.08f) / 0.20f).coerceIn(0f, 1f)
                    drawCircle(
                        color = Color.White.copy(alpha = (1f - puff) * 0.55f),
                        radius = (6f + 16f * puff).dp.toPx(),
                        center = nozzlePt,
                        style = Stroke(width = (2.2f - 1.4f * puff).dp.toPx())
                    )
                }
            }

            // Realistic Catenary-Sagging Radial + Spiral Spider Web Net on impact!
            if (elapsed > 0.26f) {
                val netOpen = ((elapsed - 0.26f) / 0.24f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }
                val baseNetR = 88.dp.toPx() * netOpen
                val spokeCount = 11
                val spokeAngles = FloatArray(spokeCount) { idx ->
                    val even = (idx / spokeCount.toFloat()) * (2f * PI.toFloat())
                    val jitter = (webRng.nextFloat() - 0.5f) * 0.14f
                    shotAngleRad + even + jitter
                }
                val spokeLengths = FloatArray(spokeCount) {
                    baseNetR * (0.80f + webRng.nextFloat() * 0.36f)
                }

                val silkStroke = (if (isLightBackground) Color(0xFF1E293B) else Color(0xFFE2E8F0))
                val silkShadow = (if (isLightBackground) Color(0xFF0F172A) else Color.Black).copy(alpha = 0.26f * fadeAlpha)

                // Impact anchor splat wisps
                drawCircle(
                    color = Color.White.copy(alpha = 0.72f * fadeAlpha),
                    radius = (4.5f * netOpen + 1.5f).dp.toPx(),
                    center = impact
                )

                // Radial anchor threads
                for (i in 0 until spokeCount) {
                    val end = Offset(
                        impact.x + cos(spokeAngles[i]) * spokeLengths[i],
                        impact.y + sin(spokeAngles[i]) * spokeLengths[i]
                    )
                    drawLine(silkShadow, impact, end, strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(silkStroke.copy(alpha = 0.76f * fadeAlpha), impact, end, strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(Color.White.copy(alpha = 0.65f * fadeAlpha), impact, end, strokeWidth = 0.6.dp.toPx(), cap = StrokeCap.Round)
                }

                // 5 curved catenary-sagging silk rings + glistening intersection droplets
                val ringFracs = floatArrayOf(0.20f, 0.38f, 0.56f, 0.75f, 0.93f)
                for (rIdx in ringFracs.indices) {
                    val rf = ringFracs[rIdx]
                    if (netOpen < rf * 0.5f) continue
                    for (i in 0 until spokeCount) {
                        val nextI = (i + 1) % spokeCount
                        val p1 = Offset(
                            impact.x + cos(spokeAngles[i]) * spokeLengths[i] * rf,
                            impact.y + sin(spokeAngles[i]) * spokeLengths[i] * rf
                        )
                        val p2 = Offset(
                            impact.x + cos(spokeAngles[nextI]) * spokeLengths[nextI] * rf,
                            impact.y + sin(spokeAngles[nextI]) * spokeLengths[nextI] * rf
                        )
                        // Curve gently inward toward impact to simulate real silk tension sag!
                        val mx = (p1.x + p2.x) * 0.5f
                        val my = (p1.y + p2.y) * 0.5f
                        val ctrl = Offset(
                            mx + (impact.x - mx) * 0.22f,
                            my + (impact.y - my) * 0.22f
                        )
                        webArcPath.reset()
                        webArcPath.moveTo(p1.x, p1.y)
                        webArcPath.quadraticTo(ctrl.x, ctrl.y, p2.x, p2.y)
                        drawPath(
                            path = webArcPath,
                            color = silkShadow,
                            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                        )
                        drawPath(
                            path = webArcPath,
                            color = silkStroke.copy(alpha = (0.64f - rIdx * 0.04f) * fadeAlpha),
                            style = Stroke(width = 1.05.dp.toPx(), cap = StrokeCap.Round)
                        )
                        if (rIdx % 2 == 1 && i % 2 == 0) {
                            drawCircle(
                                color = Color.White.copy(alpha = 0.85f * fadeAlpha),
                                radius = 1.25.dp.toPx(),
                                center = p1
                            )
                        }
                    }
                }
            }

            // Draw the realistic shaded red-and-blue webbed Spider-Man hand in thwip pose
            if (handReach > 0.03f) {
                drawRealisticSpiderHand(
                    wristAnchor = edgeOrigin,
                    aimAngleRad = shotAngleRad,
                    reachPx = nozzleAdvance,
                    flipY = !isLeftOrigin,
                    alpha = fadeAlpha,
                    handPath = handPath
                )
            }

            // 2. Chromatic RGB Tear Slices on major bursts
            if (!motionState.isAmbientBurst) {
                val step = (t * 22f).toInt()
                val rng = Random(step.toLong() * 397L + 1610L)
                for (i in 0 until 6) {
                    val y = rng.nextFloat() * size.height
                    val h = (2.0f + rng.nextFloat() * 4.2f).dp.toPx()
                    val w = (0.16f + rng.nextFloat() * 0.36f) * size.width
                    val x = rng.nextFloat() * (size.width - w).coerceAtLeast(1f)
                    val shift = (4f + 10f * burst).dp.toPx()
                    val baseAlpha = (0.20f * burst * if (isLightBackground) 0.75f else 1f).coerceIn(0f, 0.28f)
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

/**
 * Renders a shaded, anatomically proportioned Spider-Man gloved hand in the iconic "thwip" web-shooting pose
 * with 3-stop crimson suit shading, embossed black suit webbing, curled middle/ring fingers, and a metallic
 * wrist web-shooter cuff aligned seamlessly along the fired silk vector.
 */
private fun DrawScope.drawRealisticSpiderHand(
    wristAnchor: Offset,
    aimAngleRad: Float,
    reachPx: Float,
    flipY: Boolean,
    alpha: Float,
    handPath: Path
) {
    val scale = density * 0.86f
    val deg = aimAngleRad * (180f / PI.toFloat())
    val suitRedBrush = Brush.linearGradient(
        colors = listOf(
            Color(0xFFE11D48).copy(alpha = alpha),
            Color(0xFFBE123C).copy(alpha = alpha),
            Color(0xFF7F1D1D).copy(alpha = alpha)
        ),
        start = Offset(-36f * scale, -28f * scale),
        end = Offset(48f * scale, 28f * scale)
    )
    val webInk = Color(0xFF0F172A).copy(alpha = alpha * 0.88f)
    val cuffMetal = Brush.verticalGradient(
        colors = listOf(
            Color(0xFFCBD5E1).copy(alpha = alpha),
            Color(0xFF475569).copy(alpha = alpha),
            Color(0xFF1E293B).copy(alpha = alpha)
        ),
        startY = -20f * scale,
        endY = 20f * scale
    )
    val shadowColor = Color.Black.copy(alpha = 0.38f * alpha)

    withTransform({
        translate(left = wristAnchor.x + cos(aimAngleRad) * reachPx, top = wristAnchor.y + sin(aimAngleRad) * reachPx)
        rotate(degrees = deg, pivot = Offset.Zero)
        if (flipY) scale(scaleX = 1f, scaleY = -1f, pivot = Offset.Zero)
    }) {
        // Soft drop shadow behind glove
        drawOval(
            color = shadowColor,
            topLeft = Offset(-96f * scale, -24f * scale),
            size = Size(124f * scale, 52f * scale)
        )

        // Forearm sleeve (deep suit blue shadow edge into red glove)
        handPath.reset()
        handPath.moveTo(-110f * scale, -18f * scale)
        handPath.lineTo(-48f * scale, -16f * scale)
        handPath.lineTo(-48f * scale, 18f * scale)
        handPath.lineTo(-110f * scale, 21f * scale)
        handPath.close()
        drawPath(
            path = handPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF2563EB).copy(alpha = alpha),
                    Color(0xFF1E3A8A).copy(alpha = alpha),
                    Color(0xFF0F172A).copy(alpha = alpha)
                ),
                startY = -19f * scale,
                endY = 21f * scale
            )
        )

        // Extended thumb (pointing upward/outward in classic thwip)
        handPath.reset()
        handPath.moveTo(-36f * scale, -13f * scale)
        handPath.quadraticTo(-26f * scale, -36f * scale, -8f * scale, -40f * scale)
        handPath.quadraticTo(2f * scale, -41f * scale, -2f * scale, -28f * scale)
        handPath.quadraticTo(-10f * scale, -18f * scale, -12f * scale, -10f * scale)
        handPath.close()
        drawPath(handPath, brush = suitRedBrush)
        drawPath(handPath, color = webInk, style = Stroke(width = 1.4.dp.toPx(), join = StrokeJoin.Round))

        // Main palm + extended index finger (top) & pinky finger (bottom)
        handPath.reset()
        handPath.moveTo(-48f * scale, -16f * scale)
        handPath.lineTo(-12f * scale, -14f * scale)
        // Index finger reaching forward
        handPath.lineTo(30f * scale, -20f * scale)
        handPath.quadraticTo(37f * scale, -17f * scale, 31f * scale, -10f * scale)
        handPath.lineTo(4f * scale, -4f * scale)
        // Palm bridge behind curled middle & ring fingers
        handPath.lineTo(6f * scale, 7f * scale)
        // Pinky finger reaching forward slightly lower
        handPath.lineTo(25f * scale, 13f * scale)
        handPath.quadraticTo(31f * scale, 18f * scale, 24f * scale, 22f * scale)
        handPath.lineTo(-10f * scale, 17f * scale)
        handPath.lineTo(-48f * scale, 18f * scale)
        handPath.close()
        drawPath(handPath, brush = suitRedBrush)
        drawPath(handPath, color = webInk, style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round))

        // Raised suit webbing seams radiating across palm & fingers
        val seamLines = listOf(
            Offset(-44f * scale, -6f * scale) to Offset(26f * scale, -15f * scale),
            Offset(-44f * scale, 2f * scale) to Offset(4f * scale, 1f * scale),
            Offset(-44f * scale, 10f * scale) to Offset(22f * scale, 17f * scale)
        )
        seamLines.forEach { (a, b) ->
            drawLine(webInk.copy(alpha = alpha * 0.62f), a, b, strokeWidth = 1.0.dp.toPx())
        }
        for (arcX in floatArrayOf(-34f, -20f, -6f)) {
            handPath.reset()
            handPath.moveTo(arcX * scale, -15f * scale)
            handPath.quadraticTo((arcX - 5f) * scale, 1f * scale, arcX * scale, 17f * scale)
            drawPath(handPath, color = webInk.copy(alpha = alpha * 0.56f), style = Stroke(width = 1.0.dp.toPx()))
        }

        // Two curled fingers (middle & ring) pressing down on the palm web-shooter trigger
        for (fy in floatArrayOf(-4f, 6f)) {
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFF43F5E).copy(alpha = alpha),
                        Color(0xFF9F1239).copy(alpha = alpha)
                    ),
                    startY = (fy - 5f) * scale,
                    endY = (fy + 6f) * scale
                ),
                topLeft = Offset(-12f * scale, (fy - 5f) * scale),
                size = Size(20f * scale, 11f * scale),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f * scale, 5f * scale)
            )
            drawRoundRect(
                color = webInk,
                topLeft = Offset(-12f * scale, (fy - 5f) * scale),
                size = Size(20f * scale, 11f * scale),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f * scale, 5f * scale),
                style = Stroke(width = 1.2.dp.toPx())
            )
        }

        // Brushed-silver mechanical wrist web-shooter cuff + silk firing nozzle
        drawRoundRect(
            brush = cuffMetal,
            topLeft = Offset(-54f * scale, -18f * scale),
            size = Size(13f * scale, 37f * scale),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f * scale, 3f * scale)
        )
        drawRoundRect(
            color = Color(0xFFF8FAFC).copy(alpha = alpha * 0.8f),
            topLeft = Offset(-41f * scale, -4f * scale),
            size = Size(12f * scale, 8f * scale),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * scale, 2f * scale)
        )
        drawCircle(
            color = Color.White.copy(alpha = alpha * 0.92f),
            radius = 2.6f * scale,
            center = Offset(0f, 0f)
        )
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
    val windPath = remember { Path() }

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

        // Swirling desert sandstorm wind ribbons drifting smoothly across the horizon
        for (wIdx in 0..2) {
            val baseY = size.height * (0.64f + wIdx * 0.12f)
            val driftOffset = sin(t * (0.7f + wIdx * 0.25f) + wIdx * 1.9f) * 18.dp.toPx()
            windPath.reset()
            windPath.moveTo(-20f, baseY + driftOffset)
            windPath.quadraticTo(
                size.width * 0.35f, baseY - driftOffset * 0.8f,
                size.width * 0.65f, baseY + driftOffset * 0.6f
            )
            windPath.quadraticTo(
                size.width * 0.85f, baseY - driftOffset,
                size.width + 20f, baseY + driftOffset * 0.4f
            )
            drawPath(
                path = windPath,
                color = sandColor.copy(alpha = (0.08f + burst * 0.09f - wIdx * 0.015f).coerceAtLeast(0.03f)),
                style = Stroke(width = (10f + wIdx * 5f).dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Subtle golden Arrakis desert sun / astrolabe halo on major bursts
        if (burst > 0.05f) {
            val sunCenter = Offset(size.width * 0.78f, size.height * 0.22f)
            val haloR = (54f + 22f * burst).dp.toPx()
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(sandColor.copy(alpha = burst * 0.20f), Color.Transparent),
                    center = sunCenter,
                    radius = haloR * 1.8f
                ),
                radius = haloR * 1.8f,
                center = sunCenter
            )
            drawCircle(
                color = sandColor.copy(alpha = burst * 0.28f),
                radius = haloR,
                center = sunCenter,
                style = Stroke(width = 1.2.dp.toPx())
            )
        }

        // Realistic parabolic orbital incendiary bombs with smoke plumes, fiery cores, and blast dust domes
        if (burst > 0.02f) {
            val bombRng = Random(motionState.burstSeed xor 0xA88AC15L)
            val elapsed = 1f - burst // 0 -> 1
            val bombCount = if (motionState.isAmbientBurst) 2 else 3
            for (b in 0 until bombCount) {
                val delayFrac = b * 0.13f
                val localP = ((elapsed - delayFrac) / 0.60f).coerceIn(0f, 1.40f)
                val startX = size.width * (0.06f + bombRng.nextFloat() * 0.72f)
                val driftDx = size.width * (0.24f + bombRng.nextFloat() * 0.24f)
                val endY = size.height * (0.64f + bombRng.nextFloat() * 0.24f)
                val travelFrac = localP.coerceIn(0f, 1f)
                val headX = startX + driftDx * travelFrac
                val headY = -20.dp.toPx() + (endY + 20.dp.toPx()) * (travelFrac * (0.62f + 0.38f * travelFrac))

                if (localP > 0f && localP <= 1f) {
                    for (pIdx in 1..5) {
                        val back = (travelFrac - pIdx * 0.055f).coerceAtLeast(0f)
                        val px = startX + driftDx * back
                        val py = -20.dp.toPx() + (endY + 20.dp.toPx()) * (back * (0.62f + 0.38f * back))
                        drawCircle(
                            color = Color(0xFF78350F).copy(alpha = (0.22f - pIdx * 0.03f).coerceAtLeast(0.03f)),
                            radius = (5f + pIdx * 3.2f).dp.toPx(),
                            center = Offset(px, py)
                        )
                    }
                    val tailBack = (travelFrac - 0.20f).coerceAtLeast(0f)
                    val tailX = startX + driftDx * tailBack
                    val tailY = -20.dp.toPx() + (endY + 20.dp.toPx()) * (tailBack * (0.62f + 0.38f * tailBack))
                    val bombAlpha = (1f - (localP * 0.25f)).coerceIn(0f, 1f)
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.Transparent, spiceColor.copy(alpha = 0.72f * bombAlpha), Color(0xFFFFF7ED)),
                            start = Offset(tailX, tailY),
                            end = Offset(headX, headY)
                        ),
                        start = Offset(tailX, tailY),
                        end = Offset(headX, headY),
                        strokeWidth = 7.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color(0xFFFFFBEB).copy(alpha = 0.92f * bombAlpha),
                        start = Offset((tailX + headX) * 0.5f, (tailY + headY) * 0.5f),
                        end = Offset(headX, headY),
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFFFFFFF), spiceColor.copy(alpha = 0.85f), Color.Transparent),
                            center = Offset(headX, headY),
                            radius = 22.dp.toPx()
                        ),
                        radius = 22.dp.toPx(),
                        center = Offset(headX, headY)
                    )
                }

                if (localP >= 0.86f) {
                    val impactP = ((localP - 0.86f) / 0.52f).coerceIn(0f, 1f)
                    val impactCenter = Offset(startX + driftDx, endY)
                    val ringR = (12f + impactP * 76f).dp.toPx().coerceAtLeast(1f)
                    val ringAlpha = (1f - impactP).let { it * it } * 0.65f
                    drawCircle(
                        color = spiceColor.copy(alpha = ringAlpha),
                        radius = ringR,
                        center = impactCenter,
                        style = Stroke(width = (3.4f * (1f - impactP) + 0.8f).dp.toPx())
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFFFFBEB).copy(alpha = ringAlpha * 0.85f),
                                spiceColor.copy(alpha = ringAlpha * 0.55f),
                                Color.Transparent
                            ),
                            center = impactCenter,
                            radius = (ringR * 1.45f).coerceAtLeast(1f)
                        ),
                        radius = (ringR * 1.45f).coerceAtLeast(1f),
                        center = impactCenter
                    )
                    for (sp in 0 until 6) {
                        val ang = -PI.toFloat() * (0.15f + sp * 0.14f)
                        val sr = (10f + impactP * 68f).dp.toPx()
                        drawCircle(
                            color = Color(0xFFFFEDD5).copy(alpha = ringAlpha * 0.9f),
                            radius = 1.8.dp.toPx(),
                            center = Offset(impactCenter.x + cos(ang) * sr, impactCenter.y + sin(ang) * sr * 0.7f + 14.dp.toPx() * impactP * impactP)
                        )
                    }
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
    val vinePath = remember { Path() }
    val ciliaPath = remember { Path() }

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

        // Hanging organic Eywa willow vines with beaded glowing nodes along top edge
        for (v in 0..6) {
            val vx = size.width * (0.06f + v * 0.145f)
            val sway = sin(t * 0.9f + v * 1.1f) * 12.dp.toPx()
            val len = (48f + (v % 3) * 26f).dp.toPx()
            val vineColor = if (v % 2 == 0) cyan else violet
            vinePath.reset()
            vinePath.moveTo(vx, -4.dp.toPx())
            vinePath.quadraticTo(vx + sway * 0.5f, len * 0.5f, vx + sway, len)
            drawPath(
                path = vinePath,
                brush = Brush.verticalGradient(
                    listOf(vineColor.copy(alpha = 0.28f), vineColor.copy(alpha = 0.08f), Color.Transparent),
                    startY = 0f,
                    endY = len
                ),
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
            )
            for (b in 1..3) {
                val bf = b * 0.28f
                val bx = vx + sway * bf * bf
                val by = len * bf
                val beadPulse = 0.55f + 0.45f * sin(t * 2.6f + v + b)
                drawCircle(
                    color = vineColor.copy(alpha = 0.45f * beadPulse),
                    radius = (2.6f * beadPulse + 1.0f).dp.toPx(),
                    center = Offset(bx, by)
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.65f * beadPulse),
                    radius = 1.0.dp.toPx(),
                    center = Offset(bx, by)
                )
            }
        }

        spores.forEach { s ->
            val cy = (1f - ((s.y + t * s.speedY) % 1.08f)) + 0.04f
            val cx = (s.x + sin(t * 1.25f + s.phase) * s.swayAmp).coerceIn(0f, 1f)
            val center = Offset(cx * size.width, cy * size.height)
            val coreColor = if (s.isCyan) cyan else violet
            val glowAlpha = (0.36f + 0.24f * abs(sin(t * 2.1f + s.phase)) + burst * 0.24f).coerceIn(0.12f, 0.82f)
            val r = s.radiusDp.dp.toPx()
            for (tIdx in -1..1) {
                val tLen = r * (4.2f + (if (tIdx == 0) 1.4f else 0f))
                val sway1 = sin(t * 3.1f + s.phase + tIdx * 0.9f) * r * 1.4f
                val sway2 = cos(t * 2.5f + s.phase + tIdx * 0.7f) * r * 1.8f
                ciliaPath.reset()
                ciliaPath.moveTo(center.x + tIdx * r * 0.45f, center.y)
                ciliaPath.quadraticTo(
                    center.x + sway1 + tIdx * r * 0.6f, center.y + tLen * 0.5f,
                    center.x + sway2 + tIdx * r * 0.9f, center.y + tLen
                )
                drawPath(
                    path = ciliaPath,
                    color = coreColor.copy(alpha = glowAlpha * 0.42f),
                    style = Stroke(width = 0.95.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(coreColor.copy(alpha = glowAlpha * 0.44f), Color.Transparent),
                    center = center,
                    radius = r * 3.4f
                ),
                radius = r * 3.4f,
                center = center
            )
            drawCircle(
                color = Color.White.copy(alpha = glowAlpha * 0.90f),
                radius = r * 0.90f,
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

        // Crossing Crimson & Icy-Blue Laser Blaster Bolts + Hyperspace Deflector Ripple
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
                    val len = 68.dp.toPx()
                    drawLine(
                        color = boltColor.copy(alpha = 0.24f * burst),
                        start = Offset(sx - dir * len, sy - dy * 0.13f),
                        end = Offset(sx, sy),
                        strokeWidth = 14.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = boltColor.copy(alpha = 0.56f * burst),
                        start = Offset(sx - dir * len * 0.94f, sy - dy * 0.12f),
                        end = Offset(sx, sy),
                        strokeWidth = 7.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.96f * burst),
                        start = Offset(sx - dir * len * 0.85f, sy - dy * 0.10f),
                        end = Offset(sx, sy),
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
            if (!motionState.isAmbientBurst) {
                val shieldR = (28f + elapsed * 145f).dp.toPx()
                val shieldAlpha = ((1f - elapsed) * 0.38f).coerceIn(0f, 0.40f)
                drawCircle(
                    color = icyBlue.copy(alpha = shieldAlpha),
                    radius = shieldR,
                    center = Offset(centerX, centerY),
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = shieldAlpha * 0.55f), Color.Transparent),
                        center = Offset(centerX, centerY),
                        radius = (shieldR * 0.55f).coerceAtLeast(1f)
                    ),
                    radius = (shieldR * 0.55f).coerceAtLeast(1f),
                    center = Offset(centerX, centerY)
                )
            }
        }
    }
}

private class FloatingCandle(
    val x: Float,
    val baseY: Float,
    val heightDp: Float,
    val widthDp: Float,
    val bobAmpDp: Float,
    val speed: Float,
    val phase: Float
)

@Composable
private fun WizardingMagicOverlay(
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
        burstDurationSec = 1.05f,
        ambientIntervalMinSec = 6.0f,
        ambientIntervalMaxSec = 10.5f,
        onMajorBurstStart = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    )

    val candles = remember {
        val rng = Random(202612257L)
        List(10) { idx ->
            FloatingCandle(
                x = 0.06f + (idx / 9.5f) * 0.88f + (rng.nextFloat() - 0.5f) * 0.03f,
                baseY = 0.09f + rng.nextFloat() * 0.22f,
                heightDp = 18f + rng.nextFloat() * 14f,
                widthDp = 4.5f + rng.nextFloat() * 2.5f,
                bobAmpDp = 4f + rng.nextFloat() * 5f,
                speed = 0.7f + rng.nextFloat() * 0.55f,
                phase = rng.nextFloat() * (2f * PI.toFloat())
            )
        }
    }
    val stars = remember {
        val rng = Random(19970626L)
        List(22) {
            Triple(rng.nextFloat(), rng.nextFloat() * 0.34f, rng.nextFloat() * (2f * PI.toFloat()))
        }
    }
    val spellArcPath = remember { Path() }
    val flamePath = remember { Path() }

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (size.minDimension <= 1f) return@Canvas
        val t = motionState.simTimeSec
        val burst = motionState.burstProgress
        val warmGold = if (isLightBackground) Color(0xFFB45309) else Color(0xFFF59E0B)
        val paleGold = Color(0xFFFDE68A)

        if (!isLightBackground) {
            stars.forEachIndexed { idx, (sx, sy, phase) ->
                val twinkle = 0.3f + 0.7f * abs(sin(t * (1.2f + (idx % 3) * 0.4f) + phase))
                drawCircle(
                    color = (if (idx % 4 == 0) paleGold else Color(0xFFE0E7FF)).copy(alpha = twinkle * 0.55f),
                    radius = (0.9f + (idx % 2) * 0.55f).dp.toPx(),
                    center = Offset(sx * size.width, sy * size.height)
                )
            }
        }

        candles.forEach { c ->
            val bobY = sin(t * c.speed + c.phase) * c.bobAmpDp.dp.toPx()
            val cx = c.x * size.width
            val topY = c.baseY * size.height + bobY
            val cw = c.widthDp.dp.toPx()
            val ch = c.heightDp.dp.toPx()
            val flicker = 0.80f + 0.20f * sin(t * 9.5f + c.phase * 3.1f)
            val sway = sin(t * 4.2f + c.phase) * 1.4.dp.toPx()

            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFFFBEB).copy(alpha = 0.76f), Color(0xFFE7D8C3).copy(alpha = 0.52f)),
                    startY = topY,
                    endY = topY + ch
                ),
                topLeft = Offset(cx - cw * 0.5f, topY),
                size = Size(cw, ch),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(cw * 0.4f, cw * 0.4f)
            )
            val flameCenter = Offset(cx + sway * 0.5f, topY - 4.dp.toPx())
            val haloR = (14f + 5f * flicker + burst * 6f).dp.toPx()
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        warmGold.copy(alpha = (0.28f * flicker + burst * 0.14f).coerceIn(0f, 0.50f)),
                        Color.Transparent
                    ),
                    center = flameCenter,
                    radius = haloR
                ),
                radius = haloR,
                center = flameCenter
            )
            val fh = (7.5f * flicker).dp.toPx()
            val fw = 2.6.dp.toPx()
            flamePath.reset()
            flamePath.moveTo(cx, topY - 1.dp.toPx())
            flamePath.quadraticTo(cx - fw, topY - fh * 0.55f, cx + sway, topY - fh - 1.dp.toPx())
            flamePath.quadraticTo(cx + fw, topY - fh * 0.55f, cx, topY - 1.dp.toPx())
            flamePath.close()
            drawPath(flamePath, color = warmGold.copy(alpha = 0.88f))
            drawCircle(
                color = Color.White.copy(alpha = 0.94f),
                radius = 1.4.dp.toPx(),
                center = Offset(cx, topY - 3.dp.toPx())
            )
        }

        if (burst > 0.02f) {
            val rng = Random(motionState.burstSeed xor 0x9934L)
            val elapsed = 1f - burst
            val fade = when {
                elapsed < 0.12f -> elapsed / 0.12f
                elapsed > 0.72f -> (1f - elapsed) / 0.28f
                else -> 1f
            }.coerceIn(0f, 1f)
            val leftToRight = rng.nextBoolean()
            val p0 = Offset(if (leftToRight) size.width * 0.06f else size.width * 0.94f, size.height * (0.68f - rng.nextFloat() * 0.18f))
            val p1 = Offset(size.width * (0.35f + rng.nextFloat() * 0.30f), size.height * (0.20f + rng.nextFloat() * 0.22f))
            val p2 = Offset(if (leftToRight) size.width * 0.90f else size.width * 0.10f, size.height * (0.32f + rng.nextFloat() * 0.24f))
            val tipT = (elapsed / 0.55f).coerceIn(0f, 1f)
            val tailT = (tipT - 0.38f).coerceAtLeast(0f)

            fun quadPt(u: Float): Offset {
                val inv = 1f - u
                return Offset(
                    inv * inv * p0.x + 2f * inv * u * p1.x + u * u * p2.x,
                    inv * inv * p0.y + 2f * inv * u * p1.y + u * u * p2.y
                )
            }

            spellArcPath.reset()
            val steps = 16
            for (i in 0..steps) {
                val u = tailT + (tipT - tailT) * (i / steps.toFloat())
                val pt = quadPt(u)
                if (i == 0) spellArcPath.moveTo(pt.x, pt.y) else spellArcPath.lineTo(pt.x, pt.y)
            }
            drawPath(
                path = spellArcPath,
                color = warmGold.copy(alpha = 0.42f * fade),
                style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
            )
            drawPath(
                path = spellArcPath,
                color = paleGold.copy(alpha = 0.85f * fade),
                style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
            )
            drawPath(
                path = spellArcPath,
                color = Color.White.copy(alpha = 0.95f * fade),
                style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
            )
            val tip = quadPt(tipT)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = fade), paleGold.copy(alpha = 0.72f * fade), Color.Transparent),
                    center = tip,
                    radius = 24.dp.toPx()
                ),
                radius = 24.dp.toPx(),
                center = tip
            )
            if (elapsed > 0.35f) {
                val rp = ((elapsed - 0.35f) / 0.65f).coerceIn(0f, 1f)
                drawCircle(
                    color = paleGold.copy(alpha = (1f - rp) * 0.42f),
                    radius = (18f + rp * 82f).dp.toPx(),
                    center = tip,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
            for (s in 0 until 8) {
                val su = (tipT - s * 0.045f).coerceIn(0f, 1f)
                val sp = quadPt(su)
                val jx = (rng.nextFloat() - 0.5f) * 26.dp.toPx() * (1f - su * 0.3f)
                val jy = (rng.nextFloat() - 0.5f) * 26.dp.toPx() + elapsed * 14.dp.toPx()
                drawCircle(
                    color = paleGold.copy(alpha = (0.78f - s * 0.08f).coerceAtLeast(0.1f) * fade),
                    radius = (2.1f - s * 0.16f).coerceAtLeast(0.8f).dp.toPx(),
                    center = Offset(sp.x + jx, sp.y + jy)
                )
            }
        }
    }
}
