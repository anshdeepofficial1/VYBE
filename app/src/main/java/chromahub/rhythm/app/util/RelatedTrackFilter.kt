/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import java.util.Locale

/**
 * Normalizes track titles so related-song mixes and Up Next queues avoid repeating
 * alternate uploads, slowed/reverb edits, lyric videos, or remixes of the same song.
 */
object RelatedTrackFilter {
    private val PAREN_BRACKET_BLOCK = Regex("\\([^)]*\\)|\\[[^]]*]")
    private val FEAT_TAIL = Regex("(?i)\\s+(?:feat\\.?|ft\\.?|featuring)\\s+.*$")
    private val PIPE_OR_FROM_TAIL = Regex("(?i)\\s*(?:\\||-\\s*from\\s+[\"“”']?[^-]*).*$")
    private val DASH_NOISE_TAIL = Regex(
        "(?i)\\s+-\\s*(?:official\\b|lyric\\b|lyrics\\b|audio\\b|video\\b|music\\s+video\\b|" +
            "visualizer\\b|slowed\\b|super\\s+slowed\\b|ultra\\s+slowed\\b|reverb\\b|sped\\s*up\\b|" +
            "speed\\s*up\\b|nightcore\\b|8d\\b|lofi\\b|lo-fi\\b|remix\\b|rework\\b|extended\\b|" +
            "radio\\s+edit\\b|edit\\b|acoustic\\b|live\\b|instrumental\\b|karaoke\\b|unplugged\\b|" +
            "remaster(?:ed)?\\b|explicit\\b|clean\\b|full\\s+song\\b|full\\s+video\\b|demo\\b|bonus\\b).*$"
    )
    private val TRAILING_EDITION_WORDS = Regex(
        "(?i)\\s+(?:super\\s+slowed|ultra\\s+slowed|slowed\\s+reverb|slowed|reverb|" +
            "sped\\s+up|speed\\s+up|nightcore|8d\\s+audio|8d|lofi|lo\\s+fi|remix|rework|" +
            "instrumental|karaoke|acoustic|unplugged|live|official\\s+music\\s+video|" +
            "official\\s+video|official\\s+audio|lyric\\s+video|lyrics|visualizer|" +
            "full\\s+song|full\\s+video|audio|video|hd|hq|4k|explicit|clean|version)$"
    )
    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")
    private val MULTI_SPACE = Regex("\\s+")

    fun normalizeBaseTitle(rawTitle: String?): String {
        if (rawTitle.isNullOrBlank()) return ""
        var cleaned = rawTitle
            .replace(PAREN_BRACKET_BLOCK, " ")
            .replace(PIPE_OR_FROM_TAIL, " ")
            .replace(DASH_NOISE_TAIL, " ")
            .replace(FEAT_TAIL, " ")
            .replace(NON_ALNUM, " ")
            .replace(MULTI_SPACE, " ")
            .trim()
            .lowercase(Locale.ROOT)

        // Repeatedly strip trailing edition tags when real title words remain (e.g. "song slowed reverb")
        repeat(3) {
            val next = cleaned.replace(TRAILING_EDITION_WORDS, "").trim()
            if (next.isNotBlank() && next != cleaned) {
                cleaned = next
            }
        }
        return cleaned
    }

    fun isDuplicateTitle(seedTitle: String?, candidateTitle: String?): Boolean {
        val baseSeed = normalizeBaseTitle(seedTitle)
        val baseCand = normalizeBaseTitle(candidateTitle)
        return baseSeed.isNotBlank() && baseCand.isNotBlank() && baseSeed == baseCand
    }

    /**
     * Filters out candidates matching [seedTitle] and collapses duplicate base titles,
     * preserving original order so the highest-ranked related version wins.
     */
    fun <T> filterDistinctRelated(
        seedTitle: String?,
        candidates: Iterable<T>,
        titleSelector: (T) -> String?,
        idSelector: (T) -> String
    ): List<T> {
        val seedKey = normalizeBaseTitle(seedTitle)
        val seenIds = HashSet<String>()
        val seenTitles = HashSet<String>()
        if (seedKey.isNotBlank()) seenTitles.add(seedKey)

        return buildList {
            for (item in candidates) {
                val id = idSelector(item)
                if (!seenIds.add(id)) continue
                val titleKey = normalizeBaseTitle(titleSelector(item))
                if (titleKey.isNotBlank() && !seenTitles.add(titleKey)) continue
                add(item)
            }
        }
    }
}
