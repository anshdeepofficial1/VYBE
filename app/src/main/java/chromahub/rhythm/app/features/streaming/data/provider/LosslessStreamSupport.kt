/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.data.provider

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max

/**
 * Parses the mandatory FLAC STREAMINFO block from the opening bytes of a stream so VYBE only
 * hands ExoPlayer genuine, non-HTML FLAC audio with matching track duration and accurate telemetry.
 */
data class FlacStreamInfo(
    val sampleRateHz: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val totalSamples: Long
) {
    val durationSeconds: Double
        get() = if (sampleRateHz > 0 && totalSamples > 0L) totalSamples.toDouble() / sampleRateHz else 0.0

    fun matchesDuration(expectedDurationMs: Long): Boolean {
        if (expectedDurationMs <= 0L || totalSamples <= 0L || sampleRateHz <= 0) return true
        val expectedSeconds = expectedDurationMs / 1000.0
        val toleranceSeconds = max(MIN_DURATION_TOLERANCE_SECONDS, expectedSeconds * DURATION_TOLERANCE_RATIO)
        return abs(durationSeconds - expectedSeconds) <= toleranceSeconds
    }

    fun estimateBitrateBps(contentLengthBytes: Long?): Int {
        val dur = durationSeconds
        if (contentLengthBytes != null && contentLengthBytes > 0L && dur > 1.0) {
            return ((contentLengthBytes * 8.0) / dur).toInt().coerceAtLeast(320_000)
        }
        return (sampleRateHz.toLong() * bitsPerSample * channels * 65L / 100L)
            .toInt()
            .coerceAtLeast(700_000)
    }

    companion object {
        private const val HEADER_BYTES = 42
        private const val STREAMINFO_TYPE = 0
        private const val STREAMINFO_LENGTH = 34
        private const val MAX_SAMPLE_RATE_HZ = 655_350
        private const val MIN_DURATION_TOLERANCE_SECONDS = 8.0
        private const val DURATION_TOLERANCE_RATIO = 0.06
        private val FLAC_MAGIC = "fLaC".toByteArray(Charsets.US_ASCII)

        fun parse(bytes: ByteArray): FlacStreamInfo? {
            if (bytes.size < HEADER_BYTES) return null
            if (!bytes.copyOfRange(0, 4).contentEquals(FLAC_MAGIC)) return null
            if ((u(bytes, 4) and 0x7F) != STREAMINFO_TYPE) return null
            val blockLength = (u(bytes, 5) shl 16) or (u(bytes, 6) shl 8) or u(bytes, 7)
            if (blockLength != STREAMINFO_LENGTH) return null
            val sampleRate = (u(bytes, 18) shl 12) or (u(bytes, 19) shl 4) or (u(bytes, 20) ushr 4)
            val channels = ((u(bytes, 20) ushr 1) and 0x07) + 1
            val bitsPerSample = (((u(bytes, 20) and 0x01) shl 4) or (u(bytes, 21) ushr 4)) + 1
            val totalSamples = ((u(bytes, 21) and 0x0F).toLong() shl 32) or
                (u(bytes, 22).toLong() shl 24) or
                (u(bytes, 23).toLong() shl 16) or
                (u(bytes, 24).toLong() shl 8) or
                u(bytes, 25).toLong()
            if (sampleRate !in 1..MAX_SAMPLE_RATE_HZ) return null
            if (bitsPerSample < 4) return null
            return FlacStreamInfo(
                sampleRateHz = sampleRate,
                channels = channels,
                bitsPerSample = bitsPerSample,
                totalSamples = totalSamples
            )
        }

        private fun u(bytes: ByteArray, index: Int): Int = bytes[index].toInt() and 0xFF
    }
}

/**
 * Verified container metadata obtained from probing the opening bytes of a candidate stream URL.
 */
data class LosslessMediaProbeResult(
    val codec: String,
    val isLossless: Boolean,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val estimatedBitrateBps: Int? = null,
    val contentLengthBytes: Long? = null
)

/**
 * Inspects candidate audio streams before ExoPlayer prepares them so HTML error pages, redirects,
 * and fake lossless wrappers fail early instead of stalling playback.
 */
object LosslessMediaProbe {
    private const val PROBE_RANGE_END = 8_191
    private const val PROBE_READ_LIMIT = 8_192L
    private val CONTENT_RANGE_TOTAL_REGEX = Regex("bytes\\s+\\d+-\\d+/(\\d+)", RegexOption.IGNORE_CASE)

    fun probe(
        client: OkHttpClient,
        url: String,
        expectedDurationMs: Long = 0L,
        requireLossless: Boolean = true,
        userAgent: String = DEFAULT_USER_AGENT
    ): LosslessMediaProbeResult? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "audio/*,application/octet-stream")
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=0-$PROBE_RANGE_END")
            .get()
            .build()

        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful && response.code != 206) return null
            val contentType = response.header("Content-Type").orEmpty()
                .substringBefore(';')
                .trim()
                .lowercase(Locale.ROOT)
            if (
                contentType.contains("text/html") ||
                contentType.contains("application/json") ||
                contentType.contains("application/xml") ||
                contentType.contains("text/plain")
            ) {
                return null
            }

            val totalBytes = parseContentLength(
                contentRange = response.header("Content-Range"),
                contentLength = response.header("Content-Length")
            )

            val source = response.body.source()
            source.request(PROBE_READ_LIMIT)
            val count = minOf(source.buffer.size, PROBE_READ_LIMIT)
            if (count <= 0L) return null
            val bytes = source.buffer.clone().readByteArray(count)
            detectContainer(
                bytes = bytes,
                contentType = contentType,
                totalBytes = totalBytes,
                expectedDurationMs = expectedDurationMs,
                requireLossless = requireLossless
            )
        }
    }

    internal fun detectContainer(
        bytes: ByteArray,
        contentType: String,
        totalBytes: Long? = null,
        expectedDurationMs: Long = 0L,
        requireLossless: Boolean = true
    ): LosslessMediaProbeResult? {
        if (bytes.size >= 4 && bytes.copyOfRange(0, 4).contentEquals("fLaC".toByteArray(Charsets.US_ASCII))) {
            val streamInfo = FlacStreamInfo.parse(bytes)
            if (streamInfo != null && !streamInfo.matchesDuration(expectedDurationMs)) {
                return null
            }
            return LosslessMediaProbeResult(
                codec = "FLAC",
                isLossless = true,
                sampleRateHz = streamInfo?.sampleRateHz,
                bitDepth = streamInfo?.bitsPerSample,
                estimatedBitrateBps = streamInfo?.estimateBitrateBps(totalBytes),
                contentLengthBytes = totalBytes
            )
        }

        if (bytes.size >= 12 &&
            bytes.copyOfRange(0, 4).contentEquals("RIFF".toByteArray(Charsets.US_ASCII)) &&
            bytes.copyOfRange(8, 12).contentEquals("WAVE".toByteArray(Charsets.US_ASCII))
        ) {
            return LosslessMediaProbeResult(codec = "WAV", isLossless = true, contentLengthBytes = totalBytes)
        }

        val ascii = bytes.toString(Charsets.ISO_8859_1)
        if (ascii.contains("ftyp") && ascii.contains("alac", ignoreCase = true)) {
            return LosslessMediaProbeResult(codec = "ALAC", isLossless = true, contentLengthBytes = totalBytes)
        }

        if (requireLossless) return null

        if (ascii.contains("ftyp")) {
            return LosslessMediaProbeResult(codec = "AAC", isLossless = false, contentLengthBytes = totalBytes)
        }
        if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xF0) == 0xF0) {
            return LosslessMediaProbeResult(codec = "AAC", isLossless = false, contentLengthBytes = totalBytes)
        }
        if (bytes.size >= 3 && bytes.copyOfRange(0, 3).contentEquals("ID3".toByteArray(Charsets.US_ASCII))) {
            return LosslessMediaProbeResult(codec = "MP3", isLossless = false, contentLengthBytes = totalBytes)
        }
        if (contentType.startsWith("audio/")) {
            return LosslessMediaProbeResult(
                codec = contentType.substringAfter('/').uppercase(Locale.ROOT),
                isLossless = false,
                contentLengthBytes = totalBytes
            )
        }
        return null
    }

    private fun parseContentLength(contentRange: String?, contentLength: String?): Long? {
        if (!contentRange.isNullOrBlank()) {
            val total = CONTENT_RANGE_TOTAL_REGEX.find(contentRange)?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (total != null && total > 0L) return total
        }
        return contentLength?.toLongOrNull()?.takeIf { it > 0L }
    }

    const val DEFAULT_USER_AGENT = "VYBE/1.0 (Android Audio Client)"
}

/**
 * Host/provider cooldown tracker preventing broken or rate-limited lossless endpoints from adding
 * repeated wait times across a queue.
 */
class ProviderCircuitBreaker(
    private val clock: () -> Long = System::currentTimeMillis
) {
    private data class State(
        val consecutiveFailures: Int = 0,
        val openUntilMs: Long = 0L
    )

    private val states = ConcurrentHashMap<String, State>()

    fun isOpen(key: String): Boolean {
        val state = states[key] ?: return false
        if (state.openUntilMs <= 0L) return false
        return if (clock() >= state.openUntilMs) {
            states.remove(key, state)
            false
        } else {
            true
        }
    }

    fun recordSuccess(key: String) {
        states.remove(key)
    }

    fun recordFailure(key: String, retryAfterHeader: String? = null) {
        val now = clock()
        val prev = states[key]
        val streak = (prev?.consecutiveFailures ?: 0) + 1
        val retryAfterMs = retryAfterHeader?.trim()?.toLongOrNull()
            ?.takeIf { it in 1L..900L }
            ?.times(1_000L)
        val openUntilMs = when {
            retryAfterMs != null -> now + retryAfterMs
            streak == 2 -> now + SHORT_COOLDOWN_MS
            streak >= 3 -> now + LONG_COOLDOWN_MS
            else -> 0L
        }
        states[key] = State(consecutiveFailures = streak, openUntilMs = openUntilMs)
    }

    fun reset(key: String) {
        states.remove(key)
    }

    private companion object {
        const val SHORT_COOLDOWN_MS = 90_000L
        const val LONG_COOLDOWN_MS = 5 * 60_000L
    }
}

/**
 * Shared candidate scorer used across external lossless catalogues so remixes, covers, karaoke, and
 * mismatched editions never substitute for the requested studio track.
 */
object LosslessTrackMatcher {
    private val NON_LETTER_OR_DIGIT = Regex("[^\\p{L}\\p{N}]+")
    private val ARTIST_STOP_WORDS = setOf("the", "and", "feat", "ft", "featuring", "with", "vs", "x", "of")
    private val GENERIC_ARTISTS = setOf(
        "unknown",
        "unknown artist",
        "various",
        "various artists",
        "downloaded track",
        "song",
        "video",
        "ep",
        "single",
        "album",
        "playlist",
        "artist",
        "podcast",
        "episode",
        "n a"
    )
    private val NON_ORIGINAL_BLOCKED_EDITIONS = setOf("karaoke", "tribute", "cover", "instrumental")
    private val FEAT_SUFFIX = Regex("(?i)\\s*[\\(\\[]\\s*(?:feat\\.?|ft\\.?|featuring)\\s+[^\\)\\]]*[\\)\\]]")
    private val NOISE_SUFFIX = Regex("(?i)\\s*[\\(\\[]\\s*(?:official\\s+(?:music\\s+)?(?:video|audio|visualizer)|lyric\\s+video|lyrics|audio|explicit|clean|hd|hq)\\s*[\\)\\]]")
    private val BRACKETED_CONTENT = Regex("\\(([^)]*)\\)|\\[([^]]*)]")
    private val EDITION_KEYWORDS = setOf(
        "remix", "rework", "slowed", "reverb", "sped", "nightcore", "8d",
        "lofi", "lo-fi", "instrumental", "karaoke", "acoustic", "live",
        "cover", "mashup", "unplugged", "acapella", "demo", "commentary"
    )

    data class Candidate(
        val title: String,
        val artist: String,
        val durationSeconds: Long?
    )

    fun isMeaningfulArtist(artist: String): Boolean {
        val normalized = normalize(artist)
        return normalized.isNotBlank() && normalized !in GENERIC_ARTISTS
    }

    fun buildQuery(title: String, artist: String): String {
        val cleanTitle = title.replace(BRACKETED_CONTENT, " ").replace(Regex("\\s+"), " ").trim()
            .ifBlank { title.trim() }
        val primaryArtist = artist.substringBefore(",").substringBefore("&").trim()
            .takeIf { isMeaningfulArtist(it) }
            .orEmpty()
        return listOf(cleanTitle, primaryArtist).filter { it.isNotBlank() }.joinToString(" ")
    }

    fun score(
        candidate: Candidate,
        wantedTitleRaw: String,
        wantedArtistRaw: String,
        wantedDurationMs: Long
    ): Int {
        val wantedTitle = normalize(cleanTitleForComparison(wantedTitleRaw)).ifBlank { normalize(wantedTitleRaw) }
        val candTitle = normalize(cleanTitleForComparison(candidate.title)).ifBlank { normalize(candidate.title) }
        if (wantedTitle.isBlank() || candTitle.isBlank()) return Int.MIN_VALUE

        val wantedArtist = normalize(wantedArtistRaw)
        val candArtist = normalize(candidate.artist)
        val meaningfulWantedArtist = wantedArtist.isNotBlank() && wantedArtist !in GENERIC_ARTISTS

        if (!meaningfulWantedArtist && wantedDurationMs <= 0L) {
            return Int.MIN_VALUE
        }
        if (meaningfulWantedArtist && !artistsShareIdentity(wantedArtist, candArtist)) {
            return Int.MIN_VALUE
        }

        val wantedEditions = editionTags(wantedTitleRaw)
        val candEditions = editionTags(candidate.title)
        if (wantedEditions.isEmpty() && candEditions.any { it in NON_ORIGINAL_BLOCKED_EDITIONS }) {
            return Int.MIN_VALUE
        }

        var score = when {
            candTitle == wantedTitle -> 120
            candTitle.contains(wantedTitle) || wantedTitle.contains(candTitle) -> 75
            else -> (tokenSimilarity(candTitle, wantedTitle) * 75).toInt()
        }

        val rawArtistSimilarity = tokenSimilarity(candArtist, wantedArtist)
        val artistTokensWanted = meaningfulArtistTokens(wantedArtist)
        val artistTokensCand = meaningfulArtistTokens(candArtist)
        val intersectionCount = artistTokensWanted.intersect(artistTokensCand).size
        val smallerCovered = artistTokensWanted.isNotEmpty() && artistTokensCand.isNotEmpty() &&
            intersectionCount == minOf(artistTokensWanted.size, artistTokensCand.size)
        val effectiveArtistSimilarity = maxOf(
            rawArtistSimilarity,
            if (smallerCovered) 0.85 else 0.0
        )
        score += (effectiveArtistSimilarity * 50).toInt()

        when {
            wantedEditions.isEmpty() && candEditions.isNotEmpty() -> score -= 75
            wantedEditions.isNotEmpty() && candEditions == wantedEditions -> score += 25
            wantedEditions.isNotEmpty() && candEditions.intersect(wantedEditions).isEmpty() -> score -= 70
        }

        val wantedSeconds = if (wantedDurationMs > 10_000L) wantedDurationMs / 1000L else wantedDurationMs
        val candSeconds = candidate.durationSeconds
        if (candSeconds != null && candSeconds > 0L && wantedSeconds > 0L) {
            val delta = abs(candSeconds - wantedSeconds)
            score += when {
                delta <= 2L -> 30
                delta <= 5L -> 15
                delta <= 12L -> 0
                delta <= 25L -> -25
                else -> -75
            }
        }
        return score
    }

    private fun cleanTitleForComparison(title: String): String = title
        .replace(FEAT_SUFFIX, " ")
        .replace(NOISE_SUFFIX, " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun meaningfulArtistTokens(normalizedArtist: String): Set<String> {
        val raw = normalizedArtist.split(' ')
            .filter { it.isNotBlank() && it !in ARTIST_STOP_WORDS }
        return raw.filter { it.length >= 2 }.ifEmpty { raw }.toSet()
    }

    private fun artistsShareIdentity(wantedArtist: String, candArtist: String): Boolean {
        if (candArtist.isBlank()) return false
        if (candArtist == wantedArtist) return true
        val wantedCompact = wantedArtist.replace(" ", "")
        val candCompact = candArtist.replace(" ", "")
        if (wantedCompact.length >= 3 && candCompact.length >= 3 &&
            (candCompact.contains(wantedCompact) || wantedCompact.contains(candCompact))
        ) {
            return true
        }
        val wantedTokens = meaningfulArtistTokens(wantedArtist)
        val candTokens = meaningfulArtistTokens(candArtist)
        return wantedTokens.intersect(candTokens).isNotEmpty()
    }

    fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace("&", " and ")
        .replace(NON_LETTER_OR_DIGIT, " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun tokenSimilarity(left: String, right: String): Double {
        if (left.isBlank() || right.isBlank()) return 0.0
        val a = left.split(' ').filter { it.isNotBlank() }.toSet()
        val b = right.split(' ').filter { it.isNotBlank() }.toSet()
        if (a.isEmpty() || b.isEmpty()) return 0.0
        return a.intersect(b).size.toDouble() / a.union(b).size.coerceAtLeast(1)
    }

    private fun editionTags(title: String): Set<String> {
        val lower = title.lowercase(Locale.ROOT)
        return EDITION_KEYWORDS.filterTo(linkedSetOf()) { keyword ->
            Regex("\\b${Regex.escape(keyword)}\\b").containsMatchIn(lower)
        }
    }

    const val MIN_ACCEPT_SCORE = 110
}
