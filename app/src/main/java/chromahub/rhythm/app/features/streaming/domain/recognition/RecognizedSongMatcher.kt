/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.domain.recognition

import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import java.util.Locale

/**
 * Scores and selects the closest catalog match for a recognized track instead of blindly picking
 * the top search result.
 */
object RecognizedSongMatcher {
    fun selectBestMatch(
        results: List<StreamingSong>,
        recognizedTitle: String,
        recognizedArtist: String
    ): StreamingSong? {
        if (results.isEmpty()) return null
        val wantedTitle = normalize(recognizedTitle)
        val wantedArtist = normalize(recognizedArtist)

        return results.maxByOrNull { candidate ->
            val titleScore = overlapScore(wantedTitle, normalize(candidate.title))
            val artistScore = overlapScore(wantedArtist, normalize(candidate.artist))
            titleScore * 2 + artistScore
        }
    }

    private fun overlapScore(wanted: String, candidate: String): Int {
        if (wanted.isBlank() || candidate.isBlank()) return 0
        if (wanted == candidate) return 100
        if (candidate.contains(wanted) || wanted.contains(candidate)) return 72
        val wantedTokens = wanted.split(' ').filter { it.length > 1 }.toSet()
        val candidateTokens = candidate.split(' ').filter { it.length > 1 }.toSet()
        if (wantedTokens.isEmpty()) return 0
        return (wantedTokens.intersect(candidateTokens).size * 60) / wantedTokens.size
    }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace("&", " and ")
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
}
