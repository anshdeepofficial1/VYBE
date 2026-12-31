/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class NewYearGreetingPolicyTest {

    private val ist = ZoneId.of("Asia/Kolkata")

    private fun epochOf(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return LocalDateTime.of(year, month, day, hour, minute, 0)
            .atZone(ist)
            .toInstant()
            .toEpochMilli()
    }

    @Test
    fun `before midnight computes positive delay and does not send early`() {
        val now = epochOf(2026, 12, 31, 20, 30)
        val delay = NewYearGreetingPolicy.delayUntilTargetMs(now, ist)
        assertNotNull(delay)
        assertEquals(3L * 3600L * 1000L + 30L * 60L * 1000L, delay)
        assertFalse(NewYearGreetingPolicy.shouldSendNow(now, alreadySent = false, zoneId = ist))
    }

    @Test
    fun `at midnight on Jan 1 2027 sends once when unsent`() {
        val midnight = epochOf(2027, 1, 1, 0, 0)
        assertNull(NewYearGreetingPolicy.delayUntilTargetMs(midnight, ist))
        assertTrue(NewYearGreetingPolicy.shouldSendNow(midnight, alreadySent = false, zoneId = ist))
        assertFalse(NewYearGreetingPolicy.shouldSendNow(midnight, alreadySent = true, zoneId = ist))
    }

    @Test
    fun `after Jan 1 2027 does not send greeting`() {
        val jan2 = epochOf(2027, 1, 2, 0, 1)
        assertNull(NewYearGreetingPolicy.delayUntilTargetMs(jan2, ist))
        assertFalse(NewYearGreetingPolicy.shouldSendNow(jan2, alreadySent = false, zoneId = ist))
    }
}
