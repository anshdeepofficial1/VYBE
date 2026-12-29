/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.network

import android.content.Context
import android.util.Log
import chromahub.rhythm.app.network.RhythmLyricsLine
import chromahub.rhythm.app.network.RhythmLyricsWord
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.GeminiRomanizationMode
import chromahub.rhythm.app.shared.data.model.LyricsData
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Optional BYOK (Bring Your Own Key) Google Gemini AI Engine for VYBE.
 * The app works 100% normally without an API key; when a user provides their own
 * Google AI Studio Gemini API key, VYBE unlocks:
 * 1) Script Conversion / Romanization (Hinglish or English phonetic Latin — NEVER translates).
 * 2) Song Story & Vibe ("Music DNA" summary, inspired by Echo Music).
 * 3) AI Mood DJ (turn any vibe prompt into song suggestions to search & queue).
 *
 * Uses the stable Gemini Interactions API (`POST /v1/interactions`) with `gemini-3.5-flash-lite`
 * and `store: false` so requests are fast, low-cost, and never retained on Google's servers.
 * API keys are never logged.
 */
object VybeAiEngine {
    private const val TAG = "VybeAiEngine"
    private const val GEMINI_ENDPOINT = "https://generativelanguage.googleapis.com/v1/interactions"
    private const val GEMINI_MODEL = "gemini-3.5-flash-lite"
    private const val CACHE_DIR_NAME = "vybe_gemini_cache"
    private const val MAX_LINES_PER_CHUNK = 80

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val LRC_TAG_PREFIX_REGEX = Regex("^((?:\\[\\d{1,3}:\\d{2}(?:[.:]\\d{0,3})?])+)(.*)$")
    private val LRC_METADATA_REGEX = Regex("^\\[(ar|ti|al|by|offset|re|ve|length|id|la|tool|editor|version|v\\d+):.*]$", RegexOption.IGNORE_CASE)
    private val gson = Gson()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val _convertedByKey = MutableStateFlow<Map<String, LyricsData>>(emptyMap())
    val convertedByKey: StateFlow<Map<String, LyricsData>> = _convertedByKey.asStateFlow()

    private val _activeKeys = MutableStateFlow<Set<String>>(emptySet())
    val activeKeys: StateFlow<Set<String>> = _activeKeys.asStateFlow()

    private val _convertingKeys = MutableStateFlow<Set<String>>(emptySet())
    val convertingKeys: StateFlow<Set<String>> = _convertingKeys.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun maskApiKey(rawKey: String): String {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.length <= 8) {
            "••••"
        } else {
            "${trimmed.take(4)}••••${trimmed.takeLast(4)}"
        }
    }

    fun isNonLatinText(text: String): Boolean {
        for (ch in text) {
            if (!ch.isLetter()) continue
            val script = Character.UnicodeScript.of(ch.code)
            if (script != Character.UnicodeScript.LATIN &&
                script != Character.UnicodeScript.COMMON &&
                script != Character.UnicodeScript.INHERITED
            ) {
                return true
            }
        }
        return false
    }

    fun needsRomanization(lyrics: LyricsData?): Boolean {
        if (lyrics == null || lyrics.isErrorMessage()) return false
        val synced = lyrics.syncedLyrics.orEmpty()
        val plain = lyrics.plainLyrics.orEmpty()
        val wbw = lyrics.wordByWordLyrics.orEmpty()
        return isNonLatinText(synced) || isNonLatinText(plain) || isNonLatinText(wbw)
    }

    fun computeFingerprint(lyrics: LyricsData?, mode: GeminiRomanizationMode): String {
        if (lyrics == null) return ""
        val raw = "${mode.name}|${lyrics.syncedLyrics.orEmpty()}|${lyrics.plainLyrics.orEmpty()}|${lyrics.wordByWordLyrics.orEmpty()}"
        return sha256(raw)
    }

    fun clearError() {
        _lastError.value = null
    }

    fun isActiveFor(lyrics: LyricsData?, mode: GeminiRomanizationMode): Boolean {
        val key = computeFingerprint(lyrics, mode)
        return key.isNotEmpty() && key in _activeKeys.value && key in _convertedByKey.value
    }

    fun isConvertingFor(lyrics: LyricsData?, mode: GeminiRomanizationMode): Boolean {
        val key = computeFingerprint(lyrics, mode)
        return key.isNotEmpty() && key in _convertingKeys.value
    }

    fun deactivateFor(lyrics: LyricsData?, mode: GeminiRomanizationMode) {
        val key = computeFingerprint(lyrics, mode)
        if (key.isEmpty()) return
        _activeKeys.update { it - key }
    }

    /**
     * Resolves cached/active converted lyrics synchronously if toggled on for [original].
     */
    fun getCachedActiveLyrics(
        context: Context,
        original: LyricsData?,
        mode: GeminiRomanizationMode
    ): LyricsData? {
        if (original == null || original.isErrorMessage()) return original
        val key = computeFingerprint(original, mode)
        if (key.isEmpty() || key !in _activeKeys.value) return original
        _convertedByKey.value[key]?.let { return it }
        val disk = readDiskCachedLyrics(context, key)
        if (disk != null) {
            _convertedByKey.update { it + (key to disk) }
            return disk
        }
        return original
    }

    suspend fun toggleOrConvertLyrics(
        context: Context,
        original: LyricsData,
        songTitle: String?,
        artist: String?,
        forceActivate: Boolean = false
    ): Result<Boolean> {
        val settings = AppSettings.getInstance(context)
        val mode = settings.geminiLyricsMode.value
        val key = computeFingerprint(original, mode)
        if (key.isEmpty()) return Result.failure(IllegalArgumentException("No lyrics available to convert."))

        // If already active and not forcing activation, toggle back to original script instantly.
        if (!forceActivate && key in _activeKeys.value) {
            _activeKeys.update { it - key }
            return Result.success(false)
        }

        // Reuse memory or disk cache immediately without spending quota.
        _convertedByKey.value[key]?.let {
            _activeKeys.update { prev -> prev + key }
            _lastError.value = null
            return Result.success(true)
        }
        readDiskCachedLyrics(context, key)?.let { cached ->
            _convertedByKey.update { prev -> prev + (key to cached) }
            _activeKeys.update { prev -> prev + key }
            _lastError.value = null
            return Result.success(true)
        }

        val apiKey = settings.geminiLyricsApiKey.value.trim()
        if (apiKey.isEmpty()) {
            val msg = "Add your Google Gemini API key in Lyrics Settings first."
            _lastError.value = msg
            return Result.failure(IllegalStateException(msg))
        }
        if (!needsRomanization(original)) {
            val msg = "These lyrics are already in readable Latin script."
            _lastError.value = msg
            return Result.failure(IllegalStateException(msg))
        }
        if (key in _convertingKeys.value) {
            return Result.success(true)
        }

        _convertingKeys.update { it + key }
        _lastError.value = null
        return try {
            val result = romanizeLyrics(
                context = context,
                original = original,
                apiKey = apiKey,
                mode = mode,
                songTitle = songTitle,
                artist = artist
            )
            result.fold(
                onSuccess = { converted ->
                    _convertedByKey.update { it + (key to converted) }
                    _activeKeys.update { it + key }
                    writeDiskCachedLyrics(context, key, converted)
                    Result.success(true)
                },
                onFailure = { err ->
                    _lastError.value = err.message ?: "AI script conversion failed."
                    Result.failure(err)
                }
            )
        } finally {
            _convertingKeys.update { it - key }
        }
    }

    suspend fun romanizeLyrics(
        context: Context,
        original: LyricsData,
        apiKey: String,
        mode: GeminiRomanizationMode,
        songTitle: String? = null,
        artist: String? = null
    ): Result<LyricsData> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key is empty."))
        }

        val key = computeFingerprint(original, mode)
        readDiskCachedLyrics(context, key)?.let { return@withContext Result.success(it) }

        val uniqueLines = collectUniqueNonLatinLines(original)
        if (uniqueLines.isEmpty()) {
            return@withContext Result.success(original)
        }

        val styleRule = when (mode) {
            GeminiRomanizationMode.HINGLISH ->
                "Transliterate into natural Hinglish / casual Romanized Latin script matching how native listeners read and sing the exact words (for example: Punjabi 'ਤੂੰ ਮੇਰੀ ਜ਼ਿੰਦਗੀ' -> 'Tu meri zindagi', Hindi 'तुम ही हो' -> 'Tum hi ho'). DO NOT translate the meaning into English — ONLY convert the writing script."
            GeminiRomanizationMode.PHONETIC_ENGLISH ->
                "Transliterate into clean, easy-to-read English phonetic spelling showing exact sung pronunciation (keeping the exact sung words in readable Latin letters). DO NOT translate the meaning into English — ONLY convert the writing script."
            GeminiRomanizationMode.DUAL_BILINGUAL ->
                "Transliterate into natural Hinglish / casual Romanized Latin script matching the exact sung words (for example: Punjabi 'ਤੂੰ ਮੇਰੀ ਜ਼ਿੰਦਗੀ' -> 'Tu meri zindagi'). DO NOT translate meaning — ONLY convert the writing script."
            GeminiRomanizationMode.MEANING_TRANSLATION ->
                "Translate each lyric line naturally into clear, poetic English preserving the song's emotion and meaning."
        }
        val trackHint = listOfNotNull(
            songTitle?.takeIf { it.isNotBlank() }?.let { "Title: $it" },
            artist?.takeIf { it.isNotBlank() }?.let { "Artist: $it" }
        ).joinToString(", ")

        val systemInstruction = buildString {
            append("You are a precise lyrics conversion engine. ")
            append(styleRule)
            append(" CRITICAL RULES: ")
            append("1) Preserve punctuation, spacing, ad-libs, and any already-English lines verbatim when transliterating. ")
            append("2) Input is a JSON array of lyric strings. Return ONLY a valid JSON array of strings of the EXACT same length, in the exact same order, with no markdown commentary.")
        }

        val lineMap = LinkedHashMap<String, String>(uniqueLines.size)
        val chunks = uniqueLines.chunked(MAX_LINES_PER_CHUNK)
        for (chunk in chunks) {
            val inputJson = JsonArray().apply { chunk.forEach { add(it) } }
            val prompt = buildString {
                if (trackHint.isNotBlank()) append("Song context ($trackHint).\n")
                append("Convert each lyric line below (same count = ${chunk.size}):\n")
                append(inputJson.toString())
            }
            val responseText = callGeminiInteractions(
                apiKey = cleanKey,
                systemInstruction = systemInstruction,
                input = prompt
            ).getOrElse { return@withContext Result.failure(it) }

            val parsedArray = parseJsonStringArray(responseText)
            if (parsedArray == null || parsedArray.size != chunk.size) {
                Log.w(TAG, "Gemini returned mismatched array length: expected=${chunk.size}, got=${parsedArray?.size}")
                return@withContext Result.failure(
                    IllegalStateException("AI returned an unexpected format. Please try again.")
                )
            }
            chunk.forEachIndexed { idx, srcLine ->
                val converted = parsedArray[idx].trim()
                if (converted.isNotEmpty()) {
                    lineMap[srcLine] = converted
                }
            }
        }

        val isDualLine = mode == GeminiRomanizationMode.DUAL_BILINGUAL
        val convertedSynced = original.syncedLyrics?.let { applyLineMappingToLrc(it, lineMap, dualLine = isDualLine) }
        val convertedPlain = original.plainLyrics?.let { applyLineMappingToPlain(it, lineMap, dualLine = isDualLine) }
        val convertedWbw = if (isDualLine) {
            // Word-by-word views render single lines cleanly, so fall back to dual-line synced LRC when DUAL_BILINGUAL is selected.
            null
        } else {
            original.wordByWordLyrics?.let { applyLineMappingToWordByWordJson(it, lineMap) }
        }
        val label = "${mode.shortLabel} AI"
        val sourceLabel = listOfNotNull(original.source?.takeIf { it.isNotBlank() }, label).joinToString(" • ")

        Result.success(
            original.copy(
                plainLyrics = convertedPlain,
                syncedLyrics = convertedSynced,
                wordByWordLyrics = convertedWbw,
                source = sourceLabel
            )
        )
    }

    suspend fun fetchListeningInsight(
        totalSongsPlayed: Int,
        totalMinutes: Long,
        topArtists: List<String>,
        topTracks: List<String>,
        apiKey: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Add your Google Gemini API key in Labs first."))
        }
        val systemInstruction =
            "You are VYBE AI Listening Recap (like Echo Brain / Spotify Wrapped insights). " +
                "Give a warm, energetic 4-bullet summary starting with '• ': Your Vibe Persona, Top Taste Pattern, One Hidden Recommendation Direction, Next Mood to Try. Keep total length under 95 words."
        val prompt = buildString {
            append("Listening stats: $totalSongsPlayed songs played, $totalMinutes minutes listened.\n")
            if (topArtists.isNotEmpty()) append("Top artists: ${topArtists.take(6).joinToString(", ")}\n")
            if (topTracks.isNotEmpty()) append("Top tracks: ${topTracks.take(6).joinToString(", ")}")
        }
        callGeminiInteractions(cleanKey, systemInstruction, prompt)
    }

    suspend fun fetchSmartEqAdvice(
        userRequest: String,
        apiKey: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanReq = userRequest.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Add your Google Gemini API key in Labs first."))
        }
        if (cleanReq.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Describe your headphones, genre, or sound preference first."))
        }
        val systemInstruction =
            "You are VYBE Smart EQ Advisor. Return concise 10-band equalizer settings (31Hz, 62Hz, 125Hz, 250Hz, 500Hz, 1kHz, 2kHz, 4kHz, 8kHz, 16kHz in dB between -6 and +6) plus one brief Bass/Clarity tip. Keep total response under 110 words."
        callGeminiInteractions(cleanKey, systemInstruction, "Setup/preference: $cleanReq")
    }

    fun getCacheSizeBytes(context: Context): Long {
        val dir = cacheDir(context)
        return dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    fun clearCache(context: Context) {
        runCatching {
            cacheDir(context).listFiles()?.forEach { it.delete() }
        }
        _convertedByKey.value = emptyMap()
        _activeKeys.value = emptySet()
        _lastError.value = null
    }

    suspend fun fetchSongVibeSummary(
        context: Context,
        songTitle: String,
        artist: String,
        lyricsSnippet: String?,
        apiKey: String,
        mode: GeminiRomanizationMode
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Add your Google Gemini API key first."))
        }
        val cacheKey = sha256("dna|${mode.name}|$songTitle|$artist")
        val cacheFile = File(cacheDir(context), "dna_$cacheKey.txt")
        if (cacheFile.exists()) {
            runCatching { cacheFile.readText() }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
                return@withContext Result.success(it)
            }
        }

        val languageInstruction = if (mode == GeminiRomanizationMode.HINGLISH) {
            "Write in clean, friendly Hinglish/simple English."
        } else {
            "Write in clear, concise English."
        }
        val systemInstruction =
            "You are VYBE Music DNA, a concise music companion. $languageInstruction " +
                "Return exactly 4 short bullet points starting with '• ': Theme & Meaning, Mood & Energy, Sound & Vibe, Best Moment to Listen. Keep total length under 95 words."
        val snippet = lyricsSnippet.orEmpty().lineSequence().take(12).joinToString(" / ").take(450)
        val prompt = buildString {
            append("Song: $songTitle\nArtist: $artist")
            if (snippet.isNotBlank()) append("\nLyrics excerpt: $snippet")
        }

        val result = callGeminiInteractions(cleanKey, systemInstruction, prompt)
        result.onSuccess { summary ->
            runCatching { cacheFile.writeText(summary.trim()) }
        }
        result.map { it.trim() }
    }

    data class AiCuratedFeedPlan(
        val headline: String,
        val reason: String,
        val queries: List<String>,
        val sectionOrder: List<String>,
        val generatedAtMs: Long
    )

    private const val FEED_CACHE_TTL_MS = 6L * 60L * 60L * 1000L

    fun getCachedFeedPlan(context: Context): AiCuratedFeedPlan? {
        val file = File(cacheDir(context), "ai_feed_plan.json")
        if (!file.exists()) return null
        return runCatching {
            val plan = gson.fromJson(file.readText(), AiCuratedFeedPlan::class.java)
            plan?.takeIf { it.headline.isNotBlank() && it.queries.isNotEmpty() }
        }.getOrNull()
    }

    internal fun parseCuratedFeedPlan(raw: String, nowMs: Long = System.currentTimeMillis()): AiCuratedFeedPlan? {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val startIdx = cleaned.indexOf('{')
        val endIdx = cleaned.lastIndexOf('}')
        if (startIdx < 0 || endIdx <= startIdx) return null
        val obj = runCatching { JsonParser.parseString(cleaned.substring(startIdx, endIdx + 1)) }
            .getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return null

        val headline = obj.get("headline")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            .ifBlank { "Made for Your Vibe" }
        val reason = obj.get("reason")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            .ifBlank { "Curated from your recent listening taste" }

        fun readStringList(key: String): List<String> =
            obj.get(key)?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { elem ->
                    elem?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
                }
                ?.distinct()
                .orEmpty()

        val queries = readStringList("queries").take(4)
        if (queries.isEmpty()) return null
        val sectionOrder = readStringList("sectionOrder").take(12)
        return AiCuratedFeedPlan(
            headline = headline.take(48),
            reason = reason.take(140),
            queries = queries,
            sectionOrder = sectionOrder,
            generatedAtMs = nowMs
        )
    }

    /**
     * Analyzes the user's on-device listening taste (top/recent artists, liked/recent tracks)
     * and returns a personalized Home feed plan using the user's own Gemini API key.
     * Cached on disk for 6 hours to avoid burning API quota on every app launch.
     */
    suspend fun curatePersonalizedFeed(
        context: Context,
        topArtists: List<String>,
        recentTracks: List<String>,
        availableSectionTitles: List<String>,
        apiKey: String,
        forceRefresh: Boolean = false
    ): Result<AiCuratedFeedPlan> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Add your Google Gemini API key first."))
        }
        if (topArtists.isEmpty() && recentTracks.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Play a few songs first so AI can learn your taste."))
        }

        val tasteSignature = sha256(
            (topArtists.take(8) + recentTracks.take(10) + availableSectionTitles.take(12)).joinToString("|")
        )
        val cacheFile = File(cacheDir(context), "ai_feed_plan.json")
        val sigFile = File(cacheDir(context), "ai_feed_sig.txt")
        if (!forceRefresh && cacheFile.exists() && sigFile.exists()) {
            val cachedSig = runCatching { sigFile.readText().trim() }.getOrNull()
            val cachedPlan = getCachedFeedPlan(context)
            if (cachedPlan != null &&
                cachedSig == tasteSignature &&
                (System.currentTimeMillis() - cachedPlan.generatedAtMs) < FEED_CACHE_TTL_MS
            ) {
                return@withContext Result.success(cachedPlan)
            }
        }

        val systemInstruction =
            "You are VYBE AI Home Feed Curator. Study the listener's recent artists and tracks, then design a custom Home feed. " +
                "Return ONLY valid JSON with exact keys: " +
                "{\"headline\":\"3-6 word catchy vibe title\",\"reason\":\"one short friendly sentence\",\"queries\":[\"3-4 specific music search queries matching taste and introducing fresh adjacent tracks\"],\"sectionOrder\":[\"matching section titles from availableSections ordered best-first\"]}. " +
                "No markdown fences, no commentary."

        val prompt = buildString {
            if (topArtists.isNotEmpty()) append("Top artists: ${topArtists.take(10).joinToString(", ")}\n")
            if (recentTracks.isNotEmpty()) append("Recent/liked tracks: ${recentTracks.take(12).joinToString(", ")}\n")
            if (availableSectionTitles.isNotEmpty()) append("availableSections: ${availableSectionTitles.take(14).joinToString(" | ")}")
        }

        val raw = callGeminiInteractions(cleanKey, systemInstruction, prompt)
            .getOrElse { return@withContext Result.failure(it) }
        val plan = parseCuratedFeedPlan(raw)
            ?: return@withContext Result.failure(IllegalStateException("Could not parse AI feed plan."))

        runCatching {
            cacheFile.writeText(gson.toJson(plan))
            sigFile.writeText(tasteSignature)
        }
        Result.success(plan)
    }

    suspend fun suggestTracksForMood(
        moodPrompt: String,
        apiKey: String
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanPrompt = moodPrompt.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Add your Google Gemini API key first."))
        }
        if (cleanPrompt.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Describe a mood or vibe first."))
        }

        val systemInstruction =
            "You are VYBE AI Mood DJ. Recommend 8 real, popular songs matching the user's mood, language, or scenario. " +
                "Return ONLY a valid JSON array of 8 strings formatted strictly as 'Song Title - Artist'. No markdown, no numbering, no extra text."
        val responseText = callGeminiInteractions(cleanKey, systemInstruction, "Mood / vibe request: $cleanPrompt")
            .getOrElse { return@withContext Result.failure(it) }
        val parsed = parseJsonStringArray(responseText)
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
        if (parsed.isNullOrEmpty()) {
            Result.failure(IllegalStateException("Could not parse AI playlist suggestions. Please try again."))
        } else {
            Result.success(parsed.take(12))
        }
    }

    suspend fun testApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Please enter your Gemini API key."))
        }
        callGeminiInteractions(
            apiKey = cleanKey,
            systemInstruction = "Reply with only OK.",
            input = "Ping"
        ).map { "Gemini key verified ($GEMINI_MODEL)" }
    }

    private fun callGeminiInteractions(
        apiKey: String,
        systemInstruction: String,
        input: String
    ): Result<String> {
        val bodyJson = JsonObject().apply {
            addProperty("model", GEMINI_MODEL)
            addProperty("store", false)
            addProperty("system_instruction", systemInstruction)
            addProperty("input", input)
        }
        val req = Request.Builder()
            .url(GEMINI_ENDPOINT)
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            client.newCall(req).execute().use { response ->
                val rawBody = response.body.string()
                if (!response.isSuccessful) {
                    val userError = when (response.code) {
                        400 -> "Gemini request rejected (check your API key format)."
                        401, 403 -> "Invalid or unauthorized Gemini API key."
                        429 -> "Gemini quota/rate limit reached. Wait a moment and retry."
                        404 -> "Gemini model unavailable on this API key."
                        else -> "Gemini API error (HTTP ${response.code})."
                    }
                    Log.w(TAG, "Gemini HTTP ${response.code}")
                    return Result.failure(IllegalStateException(userError))
                }
                val text = extractTextFromInteractionsResponse(rawBody)
                if (text.isNullOrBlank()) {
                    Result.failure(IllegalStateException("Gemini returned an empty response."))
                } else {
                    Result.success(text.trim())
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gemini network call failed: ${e.javaClass.simpleName}")
            Result.failure(IllegalStateException("Network error contacting Gemini API."))
        }
    }

    internal fun extractTextFromInteractionsResponse(jsonBody: String): String? {
        if (jsonBody.isBlank()) return null
        val root = runCatching { JsonParser.parseString(jsonBody) }
            .getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return null

        // Preferred convenience field: outputs[last].text
        root.get("outputs")?.takeIf { it.isJsonArray }?.asJsonArray?.let { outputs ->
            for (i in outputs.size() - 1 downTo 0) {
                val obj = outputs[i]?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val text = obj.get("text")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                if (!text.isNullOrBlank()) return text
            }
        }

        // Canonical steps fallback: trailing model_output step content text parts
        root.get("steps")?.takeIf { it.isJsonArray }?.asJsonArray?.let { steps ->
            for (i in steps.size() - 1 downTo 0) {
                val step = steps[i]?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val type = step.get("type")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                if (type != null && type != "model_output") continue
                val content = step.get("content")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                val combined = buildString {
                    for (partElem in content) {
                        val part = partElem?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                        val partText = part.get("text")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                        if (!partText.isNullOrEmpty()) append(partText)
                    }
                }
                if (combined.isNotBlank()) return combined
            }
        }

        return null
    }

    internal fun parseJsonStringArray(raw: String): List<String>? {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val startIdx = cleaned.indexOf('[')
        val endIdx = cleaned.lastIndexOf(']')
        if (startIdx < 0 || endIdx <= startIdx) return null
        val jsonSlice = cleaned.substring(startIdx, endIdx + 1)
        val array = runCatching { JsonParser.parseString(jsonSlice) }
            .getOrNull()?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        return buildList(array.size()) {
            for (elem in array) {
                if (elem != null && !elem.isJsonNull && elem.isJsonPrimitive) {
                    add(elem.asString)
                } else {
                    add("")
                }
            }
        }
    }

    private fun collectUniqueNonLatinLines(original: LyricsData): List<String> {
        val unique = LinkedHashSet<String>()
        original.syncedLyrics?.lineSequence()?.forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || LRC_METADATA_REGEX.matches(trimmed)) return@forEach
            val match = LRC_TAG_PREFIX_REGEX.matchEntire(trimmed)
            val content = (match?.groupValues?.get(2) ?: trimmed).trim()
            if (content.isNotEmpty() && isNonLatinText(content)) {
                unique.add(content)
            }
        }
        original.plainLyrics?.lineSequence()?.forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isNotEmpty() && isNonLatinText(trimmed)) {
                unique.add(trimmed)
            }
        }
        original.wordByWordLyrics?.takeIf { it.isNotBlank() }?.let { json ->
            val listType = object : TypeToken<List<RhythmLyricsLine>>() {}.type
            runCatching { gson.fromJson<List<RhythmLyricsLine>>(json, listType) }.getOrNull()?.forEach { line ->
                val joined = line.text.orEmpty().buildJoinedLineText()
                if (joined.isNotEmpty() && isNonLatinText(joined)) {
                    unique.add(joined)
                }
            }
        }
        return unique.toList()
    }

    internal fun applyLineMappingToLrc(lrc: String, lineMap: Map<String, String>, dualLine: Boolean = false): String {
        if (lrc.isBlank() || lineMap.isEmpty()) return lrc
        return lrc.replace("\r\n", "\n").replace("\r", "\n").lines().joinToString("\n") { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || LRC_METADATA_REGEX.matches(trimmed)) return@joinToString rawLine
            val match = LRC_TAG_PREFIX_REGEX.matchEntire(trimmed)
            if (match != null) {
                val timestamps = match.groupValues[1]
                val content = match.groupValues[2].trim()
                val mapped = lineMap[content]
                if (mapped != null) {
                    if (dualLine) "$timestamps$content\n$mapped" else "$timestamps$mapped"
                } else rawLine
            } else {
                val mapped = lineMap[trimmed]
                if (mapped != null) {
                    if (dualLine) "$trimmed\n$mapped" else mapped
                } else rawLine
            }
        }
    }

    internal fun applyLineMappingToPlain(plain: String, lineMap: Map<String, String>, dualLine: Boolean = false): String {
        if (plain.isBlank() || lineMap.isEmpty()) return plain
        return plain.replace("\r\n", "\n").replace("\r", "\n").lines().joinToString("\n") { rawLine ->
            val mapped = lineMap[rawLine.trim()]
            if (mapped != null) {
                if (dualLine) "$rawLine\n$mapped" else mapped
            } else rawLine
        }
    }

    internal fun applyLineMappingToWordByWordJson(json: String, lineMap: Map<String, String>): String {
        if (json.isBlank() || lineMap.isEmpty()) return json
        val listType = object : TypeToken<List<RhythmLyricsLine>>() {}.type
        val parsed = runCatching { gson.fromJson<List<RhythmLyricsLine>>(json, listType) }.getOrNull()
            ?: return json
        val updated = parsed.map { line ->
            val words = line.text.orEmpty()
            val joined = words.buildJoinedLineText()
            val mapped = lineMap[joined] ?: return@map line
            val tokens = mapped.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (tokens.isEmpty() || words.isEmpty()) return@map line
            val startMs = words.minOf { it.timestamp }
            val endMs = maxOf(words.maxOf { it.endtime }, startMs + (tokens.size * 120L))
            val stepMs = ((endMs - startMs).coerceAtLeast(1L)).toFloat() / tokens.size.toFloat()
            val newWords = tokens.mapIndexed { idx, token ->
                val ws = startMs + (idx * stepMs).toLong()
                val we = if (idx == tokens.lastIndex) endMs else startMs + ((idx + 1) * stepMs).toLong()
                RhythmLyricsWord(
                    text = token,
                    part = false,
                    timestamp = ws,
                    endtime = maxOf(we, ws + 40L)
                )
            }
            line.copy(text = newWords)
        }
        return gson.toJson(updated)
    }

    private fun List<RhythmLyricsWord>.buildJoinedLineText(): String {
        val words = this
        return buildString {
            words.forEachIndexed { idx, w ->
                append(w.text)
                if (w.part != true && idx < words.lastIndex) append(' ')
            }
        }.trim()
    }

    private fun cacheDir(context: Context): File =
        File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }

    private fun readDiskCachedLyrics(context: Context, key: String): LyricsData? {
        val file = File(cacheDir(context), "lrc_$key.json")
        if (!file.exists()) return null
        return runCatching { gson.fromJson(file.readText(), LyricsData::class.java) }.getOrNull()
    }

    private fun writeDiskCachedLyrics(context: Context, key: String, lyrics: LyricsData) {
        val file = File(cacheDir(context), "lrc_$key.json")
        runCatching { file.writeText(gson.toJson(lyrics)) }
    }

    private fun sha256(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(24)
    }
}
