/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Loads bounded, notification-friendly [Bitmap] artwork for rich notifications (`setLargeIcon`)
 * across local file URIs, content URIs, and remote HTTPS artwork URLs without blocking callers
 * for long timeouts.
 */
object NotificationArtworkLoader {
    private const val TAG = "NotificationArtwork"
    private const val DEFAULT_MAX_SIZE_PX = 512

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2500, TimeUnit.MILLISECONDS)
            .callTimeout(3, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun loadBitmap(
        context: Context,
        artworkUri: String?,
        maxSizePx: Int = DEFAULT_MAX_SIZE_PX
    ): Bitmap? {
        val raw = artworkUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            when {
                raw.startsWith("http://", ignoreCase = true) ||
                    raw.startsWith("https://", ignoreCase = true) -> {
                    decodeFromNetwork(raw, maxSizePx)
                }
                raw.startsWith("file://", ignoreCase = true) -> {
                    val path = Uri.parse(raw).path ?: return null
                    decodeFromFile(File(path), maxSizePx)
                }
                raw.startsWith("/") -> {
                    decodeFromFile(File(raw), maxSizePx)
                }
                raw.startsWith("content://", ignoreCase = true) ||
                    raw.startsWith("android.resource://", ignoreCase = true) -> {
                    decodeFromUri(context, Uri.parse(raw), maxSizePx)
                }
                else -> {
                    val file = File(raw)
                    if (file.exists()) decodeFromFile(file, maxSizePx) else null
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed loading notification artwork for $raw: ${err.message}")
        }.getOrNull()
    }

    private fun decodeFromNetwork(url: String, maxSizePx: Int): Bitmap? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "VYBE/1.0 (Android)")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body.bytes()
            if (bytes.isEmpty()) return null
            return decodeSampledBytes(bytes, maxSizePx)
        }
    }

    private fun decodeFromFile(file: File, maxSizePx: Int): Bitmap? {
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxSizePx)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, options)
    }

    private fun decodeFromUri(context: Context, uri: Uri, maxSizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxSizePx)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        }
    }

    private fun decodeSampledBytes(bytes: ByteArray, maxSizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxSizePx)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxSizePx: Int): Int {
        if (width <= 0 || height <= 0 || maxSizePx <= 0) return 1
        var sampleSize = 1
        val maxDim = maxOf(width, height)
        while ((maxDim / sampleSize) > maxSizePx * 2) {
            sampleSize *= 2
        }
        return sampleSize
    }
}
