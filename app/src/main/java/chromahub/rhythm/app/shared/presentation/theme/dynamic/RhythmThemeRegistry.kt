/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.theme.dynamic

import androidx.compose.ui.graphics.Color
import chromahub.rhythm.app.R
import java.time.LocalDate

/**
 * Central registry and date-window resolver for Rhythm Themes packs.
 * Additional seasonal or holiday themes plug into [packs] with zero core engine changes.
 */
object RhythmThemeRegistry {

    const val ID_DOOM = "doom"
    const val ID_GOTHAM = "gotham"
    const val ID_SPIDER_VERSE = "spider_verse"
    const val ID_DUNE = "dune"
    const val ID_PANDORA = "pandora"
    const val ID_GALACTIC = "galactic"
    const val ID_WINTER = "winter"
    const val ID_HOGWARTS = "hogwarts"

    val DOOM = RhythmThemePack(
        id = ID_DOOM,
        titleRes = R.string.rhythm_theme_doom_title,
        priority = 20,
        schedule = RhythmThemeSchedule(
            start = RhythmMonthDay(12, 10),
            end = RhythmMonthDay(12, 22)
        ),
        seedColor = Color(0xFF00C853),
        paletteStyle = "VIBRANT",
        tintStrength = 0.50f,
        defaultBlendMode = RhythmThemeBlendMode.FULL_PALETTE,
        effectType = RhythmThemeEffectType.DOOM_GLITCH,
        isReactiveTakeover = false,
        scheduleLabel = "Dec 10 – Dec 22",
        launchDialogue = null,
        descriptionRes = R.string.rhythm_theme_doom_desc,
        tagLabel = "DOOM",
        secondaryAccentColor = Color(0xFF69F0AE),
        darkSurfaceTint = Color(0xFF080E0B)
    )

    val SPIDER_VERSE = RhythmThemePack(
        id = ID_SPIDER_VERSE,
        titleRes = R.string.rhythm_theme_spiderverse_title,
        priority = 18,
        schedule = RhythmThemeSchedule(
            start = RhythmMonthDay(6, 11),
            end = RhythmMonthDay(6, 25)
        ),
        seedColor = Color(0xFFFF2A6D),
        paletteStyle = "VIBRANT",
        tintStrength = 0.48f,
        defaultBlendMode = RhythmThemeBlendMode.FULL_PALETTE,
        effectType = RhythmThemeEffectType.SPIDER_VERSE_CHROMATIC,
        isReactiveTakeover = false,
        scheduleLabel = "Jun 11 – Jun 25",
        descriptionRes = R.string.rhythm_theme_spiderverse_desc,
        tagLabel = "EARTH-1610",
        secondaryAccentColor = Color(0xFF05D9E8),
        darkSurfaceTint = Color(0xFF0B0D14)
    )

    val GOTHAM = RhythmThemePack(
        id = ID_GOTHAM,
        titleRes = R.string.rhythm_theme_gotham_title,
        priority = 16,
        schedule = RhythmThemeSchedule(
            start = RhythmMonthDay(2, 11),
            end = RhythmMonthDay(2, 25)
        ),
        seedColor = Color(0xFFF5C451),
        paletteStyle = "TONAL_SPOT",
        tintStrength = 0.44f,
        defaultBlendMode = RhythmThemeBlendMode.FULL_PALETTE,
        effectType = RhythmThemeEffectType.GOTHAM_RAIN_AND_SPOTLIGHT,
        isReactiveTakeover = false,
        scheduleLabel = "Feb 11 – Feb 25",
        descriptionRes = R.string.rhythm_theme_gotham_desc,
        tagLabel = "NOIR",
        secondaryAccentColor = Color(0xFF94A3B8),
        darkSurfaceTint = Color(0xFF0B0D11)
    )

    val GALACTIC = RhythmThemePack(
        id = ID_GALACTIC,
        titleRes = R.string.rhythm_theme_galactic_title,
        priority = 15,
        schedule = RhythmThemeSchedule(
            start = RhythmMonthDay(5, 3),
            end = RhythmMonthDay(5, 5)
        ),
        seedColor = Color(0xFF38BDF8),
        paletteStyle = "TONAL_SPOT",
        tintStrength = 0.46f,
        defaultBlendMode = RhythmThemeBlendMode.FULL_PALETTE,
        effectType = RhythmThemeEffectType.GALACTIC_HYPERSPACE,
        isReactiveTakeover = false,
        scheduleLabel = "May 3 – May 5",
        descriptionRes = R.string.rhythm_theme_galactic_desc,
        tagLabel = "SECTOR 04",
        secondaryAccentColor = Color(0xFFEF4444),
        darkSurfaceTint = Color(0xFF050811)
    )

    val WINTER = RhythmThemePack(
        id = ID_WINTER,
        titleRes = R.string.rhythm_theme_winter_title,
        priority = 10,
        schedule = RhythmThemeSchedule(
            start = RhythmMonthDay(12, 23),
            end = RhythmMonthDay(1, 5)
        ),
        sparkleWindow = RhythmThemeSchedule(
            start = RhythmMonthDay(12, 31),
            end = RhythmMonthDay(1, 2)
        ),
        seedColor = Color(0xFF38BDF8),
        paletteStyle = "VIBRANT",
        tintStrength = 0.42f,
        defaultBlendMode = RhythmThemeBlendMode.FULL_PALETTE,
        effectType = RhythmThemeEffectType.WINTER_SNOW_AND_SPARKLE,
        isReactiveTakeover = false,
        scheduleLabel = "Dec 23 – Jan 5",
        launchDialogue = null,
        descriptionRes = R.string.rhythm_theme_winter_desc,
        tagLabel = "WINTER",
        secondaryAccentColor = Color(0xFFFFD54F),
        darkSurfaceTint = null
    )

    val DUNE = RhythmThemePack(
        id = ID_DUNE,
        titleRes = R.string.rhythm_theme_dune_title,
        priority = 9,
        schedule = RhythmThemeSchedule(
            start = RhythmMonthDay(12, 12),
            end = RhythmMonthDay(12, 26)
        ),
        seedColor = Color(0xFFE6B87D),
        paletteStyle = "TONAL_SPOT",
        tintStrength = 0.45f,
        defaultBlendMode = RhythmThemeBlendMode.FULL_PALETTE,
        effectType = RhythmThemeEffectType.DUNE_SPICE_SHIMMER,
        isReactiveTakeover = false,
        scheduleLabel = "Dec 12 – Dec 26",
        descriptionRes = R.string.rhythm_theme_dune_desc,
        tagLabel = "ARRAKIS",
        secondaryAccentColor = Color(0xFFD97736),
        darkSurfaceTint = Color(0xFF100C08)
    )

    val PANDORA = RhythmThemePack(
        id = ID_PANDORA,
        titleRes = R.string.rhythm_theme_pandora_title,
        priority = 8,
        schedule = RhythmThemeSchedule(
            start = RhythmMonthDay(12, 19),
            end = RhythmMonthDay(12, 22)
        ),
        seedColor = Color(0xFF00F5D4),
        paletteStyle = "VIBRANT",
        tintStrength = 0.46f,
        defaultBlendMode = RhythmThemeBlendMode.FULL_PALETTE,
        effectType = RhythmThemeEffectType.PANDORA_BIOLUMINESCENCE,
        isReactiveTakeover = false,
        scheduleLabel = "Dec 19 – Dec 22",
        descriptionRes = R.string.rhythm_theme_pandora_desc,
        tagLabel = "EYWA",
        secondaryAccentColor = Color(0xFFA855F7),
        darkSurfaceTint = Color(0xFF050D14)
    )

    val HOGWARTS = RhythmThemePack(
        id = ID_HOGWARTS,
        titleRes = R.string.rhythm_theme_hogwarts_title,
        priority = 9,
        schedule = RhythmThemeSchedule(
            start = RhythmMonthDay(12, 25),
            end = RhythmMonthDay(2, 7)
        ),
        seedColor = Color(0xFFF59E0B),
        paletteStyle = "TONAL_SPOT",
        tintStrength = 0.44f,
        defaultBlendMode = RhythmThemeBlendMode.FULL_PALETTE,
        effectType = RhythmThemeEffectType.WIZARDING_MAGIC,
        isReactiveTakeover = false,
        scheduleLabel = "Dec 25 – Feb 7",
        descriptionRes = R.string.rhythm_theme_hogwarts_desc,
        tagLabel = "WIZARDING",
        secondaryAccentColor = Color(0xFF60A5FA),
        darkSurfaceTint = Color(0xFF070B18)
    )

    val packs: List<RhythmThemePack> = listOf(
        DOOM,
        GOTHAM,
        SPIDER_VERSE,
        DUNE,
        PANDORA,
        GALACTIC,
        HOGWARTS,
        WINTER
    )

    fun findById(id: String?): RhythmThemePack? {
        if (id.isNullOrBlank()) return null
        return packs.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }

    /**
     * Resolves which pack (if any) is active for [today] under the configured [mode].
     */
    fun resolvePack(
        today: LocalDate,
        mode: RhythmThemeSelectionMode,
        manualPackId: String?
    ): RhythmThemePack? {
        return when (mode) {
            RhythmThemeSelectionMode.OFF -> null
            RhythmThemeSelectionMode.MANUAL -> findById(manualPackId) ?: packs.firstOrNull()
            RhythmThemeSelectionMode.AUTO -> {
                packs
                    .filter { it.schedule.matches(today) }
                    .maxByOrNull { it.priority }
            }
        }
    }

    /**
     * Resolves the complete active theme state including blend style, takeover activity, and overlay flags.
     */
    fun resolveActiveState(
        today: LocalDate = LocalDate.now(),
        mode: RhythmThemeSelectionMode,
        manualPackId: String?,
        blendMode: RhythmThemeBlendMode,
        effectsEnabled: Boolean,
        isReactiveTakeoverActive: Boolean = false
    ): ActiveRhythmTheme? {
        val pack = resolvePack(today = today, mode = mode, manualPackId = manualPackId) ?: return null
        val takeoverActive = if (pack.isReactiveTakeover) isReactiveTakeoverActive else true
        return ActiveRhythmTheme(
            pack = pack,
            blendMode = blendMode,
            effectsEnabled = effectsEnabled,
            isTakeoverActive = takeoverActive,
            isNewYearSparkleActive = pack.sparkleWindow?.matches(today) == true
        )
    }

    /**
     * Returns the next upcoming scheduled pack on or after [today] for status display.
     */
    fun findNextUpcomingPack(today: LocalDate): RhythmThemePack? {
        if (packs.isEmpty()) return null
        return packs.minByOrNull { pack ->
            daysUntilStart(today, pack.schedule.start)
        }
    }

    private fun daysUntilStart(today: LocalDate, start: RhythmMonthDay): Int {
        val thisYearTarget = safeDate(today.year, start.month, start.day)
        val candidate = if (!thisYearTarget.isBefore(today)) {
            thisYearTarget
        } else {
            safeDate(today.year + 1, start.month, start.day)
        }
        return java.time.temporal.ChronoUnit.DAYS.between(today, candidate).toInt().coerceAtLeast(0)
    }

    private fun safeDate(year: Int, month: Int, day: Int): LocalDate {
        val maxDay = java.time.YearMonth.of(year, month).lengthOfMonth()
        return LocalDate.of(year, month, day.coerceAtMost(maxDay))
    }
}
