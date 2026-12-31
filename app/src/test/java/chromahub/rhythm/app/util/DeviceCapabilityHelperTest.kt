/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCapabilityHelperTest {

    private val gib = 1024L * 1024L * 1024L

    @Test
    fun `low ram or 4GB device is classified as ESSENTIAL`() {
        val lowRam = DeviceCapabilityHelper.classify(
            totalRamBytes = 8L * gib,
            cpuCores = 8,
            sdkInt = 34,
            isLowRamDevice = true
        )
        assertEquals(LiteModeTier.ESSENTIAL, lowRam.tier)
        assertTrue(lowRam.requiresLiteMode)

        val fourGb = DeviceCapabilityHelper.classify(
            totalRamBytes = 4L * gib,
            cpuCores = 8,
            sdkInt = 33,
            isLowRamDevice = false
        )
        assertEquals(LiteModeTier.ESSENTIAL, fourGb.tier)
        assertTrue(fourGb.requiresLiteMode)

        val quadCore = DeviceCapabilityHelper.classify(
            totalRamBytes = 8L * gib,
            cpuCores = 4,
            sdkInt = 33,
            isLowRamDevice = false
        )
        assertEquals(LiteModeTier.ESSENTIAL, quadCore.tier)
    }

    @Test
    fun `mid range 6GB device is classified as RECOMMENDED`() {
        val assessment = DeviceCapabilityHelper.classify(
            totalRamBytes = 6L * gib,
            cpuCores = 8,
            sdkInt = 34,
            isLowRamDevice = false
        )
        assertEquals(LiteModeTier.RECOMMENDED, assessment.tier)
        assertFalse(assessment.requiresLiteMode)
        assertTrue(assessment.recommendsLiteMode)
    }

    @Test
    fun `flagship 12GB octa core device is classified as OPTIONAL`() {
        val assessment = DeviceCapabilityHelper.classify(
            totalRamBytes = 12L * gib,
            cpuCores = 8,
            sdkInt = 35,
            isLowRamDevice = false
        )
        assertEquals(LiteModeTier.OPTIONAL, assessment.tier)
        assertFalse(assessment.requiresLiteMode)
        assertFalse(assessment.recommendsLiteMode)
    }
}
