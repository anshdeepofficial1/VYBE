/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class StatsTimeRangeTest {

    private val zoneId: ZoneId = ZoneId.of("UTC")
    private val nowMillis = 1_743_120_000_000L

    @Test
    fun today_resolvesStartOfCurrentDay() {
        val (start, end) = StatsTimeRange.TODAY.resolveBounds(nowMillis, zoneId)

        assertEquals(1_743_120_000_000L, start)
        assertEquals(nowMillis, end)
    }

    @Test
    fun week_resolvesSevenDayWindowStart() {
        val (start, end) = StatsTimeRange.WEEK.resolveBounds(nowMillis, zoneId)

        assertEquals(1_742_601_600_000L, start)
        assertEquals(nowMillis, end)
    }

    @Test
    fun month_resolvesThirtyDayWindowStart() {
        val (start, end) = StatsTimeRange.MONTH.resolveBounds(nowMillis, zoneId)

        assertEquals(1_740_614_400_000L, start)
        assertEquals(nowMillis, end)
    }

    @Test
    fun allTime_hasNoStartBound() {
        val (start, end) = StatsTimeRange.ALL_TIME.resolveBounds(nowMillis, zoneId)

        assertNull(start)
        assertEquals(nowMillis, end)
    }

    @Test
    fun boundedRanges_neverExceedNow() {
        StatsTimeRange.entries
            .filter { it != StatsTimeRange.ALL_TIME }
            .forEach { range ->
                val (start, end) = range.resolveBounds(nowMillis, zoneId)
                assertTrue(start != null)
                assertTrue(start!! <= end)
                assertEquals(nowMillis, end)
            }
    }

    @Test
    fun yearRecapPolicy_staysHiddenUntilLateDecember2027() {
        val dec28_2026 = java.time.LocalDate.of(2026, 12, 28).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val jan01_2027 = java.time.LocalDate.of(2027, 1, 1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val dec15_2027 = java.time.LocalDate.of(2027, 12, 15).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val dec25_2027 = java.time.LocalDate.of(2027, 12, 25).atStartOfDay(zoneId).toInstant().toEpochMilli()

        org.junit.Assert.assertFalse(YearRecapPolicy.isActive(dec28_2026, zoneId))
        org.junit.Assert.assertFalse(YearRecapPolicy.isActive(jan01_2027, zoneId))
        org.junit.Assert.assertFalse(YearRecapPolicy.isActive(dec15_2027, zoneId))
        org.junit.Assert.assertTrue(YearRecapPolicy.isActive(dec25_2027, zoneId))
    }
}
