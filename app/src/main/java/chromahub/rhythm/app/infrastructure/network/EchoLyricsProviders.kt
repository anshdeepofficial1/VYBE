/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.network

import android.util.Log
import chromahub.rhythm.app.BuildConfig
import chromahub.rhythm.app.shared.data.model.LyricsData
import chromahub.rhythm.app.util.LyricsParser
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Complementary open lyrics providers used by Echo Music / SimpMusic / KuGou / NetEase clients:
 * - SimpMusic Lyrics API (YouTube videoId-matched synced LRC -> zero intro/tempo offset)
 * - KuGou Lyrics API (huge Hindi/Punjabi/Asian + global synced LRC catalog)
 * - NetEase Cloud Music API (large duration-matched synced LRC fallback catalog)
 */
object EchoLyricsProviders {
    private const val TAG = "EchoLyricsProviders"
    private val YOUTUBE_VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
    private val SYNCED_LINE_REGEX = Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?]")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    internal fun extractYouTubeVideoId(songId: String?): String? {
        if (songId.isNullOrBlank()) return null
        val trimmed = songId.trim()
        val candidate = when {
            trimmed.startsWith("ytm::", ignoreCase = true) -> trimmed.substringAfter("::")
            trimmed.contains("::") -> trimmed.substringAfterLast("::")
            else -> trimmed
        }.substringBefore("?").substringBefore("&").trim()
        return candidate.takeIf { YOUTUBE_VIDEO_ID_REGEX.matches(it) }
    }

    internal fun parseSimpMusicResponseJson(body: String, targetDurationSec: Int? = null): LyricsData? {
        if (body.isBlank()) return null
        val root = parseJsonObjectOrNull(body) ?: return null
        if (!root.optBoolean("success", false)) return null
        val dataArray = root.get("data")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        if (dataArray.size() == 0) return null

        data class Candidate(
            val synced: String?,
            val plain: String?,
            val score: Int
        )

        val candidates = ArrayList<Candidate>(dataArray.size())
        for (elem in dataArray) {
            val item = elem?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val synced = item.optStringOrNull("syncedLyric")
            val plain = item.optStringOrNull("plainLyric")
            if (synced == null && plain == null) continue

            val hasValidSync = synced != null && (LyricsParser.isValidLrcFormat(synced) || SYNCED_LINE_REGEX.containsMatchIn(synced))
            var score = if (hasValidSync) 1000 else 0
            if (plain != null) score += 20

            val candDur = item.optIntOrNull("durationSeconds")?.takeIf { it > 0 }
                ?: item.optIntOrNull("duration")?.takeIf { it > 0 }
            if (targetDurationSec != null && candDur != null) {
                val diff = abs(candDur - targetDurationSec)
                score -= diff * 15
            }
            candidates.add(Candidate(synced.takeIf { hasValidSync }, plain, score))
        }

        val best = candidates.maxByOrNull { it.score } ?: return null
        val plainResolved = best.plain ?: best.synced?.let { stripLrcTimestamps(it) }
        return if (best.synced != null || !plainResolved.isNullOrBlank()) {
            LyricsData(
                plainLyrics = plainResolved,
                syncedLyrics = best.synced,
                wordByWordLyrics = null,
                source = "SimpMusic"
            )
        } else {
            null
        }
    }

    internal fun parseKuGouSearchCandidateIdAndKey(searchJson: String, targetDurationMs: Long): Pair<String, String>? {
        if (searchJson.isBlank()) return null
        val root = parseJsonObjectOrNull(searchJson) ?: return null
        val array = root.get("candidates")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        if (array.size() == 0) return null

        var bestPair: Pair<String, String>? = null
        var bestScore = Int.MIN_VALUE
        for (elem in array) {
            val item = elem?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val id = item.optStringOrNull("id") ?: continue
            val accessKey = item.optStringOrNull("accesskey") ?: continue
            val candDuration = item.optLongOrNull("duration") ?: 0L
            if (targetDurationMs > 0L && candDuration > 0L && abs(candDuration - targetDurationMs) > 8_000L) {
                continue
            }
            val baseScore = item.optIntOrNull("score") ?: 0
            val durPenalty = if (targetDurationMs > 0L && candDuration > 0L) {
                (abs(candDuration - targetDurationMs) / 100L).toInt()
            } else {
                0
            }
            val totalScore = baseScore - durPenalty
            if (totalScore > bestScore) {
                bestScore = totalScore
                bestPair = id to accessKey
            }
        }
        return bestPair
    }

    internal fun decodeKuGouDownloadJson(downloadJson: String): LyricsData? {
        if (downloadJson.isBlank()) return null
        val root = parseJsonObjectOrNull(downloadJson) ?: return null
        val contentBase64 = root.optStringOrNull("content") ?: return null
        val decoded = runCatching {
            val sanitized = contentBase64.replace(Regex("\\s+"), "")
            val bytes = Base64.getDecoder().decode(sanitized)
            String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n").replace("\r", "\n").trim()
        }.getOrNull() ?: return null
        if (decoded.isBlank()) return null

        val isSynced = LyricsParser.isValidLrcFormat(decoded) || SYNCED_LINE_REGEX.containsMatchIn(decoded)
        return if (isSynced) {
            LyricsData(
                plainLyrics = stripLrcTimestamps(decoded),
                syncedLyrics = decoded,
                wordByWordLyrics = null,
                source = "KuGou"
            )
        } else {
            LyricsData(
                plainLyrics = decoded,
                syncedLyrics = null,
                wordByWordLyrics = null,
                source = "KuGou"
            )
        }
    }

    private fun parseJsonObjectOrNull(raw: String): JsonObject? =
        runCatching { JsonParser.parseString(raw) }
            .getOrNull()
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject

    private fun JsonObject.optBoolean(key: String, fallback: Boolean): Boolean =
        runCatching { get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean }.getOrNull() ?: fallback

    private fun JsonObject.optStringOrNull(key: String): String? =
        runCatching {
            val el: JsonElement = get(key) ?: return@runCatching null
            if (el.isJsonNull || !el.isJsonPrimitive) null else el.asString
        }.getOrNull()?.takeIf { it.isNotBlank() && it != "null" }

    private fun JsonObject.optIntOrNull(key: String): Int? =
        runCatching { get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt }.getOrNull()

    private fun JsonObject.optLongOrNull(key: String): Long? =
        runCatching { get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong }.getOrNull()

    fun fetchSimpMusicLyrics(videoId: String, durationSec: Int?): LyricsData? {
        val cleanId = extractYouTubeVideoId(videoId) ?: return null
        val req = Request.Builder()
            .url("https://api-lyrics.simpmusic.org/v1/$cleanId")
            .header("User-Agent", "VYBE/${BuildConfig.VERSION_NAME} (Android)")
            .header("Accept", "application/json")
            .build()
        return try {
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body.string()
                parseSimpMusicResponseJson(body, durationSec)
            }
        } catch (e: Exception) {
            Log.d(TAG, "SimpMusic lyrics lookup skipped/failed for $cleanId: ${e.message}")
            null
        }
    }

    fun fetchKuGouLyrics(artist: String, title: String, durationMs: Long): LyricsData? {
        val keyword = listOf(artist.trim(), title.trim()).filter { it.isNotBlank() }.joinToString(" - ")
        if (keyword.isBlank()) return null
        val encodedKeyword = runCatching { URLEncoder.encode(keyword, "UTF-8") }.getOrNull() ?: return null
        val safeDurationMs = durationMs.coerceAtLeast(0L)
        val searchUrl = buildString {
            append("https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=")
            append(encodedKeyword)
            if (safeDurationMs > 0L) {
                append("&duration=").append(safeDurationMs)
            }
        }
        val searchReq = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", "VYBE/${BuildConfig.VERSION_NAME} (Android)")
            .header("Accept", "application/json")
            .build()
        return try {
            val (id, accessKey) = client.newCall(searchReq).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body.string()
                parseKuGouSearchCandidateIdAndKey(body, safeDurationMs)
            } ?: return null

            val downloadUrl =
                "https://lyrics.kugou.com/download?ver=1&client=pc&id=${URLEncoder.encode(id, "UTF-8")}" +
                    "&accesskey=${URLEncoder.encode(accessKey, "UTF-8")}&fmt=lrc&charset=utf8"
            val downloadReq = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", "VYBE/${BuildConfig.VERSION_NAME} (Android)")
                .header("Accept", "application/json")
                .build()
            client.newCall(downloadReq).execute().use { dlResponse ->
                if (!dlResponse.isSuccessful) return null
                decodeKuGouDownloadJson(dlResponse.body.string())
            }
        } catch (e: Exception) {
            Log.d(TAG, "KuGou lyrics lookup skipped/failed for $keyword: ${e.message}")
            null
        }
    }

    internal fun parseNetEaseSearchSongId(searchJson: String, targetDurationMs: Long): Long? {
        if (searchJson.isBlank()) return null
        val root = parseJsonObjectOrNull(searchJson) ?: return null
        val songs = root.get("result")
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?.get("songs")
            ?.takeIf { it.isJsonArray }?.asJsonArray
            ?: return null
        if (songs.size() == 0) return null

        var bestId: Long? = null
        var bestDiff = Long.MAX_VALUE
        for (elem in songs) {
            val item = elem?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val id = item.optLongOrNull("id")?.takeIf { it > 0L } ?: continue
            val dur = item.optLongOrNull("duration") ?: 0L
            val diff = if (targetDurationMs > 0L && dur > 0L) abs(dur - targetDurationMs) else 15_000L
            if (targetDurationMs > 0L && dur > 0L && diff > 8_000L) continue
            if (diff < bestDiff) {
                bestDiff = diff
                bestId = id
            }
        }
        return bestId
    }

    internal fun parseNetEaseLyricJson(lyricJson: String): LyricsData? {
        if (lyricJson.isBlank()) return null
        val root = parseJsonObjectOrNull(lyricJson) ?: return null
        val raw = root.get("lrc")
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?.optStringOrNull("lyric")
            ?.replace("\r\n", "\n")
            ?.replace("\r", "\n")
            ?.trim()
            ?: return null
        if (raw.isBlank()) return null
        val isSynced = LyricsParser.isValidLrcFormat(raw) || SYNCED_LINE_REGEX.containsMatchIn(raw)
        return if (isSynced) {
            LyricsData(
                plainLyrics = stripLrcTimestamps(raw),
                syncedLyrics = raw,
                wordByWordLyrics = null,
                source = "NetEase"
            )
        } else {
            LyricsData(
                plainLyrics = raw,
                syncedLyrics = null,
                wordByWordLyrics = null,
                source = "NetEase"
            )
        }
    }

    fun fetchNetEaseLyrics(artist: String, title: String, durationMs: Long): LyricsData? {
        val keyword = listOf(title.trim(), artist.trim()).filter { it.isNotBlank() }.joinToString(" ")
        if (keyword.isBlank()) return null
        val encoded = runCatching { URLEncoder.encode(keyword, "UTF-8") }.getOrNull() ?: return null
        val searchReq = Request.Builder()
            .url("https://music.163.com/api/search/get?type=1&limit=6&s=$encoded")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            .header("Referer", "https://music.163.com/")
            .header("Accept", "application/json")
            .build()
        return try {
            val songId = client.newCall(searchReq).execute().use { response ->
                if (!response.isSuccessful) return null
                parseNetEaseSearchSongId(response.body.string(), durationMs.coerceAtLeast(0L))
            } ?: return null

            val lyricReq = Request.Builder()
                .url("https://music.163.com/api/song/lyric?id=$songId&lv=1&tv=-1")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                .header("Referer", "https://music.163.com/")
                .header("Accept", "application/json")
                .build()
            client.newCall(lyricReq).execute().use { response ->
                if (!response.isSuccessful) return null
                parseNetEaseLyricJson(response.body.string())
            }
        } catch (e: Exception) {
            Log.d(TAG, "NetEase lyrics lookup skipped/failed for $keyword: ${e.message}")
            null
        }
    }

    private fun stripLrcTimestamps(lrc: String): String =
        lrc.lineSequence()
            .map { line ->
                line.replace(Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?]"), "")
                    .replace(Regex("<\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?>"), "")
                    .trim()
            }
            .filter {
                it.isNotBlank() &&
                    !it.matches(Regex("^\\[(?:ar|ti|al|by|offset|re|ve|length):.*]$", RegexOption.IGNORE_CASE))
            }
            .joinToString("\n")
}
