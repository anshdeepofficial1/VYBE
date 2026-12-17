/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.service.player

import java.security.MessageDigest

/**
 * Cache keys must identify the resolved file, not only the catalogue song.
 * One YouTube media id can resolve to Qobuz FLAC, JioSaavn AAC, or YouTube Opus. Reusing one key
 * for those files allows cached byte ranges from different containers to be joined together.
 */
internal object StreamingCacheKey {
    fun forResolvedFormat(
        trackId: String,
        provider: String,
        codec: String,
        bitrate: Int,
        sampleRate: Int,
        bitDepth: Int
    ): String = digestKey(
        "$trackId|${provider.lowercase()}|${codec.lowercase()}|$bitrate|$sampleRate|$bitDepth"
    )

    fun forResolvedUrl(trackId: String, resolvedUrl: String): String {
        return digestKey("$trackId|$resolvedUrl")
    }

    private fun digestKey(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { byte -> "%02x".format(byte) }
        return "streaming_v2_$digest"
    }
}
