/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.service.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.SimpleCache
import chromahub.rhythm.app.shared.data.model.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Standard singleton cache manager for Media3 ExoPlayer caching.
 * Caches streamed music tracks locally to reduce latency, save bandwidth, and prevent buffering.
 */
@OptIn(UnstableApi::class)
object AudioCacheManager {
    private var simpleCache: SimpleCache? = null
    private var evictor: DynamicLruCacheEvictor? = null

    private val keyToTrackId = ConcurrentHashMap<String, String>()
    private val registeredCacheKeys = ConcurrentHashMap.newKeySet<String>()
    private val _cacheVersion = MutableStateFlow(0)
    val cacheVersion: StateFlow<Int> = _cacheVersion.asStateFlow()

    data class CachedAudioMatch(
        val cacheKey: String,
        val profile: String
    )

    fun notifyCacheChanged() {
        _cacheVersion.value = _cacheVersion.value + 1
    }

    @Synchronized
    fun getCache(context: Context): SimpleCache {
        if (simpleCache == null) {
            val cacheDir = File(context.cacheDir, "audio_cache")
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val maxCacheSize = AppSettings.getInstance(context).maxCacheSize.value
                .coerceIn(MIN_CACHE_BYTES, MAX_CACHE_BYTES)
            val dynamicEvictor = DynamicLruCacheEvictor(maxCacheSize)
            val databaseProvider = StandaloneDatabaseProvider(context)
            simpleCache = try {
                SimpleCache(cacheDir, dynamicEvictor, databaseProvider)
            } catch (e: Exception) {
                android.util.Log.w("AudioCacheManager", "Recovering corrupted audio cache directory", e)
                runCatching { cacheDir.deleteRecursively() }
                cacheDir.mkdirs()
                SimpleCache(cacheDir, dynamicEvictor, databaseProvider)
            }
            evictor = dynamicEvictor
        }
        return simpleCache!!
    }

    /** Applies the setting immediately without closing the cache currently used by ExoPlayer. */
    @Synchronized
    fun updateMaxCacheSize(context: Context, bytes: Long) {
        val cache = getCache(context)
        evictor?.apply {
            maxBytes = bytes.coerceIn(MIN_CACHE_BYTES, MAX_CACHE_BYTES)
            applyNow(cache)
        }
    }

    /**
     * Remembers which source/quality cache entry belongs to a logical song. This mapping contains
     * no signed URL or authentication data and survives process restarts.
     */
    data class CachedFormatMeta(
        val provider: String,
        val codec: String,
        val bitrate: Int,
        val sampleRate: Int,
        val bitDepth: Int,
        val isLossless: Boolean,
        val checkedAtMs: Long
    )

    fun rememberResolvedKey(context: Context, trackId: String, profile: String, cacheKey: String) {
        keyToTrackId[cacheKey] = trackId
        context.getSharedPreferences(CACHE_INDEX_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(indexKey(trackId, profile), cacheKey)
            .apply()
        ensureCacheListenerRegistered(context, cacheKey)
        notifyCacheChanged()
    }

    private fun ensureCacheListenerRegistered(context: Context, cacheKey: String) {
        if (!registeredCacheKeys.add(cacheKey)) return
        runCatching {
            val cache = getCache(context)
            cache.addListener(
                cacheKey,
                object : androidx.media3.datasource.cache.Cache.Listener {
                    override fun onSpanAdded(
                        cache: androidx.media3.datasource.cache.Cache,
                        span: androidx.media3.datasource.cache.CacheSpan
                    ) {
                        val length = ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey))
                        if (length != C.LENGTH_UNSET.toLong() && length > 0L && cache.isCached(cacheKey, 0L, length)) {
                            notifyCacheChanged()
                        }
                    }

                    override fun onSpanRemoved(
                        cache: androidx.media3.datasource.cache.Cache,
                        span: androidx.media3.datasource.cache.CacheSpan
                    ) {
                        notifyCacheChanged()
                    }

                    override fun onSpanTouched(
                        cache: androidx.media3.datasource.cache.Cache,
                        oldSpan: androidx.media3.datasource.cache.CacheSpan,
                        newSpan: androidx.media3.datasource.cache.CacheSpan
                    ) = Unit
                }
            )
        }
    }

    fun rememberResolvedFormat(
        context: Context,
        trackId: String,
        profile: String,
        provider: String,
        codec: String,
        bitrate: Int,
        sampleRate: Int,
        bitDepth: Int,
        isLossless: Boolean,
        checkedAtMs: Long = System.currentTimeMillis()
    ) {
        val json = org.json.JSONObject().apply {
            put("provider", provider)
            put("codec", codec)
            put("bitrate", bitrate)
            put("sampleRate", sampleRate)
            put("bitDepth", bitDepth)
            put("isLossless", isLossless)
            put("checkedAtMs", checkedAtMs)
        }.toString()
        context.getSharedPreferences(CACHE_INDEX_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(indexFormatKey(trackId, profile), json)
            .apply()
    }

    fun getCachedFormat(context: Context, trackId: String, profile: String): CachedFormatMeta? {
        val raw = context.getSharedPreferences(CACHE_INDEX_PREFS, Context.MODE_PRIVATE)
            .getString(indexFormatKey(trackId, profile), null)
            ?: return null
        return runCatching {
            val obj = org.json.JSONObject(raw)
            CachedFormatMeta(
                provider = obj.optString("provider", "VYBE Cloud"),
                codec = obj.optString("codec", "AAC"),
                bitrate = obj.optInt("bitrate", 0),
                sampleRate = obj.optInt("sampleRate", 44_100),
                bitDepth = obj.optInt("bitDepth", 16),
                isLossless = obj.optBoolean("isLossless", false),
                checkedAtMs = obj.optLong("checkedAtMs", 0L)
            )
        }.getOrNull()
    }

    fun getAnyCachedFormat(context: Context, trackId: String): CachedFormatMeta? {
        return listOf("LOSSLESS", "HIGH", "NORMAL", "LOW")
            .asSequence()
            .mapNotNull { profile -> getCachedFormat(context, trackId, profile) }
            .firstOrNull { meta -> meta.bitrate > 0 || meta.isLossless }
    }

    fun markUpgradeChecked(
        context: Context,
        trackId: String,
        profile: String,
        checkedAtMs: Long = System.currentTimeMillis()
    ) {
        val existing = getCachedFormat(context, trackId, profile)
        rememberResolvedFormat(
            context = context,
            trackId = trackId,
            profile = profile,
            provider = existing?.provider ?: "VYBE Cloud",
            codec = existing?.codec ?: "AAC",
            bitrate = existing?.bitrate ?: 0,
            sampleRate = existing?.sampleRate ?: 44_100,
            bitDepth = existing?.bitDepth ?: 16,
            isLossless = existing?.isLossless ?: false,
            checkedAtMs = checkedAtMs
        )
    }

    fun trackIdForKey(cacheKey: String?): String? =
        cacheKey?.takeIf { it.isNotBlank() }?.let { keyToTrackId[it] }

    @Volatile
    internal var activePlaybackKey: String? = null

    fun setActivePlaybackKey(cacheKey: String?) {
        activePlaybackKey = cacheKey
    }

    @Synchronized
    fun anyFullyCachedEntry(context: Context, trackId: String, preferredProfile: String): CachedAudioMatch? {
        val searchOrder = buildList {
            val normalizedPreferred = preferredProfile.uppercase()
            if (normalizedPreferred in CACHE_PROFILES) add(normalizedPreferred)
            listOf("LOSSLESS", "HIGH", "NORMAL", "LOW").forEach { profile ->
                if (profile != normalizedPreferred) add(profile)
            }
        }
        for (profile in searchOrder) {
            val key = fullyCachedKey(context, trackId, profile)
            if (key != null) {
                return CachedAudioMatch(cacheKey = key, profile = profile)
            }
        }
        return null
    }

    @Synchronized
    fun hasAnyFullyCachedAudio(context: Context, trackId: String): Boolean {
        return anyFullyCachedEntry(context, trackId, "HIGH") != null
    }

    /** Returns a key only when Media3 confirms that every byte of the song is on disk. */
    @Synchronized
    fun fullyCachedKey(context: Context, trackId: String, profile: String): String? {
        val key = context.getSharedPreferences(CACHE_INDEX_PREFS, Context.MODE_PRIVATE)
            .getString(indexKey(trackId, profile), null)
            ?: return null
        keyToTrackId[key] = trackId
        ensureCacheListenerRegistered(context, key)
        val cache = getCache(context)
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return key.takeIf {
            length != C.LENGTH_UNSET.toLong() && length > 0L && cache.isCached(key, 0L, length)
        }
    }

    @Synchronized
    fun evict(key: String) {
        try {
            if (activePlaybackKey == key) {
                activePlaybackKey = null
            }
            simpleCache?.removeResource(key)
        } catch (e: Exception) {
        } finally {
            notifyCacheChanged()
        }
    }

    @Synchronized
    fun evict(uri: android.net.Uri) {
        evict(uri.toString())
    }

    /** Removes every recorded quality variant for one logical streaming track. */
    @Synchronized
    fun evictTrack(context: Context, trackId: String): Int {
        val cache = getCache(context)
        val prefs = context.getSharedPreferences(CACHE_INDEX_PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        var removed = 0
        CACHE_PROFILES.forEach { profile ->
            val preferenceKey = indexKey(trackId, profile)
            val cacheKey = prefs.getString(preferenceKey, null)
            if (!cacheKey.isNullOrBlank()) {
                if (activePlaybackKey == cacheKey) {
                    activePlaybackKey = null
                }
                runCatching { cache.removeResource(cacheKey) }
                editor.remove(preferenceKey)
                removed++
            }
            editor.remove(indexFormatKey(trackId, profile))
        }
        editor.commit()
        notifyCacheChanged()
        return removed
    }

    /** Clears Media3 spans through its index instead of deleting files behind an open cache. */
    @Synchronized
    fun clear(context: Context) {
        val cache = getCache(context)
        cache.keys.toList().forEach { key ->
            runCatching { cache.removeResource(key) }
        }
        context.getSharedPreferences(CACHE_INDEX_PREFS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
        notifyCacheChanged()
    }

    private fun indexKey(trackId: String, profile: String): String {
        val value = "$trackId|${profile.uppercase()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return "entry_" + digest.take(16).joinToString("") { "%02x".format(it) }
    }

    private fun indexFormatKey(trackId: String, profile: String): String =
        "fmt_${indexKey(trackId, profile)}"

    private const val CACHE_INDEX_PREFS = "audio_cache_index_v2"
    private val CACHE_PROFILES = listOf("LOW", "NORMAL", "HIGH", "LOSSLESS")
    private const val MIN_CACHE_BYTES = 64L * 1024L * 1024L
    private const val MAX_CACHE_BYTES = 2L * 1024L * 1024L * 1024L
}
