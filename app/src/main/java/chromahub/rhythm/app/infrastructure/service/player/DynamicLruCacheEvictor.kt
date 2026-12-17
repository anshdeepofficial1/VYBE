/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.service.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.util.TreeSet

/**
 * An LRU evictor whose limit can be changed while the one process-wide [AudioCacheManager]
 * instance is still open. The beginning of recently streamed files is protected within a small,
 * bounded budget so a nearly complete song does not lose its container header first.
 */
@OptIn(UnstableApi::class)
internal class DynamicLruCacheEvictor(
    @Volatile var maxBytes: Long,
    private val headBytes: Long = 4L * 1024L * 1024L,
    private val headBudgetBytes: Long = 96L * 1024L * 1024L
) : CacheEvictor {
    private val leastRecentlyUsed = TreeSet<CacheSpan>(::compareSpans)
    private val protectedHeads = TreeSet<CacheSpan>(::compareSpans)
    private var protectedSize = 0L
    private var currentSize = 0L

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() = Unit

    @Synchronized
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) evict(cache, length)
    }

    @Synchronized
    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        if (span.position < headBytes && protectedSize + span.length <= headBudgetBytes) {
            protectedHeads.add(span)
            protectedSize += span.length
        } else {
            leastRecentlyUsed.add(span)
        }
        currentSize += span.length
        evict(cache, 0L)
    }

    @Synchronized
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        if (protectedHeads.remove(span)) {
            protectedSize -= span.length
        } else {
            leastRecentlyUsed.remove(span)
        }
        currentSize -= span.length
    }

    @Synchronized
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    @Synchronized
    fun applyNow(cache: Cache) = evict(cache, 0L)

    private fun evict(cache: Cache, requiredSpace: Long) {
        while (currentSize + requiredSpace > maxBytes) {
            val activeKey = AudioCacheManager.activePlaybackKey
            val lruCandidate = leastRecentlyUsed.firstOrNull { it.key != activeKey }
            if (lruCandidate != null) {
                cache.removeSpan(lruCandidate)
                continue
            }
            val oldestProtected = protectedHeads.firstOrNull { it.key != activeKey } ?: return
            if (protectedHeads.remove(oldestProtected)) {
                protectedSize -= oldestProtected.length
                leastRecentlyUsed.add(oldestProtected)
            } else {
                return
            }
        }
    }

    private companion object {
        fun compareSpans(left: CacheSpan, right: CacheSpan): Int {
            val timestampOrder = left.lastTouchTimestamp.compareTo(right.lastTouchTimestamp)
            return if (timestampOrder != 0) timestampOrder else left.compareTo(right)
        }
    }
}
