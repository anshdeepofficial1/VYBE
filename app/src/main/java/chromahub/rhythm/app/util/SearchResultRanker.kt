/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import java.util.Locale

/**
 * Pure query cleanup and relevance ranking helper for music search results.
 * Ensures the exact song or artist typed by the user floats to the top even when
 * merging results across multiple providers (YouTube Music + JioSaavn).
 */
object SearchResultRanker {

    private val NOISE_SUFFIX_REGEX = Regex(
        """\b(official\s*(music\s*)?video|full\s*(song|audio|video)|lyric(s|al)?\s*video|hd|4k|audio\s*only)\b""",
        RegexOption.IGNORE_CASE
    )

    private val PUNCT_REGEX = Regex("""[^\p{L}\p{N}\s]""")
    private val SPACE_REGEX = Regex("""\s+""")

    fun normalize(text: String): String {
        return text.trim()
            .lowercase(Locale.ROOT)
            .replace(PUNCT_REGEX, " ")
            .replace(SPACE_REGEX, " ")
            .trim()
    }

    fun cleanQuery(raw: String): String {
        val stripped = raw.replace(NOISE_SUFFIX_REGEX, " ")
        return stripped.replace(SPACE_REGEX, " ").trim().ifBlank { raw.trim() }
    }

    fun <T> rankSongs(
        rawQuery: String,
        candidates: List<T>,
        titleSelector: (T) -> String,
        artistSelector: (T) -> String
    ): List<T> {
        val normQuery = normalize(cleanQuery(rawQuery))
        if (normQuery.isEmpty() || candidates.size <= 1) return candidates
        val tokens = normQuery.split(" ").filter { it.length >= 2 }.ifEmpty { listOf(normQuery) }

        return candidates.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<T>> { indexed ->
                    scoreSong(
                        normQuery = normQuery,
                        tokens = tokens,
                        title = normalize(titleSelector(indexed.value)),
                        artist = normalize(artistSelector(indexed.value))
                    )
                }.thenBy { it.index }
            )
            .map { it.value }
    }

    private fun scoreSong(
        normQuery: String,
        tokens: List<String>,
        title: String,
        artist: String
    ): Int {
        val combined = "$title $artist".trim()
        var score = 0
        when {
            title == normQuery -> score += 100
            "$title $artist" == normQuery || "$artist $title" == normQuery -> score += 95
            title.startsWith(normQuery) -> score += 70
            title.contains(normQuery) -> score += 50
            artist == normQuery -> score += 45
            artist.contains(normQuery) -> score += 30
            combined.contains(normQuery) -> score += 25
        }
        val matchedTitleTokens = tokens.count { title.contains(it) }
        val matchedAllTokens = tokens.count { combined.contains(it) }
        score += matchedTitleTokens * 12
        score += matchedAllTokens * 8
        if (matchedAllTokens == tokens.size) {
            score += 24
        }
        return score
    }
}
