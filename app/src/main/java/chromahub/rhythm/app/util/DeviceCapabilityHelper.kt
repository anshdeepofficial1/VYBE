/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs

enum class LiteModeTier {
    /** Low-RAM, low-storage, or older hardware where Lite Mode is required for smooth playback and scrolling. */
    ESSENTIAL,
    /** Mid-range hardware (e.g., 6 GB RAM or moderate free space) where Lite Mode is recommended. */
    RECOMMENDED,
    /** Capable hardware (e.g., 8 GB+ RAM & 128/256 GB+ storage) that runs full visuals smoothly with Lite Mode OFF. */
    OPTIONAL
}

data class DeviceLiteAssessment(
    val tier: LiteModeTier,
    val totalRamGb: Double,
    val cpuCores: Int,
    val sdkInt: Int,
    val isLowRamDevice: Boolean,
    val totalStorageGb: Double = 0.0,
    val availableStorageGb: Double = 0.0
) {
    val requiresLiteMode: Boolean get() = tier == LiteModeTier.ESSENTIAL
    val recommendsLiteMode: Boolean get() = tier != LiteModeTier.OPTIONAL
    /** Only turn Lite Mode ON automatically for low-RAM, low-storage, or older devices. */
    val defaultLiteModeEnabled: Boolean get() = tier != LiteModeTier.OPTIONAL

    val badgeLabel: String
        get() = when (tier) {
            LiteModeTier.ESSENTIAL -> "Essential for your device"
            LiteModeTier.RECOMMENDED -> "Recommended for smoothness"
            LiteModeTier.OPTIONAL -> "Optional on your device"
        }

    val headline: String
        get() = when (tier) {
            LiteModeTier.ESSENTIAL -> "Lite Mode is turned on for smooth performance"
            LiteModeTier.RECOMMENDED -> "Lite Mode is recommended for your hardware"
            LiteModeTier.OPTIONAL -> "Your phone can run full visuals"
        }

    val explanation: String
        get() {
            val storagePart = if (totalStorageGb > 0.0) {
                ", %.0f GB storage (%.1f GB free)".format(totalStorageGb, availableStorageGb)
            } else {
                ""
            }
            return when (tier) {
                LiteModeTier.ESSENTIAL ->
                    "Detected %.1f GB RAM%s and %d CPU cores. Lite Mode is turned on automatically to reduce heavy blurs, marquee, and particle overlays so VYBE stays smooth."
                        .format(totalRamGb, storagePart, cpuCores)
                LiteModeTier.RECOMMENDED ->
                    "Detected %.1f GB RAM%s and %d CPU cores. Lite Mode is turned on by default for smoother scrolling and lower battery drain. You can toggle it off anytime in Settings."
                        .format(totalRamGb, storagePart, cpuCores)
                LiteModeTier.OPTIONAL ->
                    "Detected %.1f GB RAM%s and %d CPU cores. Your device handles full visual effects easily, so Lite Mode stays off by default. You can turn it on anytime in Settings."
                        .format(totalRamGb, storagePart, cpuCores)
            }
        }
}

object DeviceCapabilityHelper {
    private const val GIB = 1024.0 * 1024.0 * 1024.0

    fun classify(
        totalRamBytes: Long,
        cpuCores: Int,
        sdkInt: Int,
        isLowRamDevice: Boolean,
        totalStorageBytes: Long = 0L,
        availableStorageBytes: Long = 0L
    ): DeviceLiteAssessment {
        val ramGb = totalRamBytes.coerceAtLeast(0L).toDouble() / GIB
        val totalStorageGb = totalStorageBytes.coerceAtLeast(0L).toDouble() / GIB
        val availableStorageGb = availableStorageBytes.coerceAtLeast(0L).toDouble() / GIB
        val safeCores = cpuCores.coerceAtLeast(1)

        // Usable data partition on a 64 GB phone is ~48-56 GiB; 128 GB is ~105-116 GiB.
        val isLowTotalStorage = totalStorageGb > 0.0 && totalStorageGb <= 68.0
        val isCriticallyLowFreeStorage = availableStorageGb > 0.0 && availableStorageGb < 6.0
        val isModerateFreeStorage = availableStorageGb > 0.0 && availableStorageGb < 12.0

        val tier = when {
            isLowRamDevice ||
                (ramGb > 0.0 && ramGb <= 4.2) ||
                safeCores <= 4 ||
                sdkInt <= 28 ||
                isLowTotalStorage ||
                isCriticallyLowFreeStorage ->
                LiteModeTier.ESSENTIAL
            (ramGb > 0.0 && ramGb <= 6.5) ||
                safeCores <= 6 ||
                isModerateFreeStorage ->
                LiteModeTier.RECOMMENDED
            else ->
                LiteModeTier.OPTIONAL
        }
        return DeviceLiteAssessment(
            tier = tier,
            totalRamGb = if (ramGb > 0.0) ramGb else 4.0,
            cpuCores = safeCores,
            sdkInt = sdkInt,
            isLowRamDevice = isLowRamDevice,
            totalStorageGb = totalStorageGb,
            availableStorageGb = availableStorageGb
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
            val (totalStorage, availStorage) = runCatching {
                val stat = StatFs(Environment.getDataDirectory().path)
                stat.totalBytes to stat.availableBytes
            }.getOrDefault(0L to 0L)
            classify(
                totalRamBytes = totalMem,
                cpuCores = cores,
                sdkInt = Build.VERSION.SDK_INT,
                isLowRamDevice = isLowRam,
                totalStorageBytes = totalStorage,
                availableStorageBytes = availStorage
            )
        } catch (_: Exception) {
            classify(
                totalRamBytes = 4L * 1024L * 1024L * 1024L,
                cpuCores = 4,
                sdkInt = Build.VERSION.SDK_INT,
                isLowRamDevice = false,
                totalStorageBytes = 0L,
                availableStorageBytes = 0L
            )
        }
    }
}
