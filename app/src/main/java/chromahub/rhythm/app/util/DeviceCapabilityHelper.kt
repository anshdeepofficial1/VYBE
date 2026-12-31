/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build

enum class LiteModeTier {
    /** Low-RAM or older hardware where Lite Mode is required for smooth playback and scrolling. */
    ESSENTIAL,
    /** Mid-range hardware where Lite Mode is recommended for smoother frames and better battery life. */
    RECOMMENDED,
    /** Flagship hardware capable of full visual effects, though Lite Mode remains available. */
    OPTIONAL
}

data class DeviceLiteAssessment(
    val tier: LiteModeTier,
    val totalRamGb: Double,
    val cpuCores: Int,
    val sdkInt: Int,
    val isLowRamDevice: Boolean
) {
    val requiresLiteMode: Boolean get() = tier == LiteModeTier.ESSENTIAL
    val recommendsLiteMode: Boolean get() = tier != LiteModeTier.OPTIONAL

    val badgeLabel: String
        get() = when (tier) {
            LiteModeTier.ESSENTIAL -> "Essential for your device"
            LiteModeTier.RECOMMENDED -> "Recommended for smoothness"
            LiteModeTier.OPTIONAL -> "Optional on your device"
        }

    val headline: String
        get() = when (tier) {
            LiteModeTier.ESSENTIAL -> "Lite Mode is strongly recommended"
            LiteModeTier.RECOMMENDED -> "Keep Lite Mode on for smooth scrolling"
            LiteModeTier.OPTIONAL -> "Your phone can run full visuals"
        }

    val explanation: String
        get() = when (tier) {
            LiteModeTier.ESSENTIAL ->
                "Detected %.1f GB RAM and %d CPU cores. Lite Mode trims heavy blurs, marquee, and particle overlays so VYBE stays smooth and responsive without stutter."
                    .format(totalRamGb, cpuCores)
            LiteModeTier.RECOMMENDED ->
                "Detected %.1f GB RAM and %d CPU cores. Lite Mode is turned on by default to keep scrolling silky smooth and reduce battery drain. You can toggle it anytime in Settings."
                    .format(totalRamGb, cpuCores)
            LiteModeTier.OPTIONAL ->
                "Detected %.1f GB RAM and %d CPU cores. Your device handles full visual effects easily — Lite Mode stays on by default for extra smoothness, or turn it off anytime."
                    .format(totalRamGb, cpuCores)
        }
}

object DeviceCapabilityHelper {

    fun classify(
        totalRamBytes: Long,
        cpuCores: Int,
        sdkInt: Int,
        isLowRamDevice: Boolean
    ): DeviceLiteAssessment {
        val ramGb = (totalRamBytes.coerceAtLeast(0L).toDouble() / (1024.0 * 1024.0 * 1024.0))
        val safeCores = cpuCores.coerceAtLeast(1)
        val tier = when {
            isLowRamDevice || (ramGb > 0.0 && ramGb <= 4.2) || safeCores <= 4 || sdkInt <= 28 ->
                LiteModeTier.ESSENTIAL
            (ramGb > 0.0 && ramGb <= 6.5) || safeCores <= 6 ->
                LiteModeTier.RECOMMENDED
            else ->
                LiteModeTier.OPTIONAL
        }
        return DeviceLiteAssessment(
            tier = tier,
            totalRamGb = if (ramGb > 0.0) ramGb else 4.0,
            cpuCores = safeCores,
            sdkInt = sdkInt,
            isLowRamDevice = isLowRamDevice
        )
    }

    fun assess(context: Context): DeviceLiteAssessment {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val totalMem = memInfo.totalMem
            val isLowRam = am?.isLowRamDevice == true
            val cores = Runtime.getRuntime().availableProcessors()
            classify(
                totalRamBytes = totalMem,
                cpuCores = cores,
                sdkInt = Build.VERSION.SDK_INT,
                isLowRamDevice = isLowRam
            )
        } catch (_: Exception) {
            classify(
                totalRamBytes = 4L * 1024L * 1024L * 1024L,
                cpuCores = 4,
                sdkInt = Build.VERSION.SDK_INT,
                isLowRamDevice = false
            )
        }
    }
}
