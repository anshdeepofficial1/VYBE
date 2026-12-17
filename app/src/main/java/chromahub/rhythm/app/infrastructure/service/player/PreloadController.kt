/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.service.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.source.preload.TargetPreloadStatusControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import chromahub.rhythm.app.BuildConfig
import chromahub.rhythm.app.core.utils.NetworkUtils
import chromahub.rhythm.app.features.streaming.data.provider.ResolvedPlaybackFormat
import chromahub.rhythm.app.features.streaming.data.provider.UserTrustManager
import chromahub.rhythm.app.features.streaming.di.StreamingMusicModule
import chromahub.rhythm.app.shared.data.model.AppSettings
import kotlinx.coroutines.runBlocking
import java.util.concurrent.TimeUnit
import java.io.IOException
import androidx.core.net.toUri

@OptIn(UnstableApi::class)
class PreloadController(
    private val context: Context,
    private val appSettings: AppSettings
) {
    companion object {
        private const val TAG = "PreloadController"
    }

    private var preloadManager: DefaultPreloadManager? = null
    private val targetPreloadStatusControl = PlaylistTargetPreloadStatusControl()
    private var lastQueueSignature: String = ""

    init {
        initialize()
    }

    private fun activeCacheProfile(): String {
        val selected = if (NetworkUtils.isCellularConnected(context)) {
            appSettings.mobileStreamingQuality.value
        } else {
            appSettings.wifiStreamingQuality.value
        }.uppercase()
        return when {
            appSettings.dataSaverEnabled.value && selected in setOf("HIGH", "LOSSLESS") -> "NORMAL"
            selected in setOf("LOW", "NORMAL", "HIGH", "LOSSLESS") -> selected
            else -> "HIGH"
        }
    }

    fun initialize() {
        try {
            val limit = if (appSettings.dataSaverEnabled.value) 0 else appSettings.preloadLimit.value.coerceAtMost(2)
            targetPreloadStatusControl.preloadLimit = limit

            val okHttpClient = UserTrustManager.buildUserTrustingHttpClientBuilder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
            val httpDataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
                .setUserAgent("Rhythm/${BuildConfig.VERSION_NAME} (Android)")
            val cacheRecoveryUpstreamFactory = androidx.media3.datasource.DataSource.Factory {
                val delegate = httpDataSourceFactory.createDataSource()
                object : androidx.media3.datasource.DataSource {
                    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) =
                        delegate.addTransferListener(transferListener)

                    override fun open(dataSpec: DataSpec): Long {
                        val uri = dataSpec.uri
                        if (uri.host.equals("cache.vybe.invalid", ignoreCase = true)) {
                            val trackId = uri.getQueryParameter("trackId")
                            if (!trackId.isNullOrBlank()) {
                                AudioCacheManager.evictTrack(context, trackId)
                                val repository = StreamingMusicModule.provideStreamingMusicRepository(context)
                                val liveUrl = runBlocking { repository.getStreamingUrl(trackId) }
                                if (!liveUrl.isNullOrBlank()) {
                                    val resolvedFormat = ResolvedPlaybackFormat.get(trackId)
                                    val newKey = resolvedFormat?.let { format ->
                                        StreamingCacheKey.forResolvedFormat(
                                            trackId = trackId,
                                            provider = format.provider,
                                            codec = format.codec,
                                            bitrate = format.bitrate,
                                            sampleRate = format.sampleRate,
                                            bitDepth = format.bitDepth
                                        )
                                    } ?: StreamingCacheKey.forResolvedUrl(trackId, liveUrl)
                                    return delegate.open(
                                        dataSpec.buildUpon()
                                            .setUri(liveUrl.toUri())
                                            .setKey(newKey)
                                            .apply {
                                                resolvedFormat?.requestUserAgent?.takeIf { it.isNotBlank() }?.let { ua ->
                                                    setHttpRequestHeaders(mapOf("User-Agent" to ua))
                                                }
                                            }
                                            .build()
                                    )
                                }
                            }
                            throw IOException("Cached span missing for preload")
                        }
                        return delegate.open(dataSpec)
                    }

                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                        delegate.read(buffer, offset, length)

                    override fun getUri(): Uri? = delegate.uri

                    override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders

                    override fun close() = delegate.close()
                }
            }
            val cacheDataSourceFactory = CacheDataSource.Factory()
                .setCache(AudioCacheManager.getCache(context))
                .setUpstreamDataSourceFactory(cacheRecoveryUpstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

            val resolvingDataSourceFactory = ResolvingDataSource.Factory(
                DefaultDataSource.Factory(context, cacheDataSourceFactory),
                object : ResolvingDataSource.Resolver {
                    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                        if (dataSpec.uri.scheme == "streaming") {
                            val trackId = dataSpec.uri.lastPathSegment
                            if (!trackId.isNullOrBlank()) {
                                val profile = activeCacheProfile()
                                AudioCacheManager.fullyCachedKey(context, trackId, profile)?.let { cachedKey ->
                                    return dataSpec.buildUpon()
                                        .setUri("https://cache.vybe.invalid/$cachedKey?trackId=${Uri.encode(trackId)}".toUri())
                                        .setKey(cachedKey)
                                        .build()
                                }
                                val repository = StreamingMusicModule.provideStreamingMusicRepository(context)
                                val freshUrl = runBlocking { repository.getStreamingUrl(trackId) }
                                if (!freshUrl.isNullOrBlank()) {
                                    val resolvedFormat = ResolvedPlaybackFormat.get(trackId)
                                    val cacheKey = resolvedFormat?.let { format ->
                                        StreamingCacheKey.forResolvedFormat(
                                            trackId = trackId,
                                            provider = format.provider,
                                            codec = format.codec,
                                            bitrate = format.bitrate,
                                            sampleRate = format.sampleRate,
                                            bitDepth = format.bitDepth
                                        )
                                    } ?: StreamingCacheKey.forResolvedUrl(trackId, freshUrl)
                                    AudioCacheManager.rememberResolvedKey(
                                        context = context,
                                        trackId = trackId,
                                        profile = profile,
                                        cacheKey = cacheKey
                                    )
                                    return dataSpec.buildUpon()
                                        .setUri(freshUrl.toUri())
                                        .setKey(cacheKey)
                                        .apply {
                                            resolvedFormat?.requestUserAgent?.takeIf { it.isNotBlank() }?.let { ua ->
                                                setHttpRequestHeaders(mapOf("User-Agent" to ua))
                                            }
                                        }
                                        .build()
                                }
                                throw IOException("No playable stream could be resolved for $trackId")
                            }
                            throw IOException("Streaming media id is missing")
                        }
                        return dataSpec
                    }
                }
            )

            val mediaSourceFactory = DefaultMediaSourceFactory(context)
                .setDataSourceFactory(resolvingDataSourceFactory)

            @Suppress("DEPRECATION")
            val builder = DefaultPreloadManager.Builder(context, targetPreloadStatusControl as TargetPreloadStatusControl<Int, DefaultPreloadManager.PreloadStatus>)
                .setMediaSourceFactory(mediaSourceFactory)

            preloadManager = builder.build()
            Log.d(TAG, "PreloadController: DefaultPreloadManager initialized with limit: $limit")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize DefaultPreloadManager, using fallback precaching", e)
        }
    }

    fun setPlayingIndex(index: Int) {
        if (targetPreloadStatusControl.currentPlayingIndex == index) return
        targetPreloadStatusControl.currentPlayingIndex = index
        preloadManager?.setCurrentPlayingIndex(index)
        preloadManager?.invalidate()
    }

    fun addOrUpdateQueue(mediaItems: List<MediaItem>) {
        val manager = preloadManager ?: return
        val signature = mediaItems.joinToString("|") { it.mediaId }
        if (signature == lastQueueSignature) return
        lastQueueSignature = signature

        mediaItems.forEachIndexed { index, mediaItem ->
            manager.add(mediaItem, index)
        }
        manager.invalidate()
    }

    fun remove(mediaItem: MediaItem) {
        preloadManager?.remove(mediaItem)
    }

    fun release() {
        preloadManager?.release()
        preloadManager = null
    }

    private class PlaylistTargetPreloadStatusControl : TargetPreloadStatusControl<Int, DefaultPreloadManager.PreloadStatus> {
        var currentPlayingIndex: Int = C.INDEX_UNSET
        var preloadLimit: Int = 3

        override fun getTargetPreloadStatus(rankingData: Int): DefaultPreloadManager.PreloadStatus {
            if (currentPlayingIndex == C.INDEX_UNSET) {
                return DefaultPreloadManager.PreloadStatus.PRELOAD_STATUS_NOT_PRELOADED
            }
            
            val distance = rankingData - currentPlayingIndex
            return when {
                // Preload the next few songs
                distance in 1..preloadLimit -> {
                    // Stage: source prepared is excellent for warm caching and rapid starts
                    DefaultPreloadManager.PreloadStatus.PRELOAD_STATUS_SOURCE_PREPARED
                }
                // Everything else: still return a valid status but at minimum level
                else -> DefaultPreloadManager.PreloadStatus.PRELOAD_STATUS_NOT_PRELOADED
            }
        }
    }
}
