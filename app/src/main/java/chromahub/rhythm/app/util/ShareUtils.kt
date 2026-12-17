/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.data.model.Artist
import chromahub.rhythm.app.shared.data.repository.PlaybackStatsRepository
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder

object ShareUtils {
    fun shareYearCard(
        context: Context,
        stats: PlaybackStatsRepository.PlaybackStatsSummary,
        artists: List<Artist>,
        cardIndex: Int
    ) {
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val poster = createYearCardPoster(appContext, stats, artists, cardIndex.coerceIn(0, 8))
                val cacheDir = appContext.externalCacheDir ?: appContext.cacheDir
                val posterFile = File(cacheDir, "vybe_year_card_${cardIndex}_${System.currentTimeMillis()}.jpg")
                FileOutputStream(posterFile).use { out ->
                    poster.compress(Bitmap.CompressFormat.JPEG, 96, out)
                }
                poster.recycle()
                val posterUri = FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.provider",
                    posterFile
                )
                val year = java.time.Year.now().value
                withContext(Dispatchers.Main) {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_TITLE, "My VYBE $year")
                        putExtra(Intent.EXTRA_SUBJECT, "My year in music")
                        putExtra(Intent.EXTRA_TEXT, "My music, my year — $year on VYBE")
                        putExtra(Intent.EXTRA_STREAM, posterUri)
                        clipData = ClipData.newUri(appContext.contentResolver, "VYBE $year", posterUri)
                    }
                    appContext.startActivity(
                        Intent.createChooser(sendIntent, "Share this VYBE card").apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                    )
                }
            } catch (error: Exception) {
                android.util.Log.e("ShareUtils", "Failed to create VYBE replay card", error)
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, R.string.materialplayerscreen_unable_to_share_file, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun shareYear(
        context: Context,
        stats: PlaybackStatsRepository.PlaybackStatsSummary,
        artists: List<Artist>
    ) {
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val poster = createYearPoster(appContext, stats, artists)
                val cacheDir = appContext.externalCacheDir ?: appContext.cacheDir
                val posterFile = File(cacheDir, "vybe_year_${System.currentTimeMillis()}.jpg")
                FileOutputStream(posterFile).use { out ->
                    poster.compress(Bitmap.CompressFormat.JPEG, 96, out)
                }
                poster.recycle()
                val posterUri = FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.provider",
                    posterFile
                )
                val year = java.time.Year.now().value
                val shareText = "My music, my year — $year on VYBE."
                withContext(Dispatchers.Main) {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_TITLE, "My VYBE $year")
                        putExtra(Intent.EXTRA_SUBJECT, "My music, my year")
                        putExtra(Intent.EXTRA_TEXT, shareText)
                        putExtra(Intent.EXTRA_STREAM, posterUri)
                        clipData = ClipData.newUri(appContext.contentResolver, "VYBE $year", posterUri)
                    }
                    appContext.startActivity(
                        Intent.createChooser(sendIntent, "Share your VYBE year").apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                    )
                }
            } catch (error: Exception) {
                android.util.Log.e("ShareUtils", "Failed to create VYBE year poster", error)
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, R.string.materialplayerscreen_unable_to_share_file, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private suspend fun createYearPoster(
        context: Context,
        stats: PlaybackStatsRepository.PlaybackStatsSummary,
        artists: List<Artist>
    ): Bitmap {
        val width = 1080
        val height = 1920
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val year = java.time.Year.now().value
        val minutes = (stats.totalDurationMs / 60_000L).coerceAtLeast(0L)
        val topSong = stats.topSongs.firstOrNull()
        val topArtist = stats.topArtists.firstOrNull()
        val artistArt = topArtist?.artist?.let { artistName ->
            artists.firstOrNull { it.name.equals(artistName, ignoreCase = true) }?.artworkUri?.toString()
        }
        val topArt = loadShareBitmap(context, topSong?.albumArtUri)
        val artistBitmap = loadShareBitmap(context, artistArt)

        paint.shader = LinearGradient(
            0f,
            0f,
            width.toFloat(),
            height.toFloat(),
            intArrayOf(Color.rgb(10, 12, 18), Color.rgb(18, 22, 31), Color.rgb(10, 12, 18)),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null

        drawText(canvas, "VYBE", 72f, 108f, 46f, Color.WHITE, Typeface.DEFAULT_BOLD)
        drawText(canvas, year.toString(), 72f, 158f, 26f, Color.rgb(173, 181, 198), Typeface.DEFAULT_BOLD)
        val accent = Color.rgb(183, 239, 102)
        listOf(18f, 36f, 56f, 28f, 48f, 22f, 40f).forEachIndexed { index, barHeight ->
            paint.color = if (index == 2 || index == 4) accent else Color.rgb(71, 78, 92)
            paint.strokeWidth = 8f
            paint.strokeCap = Paint.Cap.ROUND
            val x = 836f + index * 24f
            canvas.drawLine(x, 132f - barHeight / 2f, x, 132f + barHeight / 2f, paint)
        }

        drawText(canvas, "YOUR MUSIC, YOUR YEAR", 72f, 254f, 28f, accent, Typeface.DEFAULT_BOLD, letterSpacing = 3f)
        drawWrappedText(
            canvas,
            if (minutes > 0) "$minutes minutes shaped your $year." else "Your listening story starts here.",
            72f,
            330f,
            936f,
            68f,
            Color.WHITE,
            Typeface.DEFAULT_BOLD,
            lineHeight = 78f,
            maxLines = 2
        )

        val artRect = RectF(72f, 520f, 760f, 1208f)
        paint.color = Color.rgb(30, 35, 47)
        canvas.drawRoundRect(artRect, 44f, 44f, paint)
        topArt?.let { drawBitmapCropped(canvas, it, artRect, 44f) }

        paint.color = Color.rgb(22, 27, 38)
        val artistPanel = RectF(790f, 520f, 1008f, 1208f)
        canvas.drawRoundRect(artistPanel, 40f, 40f, paint)
        drawText(canvas, "TOP", 830f, 590f, 24f, Color.rgb(173, 181, 198), Typeface.DEFAULT_BOLD)
        drawText(canvas, "ARTIST", 830f, 626f, 24f, accent, Typeface.DEFAULT_BOLD)
        val artistRect = RectF(826f, 684f, 972f, 830f)
        paint.color = Color.rgb(43, 49, 64)
        canvas.drawOval(artistRect, paint)
        artistBitmap?.let { drawBitmapCircle(canvas, it, artistRect) }
        drawWrappedText(
            canvas,
            topArtist?.artist ?: "Still discovering",
            826f,
            890f,
            150f,
            30f,
            Color.WHITE,
            Typeface.DEFAULT_BOLD,
            lineHeight = 36f,
            maxLines = 3
        )

        drawText(canvas, "TOP TRACK", 72f, 1272f, 24f, accent, Typeface.DEFAULT_BOLD)
        drawWrappedText(
            canvas,
            topSong?.title ?: "Your next favourite is waiting",
            72f,
            1332f,
            650f,
            44f,
            Color.WHITE,
            Typeface.DEFAULT_BOLD,
            lineHeight = 52f,
            maxLines = 2
        )
        drawWrappedText(
            canvas,
            topSong?.artist.orEmpty(),
            72f,
            1442f,
            650f,
            28f,
            Color.rgb(173, 181, 198),
            Typeface.DEFAULT,
            lineHeight = 34f,
            maxLines = 1
        )

        val statsItems = listOf(
            minutes.toString() to "MINUTES",
            stats.uniqueSongs.toString() to "SONGS",
            stats.uniqueArtists.toString() to "ARTISTS"
        )
        statsItems.forEachIndexed { index, (value, label) ->
            val left = 72f + index * 320f
            val box = RectF(left, 1548f, left + 288f, 1744f)
            paint.color = Color.rgb(24, 29, 40)
            canvas.drawRoundRect(box, 30f, 30f, paint)
            drawText(canvas, value, left + 28f, 1632f, 48f, Color.WHITE, Typeface.DEFAULT_BOLD)
            drawText(canvas, label, left + 28f, 1692f, 22f, Color.rgb(173, 181, 198), Typeface.DEFAULT_BOLD)
        }

        drawText(canvas, "Built from your real listening history", 72f, 1830f, 24f, Color.rgb(173, 181, 198), Typeface.DEFAULT)
        drawText(canvas, "VYBE", 906f, 1830f, 24f, accent, Typeface.DEFAULT_BOLD)
        topArt?.recycle()
        artistBitmap?.recycle()
        return bitmap
    }

    private suspend fun createYearCardPoster(
        context: Context,
        stats: PlaybackStatsRepository.PlaybackStatsSummary,
        artists: List<Artist>,
        cardIndex: Int
    ): Bitmap {
        val width = 1080
        val height = 1920
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val ink = Color.rgb(9, 11, 16)
        val surface = Color.rgb(22, 26, 34)
        val raised = Color.rgb(32, 37, 47)
        val primary = Color.rgb(241, 244, 246)
        val secondary = Color.rgb(166, 174, 190)
        val accent = Color.rgb(183, 239, 102)
        val year = java.time.Year.now().value
        val minutes = stats.totalDurationMs / 60_000L
        val topSong = stats.topSongs.firstOrNull()
        val topArtist = stats.topArtists.firstOrNull()
        val artistArtwork = topArtist?.artist?.let { name ->
            artists.firstOrNull { it.name.equals(name, ignoreCase = true) }?.artworkUri?.toString()
        }
        val topArtwork = loadShareBitmap(context, topSong?.albumArtUri)
        val topArtistBitmap = loadShareBitmap(context, artistArtwork)

        canvas.drawColor(ink)
        drawText(canvas, "VYBE", 72f, 112f, 44f, primary, Typeface.DEFAULT_BOLD)
        drawText(canvas, year.toString(), 72f, 158f, 24f, secondary, Typeface.DEFAULT_BOLD)
        drawText(canvas, "${cardIndex + 1} / 9", 900f, 112f, 22f, secondary, Typeface.DEFAULT_BOLD)
        paint.color = raised
        canvas.drawRoundRect(RectF(72f, 190f, 1008f, 198f), 4f, 4f, paint)
        paint.color = accent
        canvas.drawRoundRect(
            RectF(72f, 190f, 72f + 936f * ((cardIndex + 1) / 9f), 198f),
            4f,
            4f,
            paint
        )

        val eyebrow: String
        val title: String
        when (cardIndex) {
            0 -> {
                eyebrow = "YOUR YEAR IN SOUND"
                title = "The music that stayed with you"
            }
            1 -> {
                eyebrow = "LISTENING TIME"
                title = "$minutes minutes"
            }
            2 -> {
                eyebrow = "HORIZONS EXPLORED"
                title = "Your library had no borders"
            }
            3 -> {
                eyebrow = "TOP TRACK"
                title = topSong?.title ?: "Still discovering"
            }
            4 -> {
                eyebrow = "HEAVY ROTATION"
                title = "Your top songs"
            }
            5 -> {
                eyebrow = "TOP ARTIST"
                title = topArtist?.artist ?: "Still discovering"
            }
            6 -> {
                eyebrow = "CREATOR CIRCLE"
                title = "Your top artists"
            }
            7 -> {
                eyebrow = "LISTENING PERSONA"
                title = replayPersona(stats)
            }
            else -> {
                eyebrow = "YOUR YEAR IN SOUND"
                title = "My top songs and artists"
            }
        }
        drawText(canvas, eyebrow, 72f, 284f, 24f, accent, Typeface.DEFAULT_BOLD, letterSpacing = 2.2f)
        drawWrappedText(canvas, title, 72f, 358f, 936f, 62f, primary, Typeface.DEFAULT_BOLD, 70f, 3)

        when (cardIndex) {
            0, 3 -> {
                val artRect = RectF(120f, 600f, 960f, 1440f)
                paint.color = surface
                canvas.drawRoundRect(artRect, 48f, 48f, paint)
                topArtwork?.let { drawBitmapCropped(canvas, it, artRect, 48f) }
                drawWrappedText(canvas, topSong?.artist.orEmpty(), 120f, 1520f, 840f, 32f, secondary, Typeface.DEFAULT, 40f, 2)
                drawText(canvas, "${topSong?.playCount ?: 0} plays", 120f, 1630f, 28f, accent, Typeface.DEFAULT_BOLD)
            }
            1 -> {
                drawMetricBlock(canvas, surface, primary, secondary, "${"%.1f".format(minutes / 60f)}", "HOURS", 72f, 610f, 456f, 350f)
                drawMetricBlock(canvas, surface, primary, secondary, stats.totalSessions.toString(), "SESSIONS", 552f, 610f, 456f, 350f)
                drawMetricBlock(canvas, surface, primary, secondary, stats.activeDays.toString(), "ACTIVE DAYS", 72f, 1000f, 456f, 350f)
                drawMetricBlock(canvas, surface, primary, secondary, stats.longestStreakDays.toString(), "DAY STREAK", 552f, 1000f, 456f, 350f)
            }
            2 -> {
                drawMetricBlock(canvas, surface, accent, secondary, stats.uniqueSongs.toString(), "DIFFERENT SONGS", 72f, 610f, 936f, 360f)
                drawMetricBlock(canvas, surface, accent, secondary, stats.uniqueArtists.toString(), "DISTINCT ARTISTS", 72f, 1010f, 936f, 360f)
            }
            4 -> drawReplayList(canvas, stats.topSongs.take(5).map { it.title to it.artist }, surface, primary, secondary, accent)
            5 -> {
                val artRect = RectF(180f, 600f, 900f, 1320f)
                paint.color = surface
                canvas.drawOval(artRect, paint)
                topArtistBitmap?.let { drawBitmapCircle(canvas, it, artRect) }
                drawText(canvas, "${topArtist?.playCount ?: 0} plays", 180f, 1430f, 34f, accent, Typeface.DEFAULT_BOLD)
                drawText(canvas, "${topArtist?.uniqueSongs ?: 0} songs in rotation", 180f, 1490f, 30f, secondary, Typeface.DEFAULT)
            }
            6 -> drawReplayList(
                canvas,
                stats.topArtists.take(5).map { it.artist to "${it.uniqueSongs} songs in rotation" },
                surface,
                primary,
                secondary,
                accent
            )
            7 -> {
                val exploration = (stats.uniqueSongs * 4).coerceIn(18, 96)
                val diversity = (stats.uniqueArtists * 6).coerceIn(14, 94)
                val loyalty = ((topSong?.playCount ?: 1) * 9).coerceIn(20, 92)
                drawPersonaMeter(canvas, "Exploration", exploration, 650f, raised, accent, primary)
                drawPersonaMeter(canvas, "Diversity", diversity, 850f, raised, accent, primary)
                drawPersonaMeter(canvas, "Loyalty", loyalty, 1050f, raised, accent, primary)
                drawWrappedText(canvas, "A fingerprint built from every discovery and every replay", 72f, 1330f, 900f, 36f, secondary, Typeface.DEFAULT, 46f, 3)
            }
            else -> {
                val artRect = RectF(72f, 570f, 500f, 998f)
                paint.color = surface
                canvas.drawRoundRect(artRect, 36f, 36f, paint)
                topArtwork?.let { drawBitmapCropped(canvas, it, artRect, 36f) }
                val artistRect = RectF(580f, 570f, 1008f, 998f)
                paint.color = surface
                canvas.drawOval(artistRect, paint)
                topArtistBitmap?.let { drawBitmapCircle(canvas, it, artistRect) }
                drawMetricBlock(canvas, surface, primary, secondary, minutes.toString(), "MINUTES", 72f, 1100f, 296f, 260f)
                drawMetricBlock(canvas, surface, primary, secondary, stats.uniqueSongs.toString(), "SONGS", 392f, 1100f, 296f, 260f)
                drawMetricBlock(canvas, surface, primary, secondary, stats.uniqueArtists.toString(), "ARTISTS", 712f, 1100f, 296f, 260f)
            }
        }

        drawText(canvas, "Built from your listening history", 72f, 1812f, 24f, secondary, Typeface.DEFAULT)
        drawText(canvas, "VYBE", 908f, 1812f, 24f, accent, Typeface.DEFAULT_BOLD)
        topArtwork?.recycle()
        topArtistBitmap?.recycle()
        return bitmap
    }

    private fun replayPersona(stats: PlaybackStatsRepository.PlaybackStatsSummary): String {
        val exploration = (stats.uniqueSongs * 4).coerceIn(18, 96)
        val diversity = (stats.uniqueArtists * 6).coerceIn(14, 94)
        val loyalty = ((stats.topSongs.firstOrNull()?.playCount ?: 1) * 9).coerceIn(20, 92)
        return when {
            loyalty >= 70 -> "Devoted superfan"
            exploration >= 70 -> "Curious explorer"
            diversity >= 70 -> "Genre traveller"
            else -> "Mood listener"
        }
    }

    private fun drawMetricBlock(
        canvas: Canvas,
        background: Int,
        valueColor: Int,
        labelColor: Int,
        value: String,
        label: String,
        left: Float,
        top: Float,
        width: Float,
        height: Float
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = background }
        canvas.drawRoundRect(RectF(left, top, left + width, top + height), 34f, 34f, paint)
        drawText(canvas, value, left + 36f, top + 150f, 72f, valueColor, Typeface.DEFAULT_BOLD)
        drawText(canvas, label, left + 36f, top + 214f, 24f, labelColor, Typeface.DEFAULT_BOLD)
    }

    private fun drawReplayList(
        canvas: Canvas,
        entries: List<Pair<String, String>>,
        background: Int,
        primary: Int,
        secondary: Int,
        accent: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        entries.forEachIndexed { index, entry ->
            val top = 560f + index * 218f
            paint.color = background
            canvas.drawRoundRect(RectF(72f, top, 1008f, top + 184f), 30f, 30f, paint)
            drawText(canvas, "${index + 1}", 108f, top + 108f, 42f, accent, Typeface.DEFAULT_BOLD)
            drawWrappedText(canvas, entry.first, 196f, top + 76f, 760f, 34f, primary, Typeface.DEFAULT_BOLD, 40f, 2)
            drawWrappedText(canvas, entry.second, 196f, top + 146f, 760f, 25f, secondary, Typeface.DEFAULT, 31f, 1)
        }
    }

    private fun drawPersonaMeter(
        canvas: Canvas,
        label: String,
        value: Int,
        top: Float,
        track: Int,
        accent: Int,
        text: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        drawText(canvas, label, 72f, top, 30f, text, Typeface.DEFAULT_BOLD)
        drawText(canvas, "$value%", 912f, top, 30f, accent, Typeface.DEFAULT_BOLD)
        paint.color = track
        canvas.drawRoundRect(RectF(72f, top + 48f, 1008f, top + 72f), 12f, 12f, paint)
        paint.color = accent
        canvas.drawRoundRect(RectF(72f, top + 48f, 72f + 936f * value / 100f, top + 72f), 12f, 12f, paint)
    }

    private suspend fun loadShareBitmap(context: Context, data: String?): Bitmap? {
        if (data.isNullOrBlank()) return null
        val result = ImageLoader(context).execute(
            ImageRequest.Builder(context).data(data).allowHardware(false).build()
        )
        return (result as? SuccessResult)?.drawable.let { drawable ->
            (drawable as? BitmapDrawable)?.bitmap?.copy(Bitmap.Config.ARGB_8888, false)
        }
    }

    private fun drawBitmapCropped(canvas: Canvas, bitmap: Bitmap, destination: RectF, radius: Float) {
        val srcRatio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
        val dstRatio = destination.width() / destination.height()
        val src = if (srcRatio > dstRatio) {
            val targetWidth = (bitmap.height * dstRatio).toInt()
            val left = (bitmap.width - targetWidth) / 2
            Rect(left, 0, left + targetWidth, bitmap.height)
        } else {
            val targetHeight = (bitmap.width / dstRatio).toInt()
            val top = (bitmap.height - targetHeight) / 2
            Rect(0, top, bitmap.width, top + targetHeight)
        }
        val save = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(destination, radius, radius, Path.Direction.CW) })
        canvas.drawBitmap(bitmap, src, destination, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restoreToCount(save)
    }

    private fun drawBitmapCircle(canvas: Canvas, bitmap: Bitmap, destination: RectF) {
        val size = minOf(bitmap.width, bitmap.height)
        val left = (bitmap.width - size) / 2
        val top = (bitmap.height - size) / 2
        val save = canvas.save()
        canvas.clipPath(Path().apply { addOval(destination, Path.Direction.CW) })
        canvas.drawBitmap(bitmap, Rect(left, top, left + size, top + size), destination, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restoreToCount(save)
    }

    private fun createSongShareCard(
        artwork: Bitmap?,
        title: String,
        artist: String
    ): Bitmap {
        val width = 1080
        val height = 1350
        val card = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(card)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val background = Color.rgb(14, 16, 20)
        val raised = Color.rgb(25, 28, 34)
        val primary = Color.rgb(241, 243, 247)
        val secondary = Color.rgb(164, 171, 184)
        val hairline = Color.rgb(48, 53, 63)
        val accent = Color.rgb(190, 239, 105)

        paint.shader = LinearGradient(
            0f,
            0f,
            0f,
            height.toFloat(),
            background,
            Color.rgb(18, 20, 25),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null

        drawText(canvas, "VYBE", 72f, 104f, 42f, primary, Typeface.DEFAULT_BOLD)
        drawText(canvas, "NOW PLAYING", 826f, 100f, 20f, secondary, Typeface.DEFAULT_BOLD, letterSpacing = 2f)

        val artRect = RectF(72f, 156f, 1008f, 1092f)
        paint.color = raised
        canvas.drawRoundRect(artRect, 44f, 44f, paint)
        if (artwork != null) {
            drawBitmapCropped(canvas, artwork, artRect, 44f)
        } else {
            paint.color = hairline
            paint.strokeWidth = 10f
            paint.strokeCap = Paint.Cap.ROUND
            listOf(64f, 110f, 160f, 92f, 138f, 76f, 126f).forEachIndexed { index, bar ->
                val x = 354f + index * 62f
                canvas.drawLine(x, 624f - bar / 2f, x, 624f + bar / 2f, paint)
            }
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = hairline
        canvas.drawRoundRect(artRect, 44f, 44f, paint)
        paint.style = Paint.Style.FILL

        drawWrappedText(canvas, title, 72f, 1166f, 936f, 50f, primary, Typeface.DEFAULT_BOLD, 56f, 1)
        drawWrappedText(canvas, artist, 72f, 1218f, 936f, 28f, secondary, Typeface.DEFAULT, 34f, 1)

        paint.color = hairline
        canvas.drawRoundRect(RectF(72f, 1270f, 1008f, 1278f), 4f, 4f, paint)
        paint.color = accent
        canvas.drawRoundRect(RectF(72f, 1270f, 402f, 1278f), 4f, 4f, paint)
        paint.color = primary
        canvas.drawCircle(402f, 1274f, 8f, paint)
        drawText(canvas, "Listen on VYBE", 72f, 1324f, 22f, secondary, Typeface.DEFAULT_BOLD)
        return card
    }

    private fun drawText(
        canvas: Canvas,
        text: String,
        x: Float,
        baseline: Float,
        size: Float,
        color: Int,
        typeface: Typeface,
        letterSpacing: Float = 0f
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            this.typeface = typeface
        }
        if (letterSpacing <= 0f) {
            canvas.drawText(text, x, baseline, paint)
        } else {
            var cursor = x
            text.forEach { character ->
                val value = character.toString()
                canvas.drawText(value, cursor, baseline, paint)
                cursor += paint.measureText(value) + letterSpacing
            }
        }
    }

    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        x: Float,
        baseline: Float,
        maxWidth: Float,
        size: Float,
        color: Int,
        typeface: Typeface,
        lineHeight: Float,
        maxLines: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            this.typeface = typeface
        }
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        var line = ""
        var lineIndex = 0
        for (word in words) {
            val candidate = if (line.isBlank()) word else "$line $word"
            if (paint.measureText(candidate) <= maxWidth) {
                line = candidate
            } else {
                if (line.isNotBlank()) canvas.drawText(line, x, baseline + lineIndex * lineHeight, paint)
                lineIndex++
                if (lineIndex >= maxLines) return
                line = word
            }
        }
        if (line.isNotBlank() && lineIndex < maxLines) {
            canvas.drawText(line, x, baseline + lineIndex * lineHeight, paint)
        }
    }

    /**
     * Share a song via official VYBE short deep link with song poster preview.
     * When recipient clicks on link and has VYBE installed, it immediately opens and starts playing.
     */
    fun shareSong(context: Context, song: Song) {
        shareStreamingSong(
            context = context,
            id = song.id,
            title = song.title,
            artist = song.artist,
            artworkUri = song.artworkUri?.toString()
        )
    }

    fun shareStreamingSong(
        context: Context,
        id: String,
        title: String,
        artist: String,
        artworkUri: String? = null
    ) {
        val appContext = context.applicationContext
        val cleanSongId = if (id.contains("::")) id.substringAfterLast("::") else id
        val encodedId = URLEncoder.encode(cleanSongId, "UTF-8")
        val shareUrl = "https://vybetune.vercel.app/song/$encodedId"
        val shareText = "Listen to \"$title\" by $artist on VYBE:\n$shareUrl"

        val effectiveArt = artworkUri?.takeIf { it.isNotBlank() }
            ?: "https://i.ytimg.com/vi/$cleanSongId/hqdefault.jpg"

        CoroutineScope(Dispatchers.IO).launch {
            var posterUri: Uri? = null
            try {
                val artwork = loadShareBitmap(appContext, effectiveArt)
                val poster = createSongShareCard(artwork, title, artist)
                val cacheDir = appContext.externalCacheDir ?: appContext.cacheDir
                val posterFile = File(cacheDir, "vybe_song_${System.currentTimeMillis()}.jpg")
                FileOutputStream(posterFile).use { out ->
                    poster.compress(Bitmap.CompressFormat.JPEG, 96, out)
                }
                poster.recycle()
                artwork?.recycle()
                posterUri = FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.provider",
                    posterFile
                )
            } catch (e: Exception) {
                android.util.Log.w("ShareUtils", "Failed to cache poster for sharing", e)
            }

            withContext(Dispatchers.Main) {
                try {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                        putExtra(Intent.EXTRA_TITLE, "$title • $artist")
                        putExtra(Intent.EXTRA_SUBJECT, "$title - $artist")
                        putExtra(Intent.EXTRA_TEXT, shareText)

                        if (posterUri != null) {
                            type = "image/jpeg"
                            putExtra(Intent.EXTRA_STREAM, posterUri)
                            clipData = ClipData.newUri(appContext.contentResolver, title, posterUri)
                        } else {
                            type = "text/plain"
                        }
                    }

                    val chooser = Intent.createChooser(sendIntent, "Share $title").apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    appContext.startActivity(chooser)
                } catch (e: Exception) {
                    Toast.makeText(appContext, R.string.materialplayerscreen_unable_to_share_file, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
