/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.service.player

/**
 * Holds a deferred start position for a track whose media URI resolves asynchronously inside
 * Media3/ExoPlayer. Seeking blindly with a fixed UI delay fires before the stream URL finishes
 * resolving or before [androidx.media3.common.Player.STATE_READY], leaving playback at 0:00.
 */
object PlaybackStartSeekStore {
    private const val DEFAULT_TTL_MS = 25_000L

    private data class PendingSeek(
        val mediaId: String,
        val positionMs: Long,
        val createdAtMs: Long
    )

    private val lock = Any()

    @Volatile
    private var pending: PendingSeek? = null

    fun set(
        mediaId: String,
        positionMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ) {
        synchronized(lock) {
            pending = if (mediaId.isBlank() || positionMs <= 0L) {
                null
            } else {
                PendingSeek(mediaId, positionMs, nowMs)
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            pending = null
        }
    }

    fun clearIfNot(mediaId: String?) {
        synchronized(lock) {
            val current = pending ?: return
            if (mediaId.isNullOrBlank() || current.mediaId != mediaId) {
                pending = null
            }
        }
    }

    fun consumeIfMatches(
        mediaId: String?,
        nowMs: Long = System.currentTimeMillis()
    ): Long? {
        if (mediaId.isNullOrBlank()) return null
        synchronized(lock) {
            val current = pending ?: return null
            if (nowMs - current.createdAtMs > DEFAULT_TTL_MS) {
                pending = null
                return null
            }
            if (current.mediaId != mediaId) {
                return null
            }
            pending = null
            return current.positionMs
        }
    }
}
