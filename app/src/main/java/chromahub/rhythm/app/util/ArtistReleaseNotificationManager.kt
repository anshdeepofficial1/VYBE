/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import chromahub.rhythm.app.R
import chromahub.rhythm.app.activities.MainActivity
import chromahub.rhythm.app.features.streaming.domain.model.StreamingAlbum
import chromahub.rhythm.app.features.streaming.domain.model.StreamingArtist
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.TimeUnit

internal data class ReleaseFilterDecision(
    val toNotify: List<StreamingAlbum>,
    val updatedNotifiedIds: Set<String>,
    val updatedCanonicalKeys: Set<String>,
    val updatedBaselineSeeded: Boolean,
    val updatedLastNotifiedMs: Long,
    val updatedDailyDay: String,
    val updatedDailyCount: Int
)

/**
 * Pure filtering and rate-limiting rules for artist release notifications.
 * Guarantees we never spam old catalog releases, unfollowed/unlistened artists,
 * duplicate IDs across endpoints, or multiple notifications in a short window.
 */
internal object ReleaseNotificationFilter {
    const val MAX_RELEASE_AGE_DAYS: Long = 45L
    const val MAX_FUTURE_SKEW_DAYS: Long = 7L
    const val MAX_NOTIFICATIONS_PER_CHECK: Int = 1
    const val MAX_NOTIFICATIONS_PER_DAY: Int = 2
    val MIN_COOLDOWN_MS: Long = TimeUnit.HOURS.toMillis(6)

    private val GENERIC_ARTIST_NAMES = setOf(
        "unknown",
        "unknown artist",
        "various",
        "various artists",
        "va",
        "compilation",
        "soundtrack",
        "ost",
        "artist",
        "dj",
        "music"
    )

    private val X_COLLAB_REGEX = Regex("""\s+[xX×]\s+""")

    fun normalizeText(value: String): String {
        return value.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun releaseIdOf(release: StreamingAlbum): String {
        return release.id.trim().ifBlank { canonicalReleaseKey(release) }
    }

    fun canonicalReleaseKey(release: StreamingAlbum): String {
        val artist = normalizeText(release.artist)
        val title = normalizeText(release.title)
        return if (artist.isNotBlank() && title.isNotBlank()) {
            "$artist|$title"
        } else {
            release.id.trim().lowercase(Locale.ROOT)
        }
    }

    fun extractNormalizedArtists(artistString: String): Set<String> {
        if (artistString.isBlank()) return emptySet()
        val preSplit = artistString.replace(X_COLLAB_REGEX, ", ")
        val parts = ArtistCollaborationUtils.splitArtistString(preSplit)
            .ifEmpty { listOf(artistString) }
        return parts
            .map { normalizeText(it) }
            .filter { it.length >= 2 && it !in GENERIC_ARTIST_NAMES }
            .toSet()
    }

    fun matchesUserArtist(releaseArtist: String, allowedArtistNames: Set<String>): Boolean {
        if (allowedArtistNames.isEmpty()) return false
        val releaseParts = extractNormalizedArtists(releaseArtist)
        if (releaseParts.isEmpty()) return false

        val allowedParts = allowedArtistNames.flatMapTo(mutableSetOf()) { extractNormalizedArtists(it) }
        if (allowedParts.isEmpty()) return false

        return releaseParts.any { releasePart ->
            if (releasePart in allowedParts) return@any true
            val releaseCanonical = ArtistCollaborationUtils.canonicalArtistQueries(releasePart)
                .map { normalizeText(it) }
                .filter { it.length >= 2 && it !in GENERIC_ARTIST_NAMES }
                .toSet()
            if (releaseCanonical.any { it in allowedParts }) return@any true
            val releaseTokens = releasePart.split(" ").filter { it.isNotBlank() }
            allowedParts.any { allowedPart ->
                val allowedCanonical = ArtistCollaborationUtils.canonicalArtistQueries(allowedPart)
                    .map { normalizeText(it) }
                    .filter { it.length >= 2 && it !in GENERIC_ARTIST_NAMES }
                    .toSet()
                if (releaseCanonical.any { it in allowedCanonical }) return@any true
                if (releaseTokens.size < 2) return@any false
                val allowedTokens = allowedPart.split(" ").filter { it.isNotBlank() }
                allowedTokens.size == releaseTokens.size &&
                    ArtistCollaborationUtils.isEquivalentArtistName(releasePart, allowedPart)
            }
        }
    }

    fun isRecentRelease(
        albumYear: Int?,
        releaseDate: String?,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val oldestAllowed = today.minusDays(MAX_RELEASE_AGE_DAYS)
        val newestAllowed = today.plusDays(MAX_FUTURE_SKEW_DAYS)

        val trimmedDate = releaseDate?.trim().orEmpty()
        if (trimmedDate.isNotEmpty()) {
            val datePrefix = trimmedDate.take(10)
            val parsedFull = runCatching { LocalDate.parse(datePrefix) }.getOrNull()
            if (parsedFull != null) {
                return !parsedFull.isBefore(oldestAllowed) && !parsedFull.isAfter(newestAllowed)
            }
            val parsedYearMonth = runCatching { YearMonth.parse(trimmedDate.take(7)) }.getOrNull()
            if (parsedYearMonth != null) {
                return !parsedYearMonth.atEndOfMonth().isBefore(oldestAllowed) &&
                    !parsedYearMonth.atDay(1).isAfter(newestAllowed)
            }
            val parsedYear = trimmedDate.take(4).toIntOrNull()
            if (parsedYear != null) {
                return isYearRecent(parsedYear, today)
            }
        }

        if (albumYear != null && albumYear > 0) {
            return isYearRecent(albumYear, today)
        }

        // Release carries no date or year; caller already restricts sources to dedicated
        // new-releases feeds and baseline seeding suppresses pre-existing items.
        return true
    }

    private fun isYearRecent(year: Int, today: LocalDate): Boolean {
        if (year == today.year) return true
        // Allow late-December releases during January so a 2-week-old drop isn't hidden.
        return year == today.year - 1 && today.monthValue == 1 && today.dayOfMonth <= 31
    }

    fun evaluate(
        newReleases: List<StreamingAlbum>,
        followedArtistNames: Set<String>,
        listenedArtistNames: Set<String>,
        notifiedIds: Set<String>,
        notifiedCanonicalKeys: Set<String>,
        baselineSeeded: Boolean,
        lastNotifiedMs: Long,
        dailyDay: String,
        dailyCount: Int,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ReleaseFilterDecision {
        val nextIds = notifiedIds.toMutableSet()
        val nextKeys = notifiedCanonicalKeys.toMutableSet()
        val todayKey = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate().toString()
        val effectiveDailyCount = if (dailyDay == todayKey) dailyCount else 0

        if (newReleases.isEmpty()) {
            return ReleaseFilterDecision(
                toNotify = emptyList(),
                updatedNotifiedIds = nextIds,
                updatedCanonicalKeys = nextKeys,
                updatedBaselineSeeded = baselineSeeded,
                updatedLastNotifiedMs = lastNotifiedMs,
                updatedDailyDay = todayKey,
                updatedDailyCount = effectiveDailyCount
            )
        }

        // Seed a clean baseline on first run (or upgrade to v2) so existing catalog albums
        // never trigger retroactive notifications.
        if (!baselineSeeded) {
            newReleases.forEach { release ->
                nextIds.add(releaseIdOf(release))
                nextKeys.add(canonicalReleaseKey(release))
            }
            return ReleaseFilterDecision(
                toNotify = emptyList(),
                updatedNotifiedIds = nextIds,
                updatedCanonicalKeys = nextKeys,
                updatedBaselineSeeded = true,
                updatedLastNotifiedMs = lastNotifiedMs,
                updatedDailyDay = todayKey,
                updatedDailyCount = effectiveDailyCount
            )
        }

        val allAllowed = followedArtistNames + listenedArtistNames
        if (allAllowed.isEmpty()) {
            // User follows no artists and has no listening history yet — never notify random artists.
            newReleases.forEach { release ->
                nextIds.add(releaseIdOf(release))
                nextKeys.add(canonicalReleaseKey(release))
            }
            return ReleaseFilterDecision(
                toNotify = emptyList(),
                updatedNotifiedIds = nextIds,
                updatedCanonicalKeys = nextKeys,
                updatedBaselineSeeded = true,
                updatedLastNotifiedMs = lastNotifiedMs,
                updatedDailyDay = todayKey,
                updatedDailyCount = effectiveDailyCount
            )
        }

        val unseenFollowed = mutableListOf<StreamingAlbum>()
        val unseenListened = mutableListOf<StreamingAlbum>()
        val seenKeysInBatch = mutableSetOf<String>()

        for (release in newReleases) {
            val id = releaseIdOf(release)
            val key = canonicalReleaseKey(release)
            if (id in nextIds || key in nextKeys || !seenKeysInBatch.add(key)) {
                continue
            }

            val isRecent = isRecentRelease(release.year, release.releaseDate, nowMs, zoneId)
            if (!isRecent) {
                // Permanently mark old releases seen so they never fire later.
                nextIds.add(id)
                nextKeys.add(key)
                continue
            }

            val isFollowed = matchesUserArtist(release.artist, followedArtistNames)
            val isListened = !isFollowed && matchesUserArtist(release.artist, listenedArtistNames)
            when {
                isFollowed -> unseenFollowed.add(release)
                isListened -> unseenListened.add(release)
                else -> {
                    // Mark unrelated releases seen so following an artist later doesn't alert old drops.
                    nextIds.add(id)
                    nextKeys.add(key)
                }
            }
        }

        val cooldownSatisfied = lastNotifiedMs <= 0L || (nowMs - lastNotifiedMs) >= MIN_COOLDOWN_MS
        val remainingToday = (MAX_NOTIFICATIONS_PER_DAY - effectiveDailyCount).coerceAtLeast(0)
        val allowCount = if (cooldownSatisfied && remainingToday > 0) {
            minOf(MAX_NOTIFICATIONS_PER_CHECK, remainingToday)
        } else {
            0
        }

        val candidates = unseenFollowed + unseenListened
        if (allowCount <= 0 || candidates.isEmpty()) {
            return ReleaseFilterDecision(
                toNotify = emptyList(),
                updatedNotifiedIds = nextIds,
                updatedCanonicalKeys = nextKeys,
                updatedBaselineSeeded = true,
                updatedLastNotifiedMs = lastNotifiedMs,
                updatedDailyDay = todayKey,
                updatedDailyCount = effectiveDailyCount
            )
        }

        val selected = candidates.take(allowCount)
        selected.forEach { release ->
            nextIds.add(releaseIdOf(release))
            nextKeys.add(canonicalReleaseKey(release))
        }

        return ReleaseFilterDecision(
            toNotify = selected,
            updatedNotifiedIds = nextIds,
            updatedCanonicalKeys = nextKeys,
            updatedBaselineSeeded = true,
            updatedLastNotifiedMs = nowMs,
            updatedDailyDay = todayKey,
            updatedDailyCount = effectiveDailyCount + selected.size
        )
    }
}

object ArtistReleaseNotificationManager {

    private const val TAG = "ArtistReleaseNotifier"
    private const val CHANNEL_ID = "vybe_artist_releases"
    private const val CHANNEL_NAME = "Artist New Releases"
    private const val PREFS_NAME = "vybe_artist_release_prefs"
    private const val KEY_NOTIFIED_RELEASES = "notified_release_ids"
    private const val KEY_NOTIFIED_CANONICAL_KEYS = "notified_release_canonical_keys"
    private const val KEY_BASELINE_SEEDED_V2 = "baseline_seeded_v2"
    private const val KEY_LAST_NOTIFIED_MS = "last_release_notified_ms"
    private const val KEY_DAILY_DAY = "release_daily_day"
    private const val KEY_DAILY_COUNT = "release_daily_count"

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = notificationManager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts when followed and favorite artists release new music"
                    enableLights(true)
                    enableVibration(true)
                }
                notificationManager.createNotificationChannel(channel)
            }
        }
    }

    private val notificationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Check genuinely new releases strictly against the user's followed artists or artists
     * they actually listen to (liked, downloaded, or played). Old releases, unfollowed/unlistened
     * artists, duplicates across endpoints, and rapid-fire alerts are suppressed.
     */
    fun checkAndNotify(
        context: Context,
        newReleases: List<StreamingAlbum>,
        recentSongs: List<Song> = emptyList(),
        followedArtists: List<StreamingArtist> = emptyList(),
        listenedArtistNames: Collection<String> = emptyList()
    ) {
        if (newReleases.isEmpty()) return

        val appContext = context.applicationContext
        if (!AppSettings.getInstance(appContext).streamingNotificationsEnabled.value) {
            return
        }
        ensureNotificationChannel(appContext)

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val notifiedIds = prefs.getStringSet(KEY_NOTIFIED_RELEASES, emptySet()).orEmpty()
        val notifiedKeys = prefs.getStringSet(KEY_NOTIFIED_CANONICAL_KEYS, emptySet()).orEmpty()
        val baselineSeeded = prefs.getBoolean(KEY_BASELINE_SEEDED_V2, false)
        val lastNotifiedMs = prefs.getLong(KEY_LAST_NOTIFIED_MS, 0L)
        val dailyDay = prefs.getString(KEY_DAILY_DAY, "").orEmpty()
        val dailyCount = prefs.getInt(KEY_DAILY_COUNT, 0)

        val followedNames = followedArtists
            .mapNotNull { it.name.trim().takeIf(String::isNotBlank) }
            .toSet()
        val listenedNames = buildSet {
            recentSongs.forEach { song ->
                song.artist.trim().takeIf {
                    it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true)
                }?.let(::add)
            }
            listenedArtistNames.forEach { artist ->
                artist.trim().takeIf(String::isNotBlank)?.let(::add)
            }
        }

        val decision = ReleaseNotificationFilter.evaluate(
            newReleases = newReleases,
            followedArtistNames = followedNames,
            listenedArtistNames = listenedNames,
            notifiedIds = notifiedIds,
            notifiedCanonicalKeys = notifiedKeys,
            baselineSeeded = baselineSeeded,
            lastNotifiedMs = lastNotifiedMs,
            dailyDay = dailyDay,
            dailyCount = dailyCount,
            nowMs = System.currentTimeMillis()
        )

        prefs.edit()
            .putStringSet(KEY_NOTIFIED_RELEASES, decision.updatedNotifiedIds)
            .putStringSet(KEY_NOTIFIED_CANONICAL_KEYS, decision.updatedCanonicalKeys)
            .putBoolean(KEY_BASELINE_SEEDED_V2, decision.updatedBaselineSeeded)
            .putLong(KEY_LAST_NOTIFIED_MS, decision.updatedLastNotifiedMs)
            .putString(KEY_DAILY_DAY, decision.updatedDailyDay)
            .putInt(KEY_DAILY_COUNT, decision.updatedDailyCount)
            .apply()

        if (decision.toNotify.isEmpty()) return

        notificationScope.launch {
            for (release in decision.toNotify) {
                val fallbackArtworkUri = release.artworkUri?.takeIf { it.isNotBlank() }
                    ?: followedArtists.firstOrNull {
                        ReleaseNotificationFilter.matchesUserArtist(release.artist, setOf(it.name))
                    }?.artworkUri
                postNewReleaseNotification(appContext, release, fallbackArtworkUri)
            }
        }
    }

    private fun postNewReleaseNotification(
        context: Context,
        release: StreamingAlbum,
        artworkUri: String?
    ) {
        try {
            val releaseKey = release.id.ifBlank { "${release.artist}_${release.title}" }
            val intent = Intent(context, MainActivity::class.java).apply {
                action = NotificationIntentExtras.ACTION_OPEN_NEW_RELEASE
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(NotificationIntentExtras.EXTRA_NAVIGATE_TO, NotificationIntentExtras.DEST_RELEASE_ALBUM)
                putExtra(NotificationIntentExtras.EXTRA_RELEASE_ALBUM_ID, release.id)
                putExtra(NotificationIntentExtras.EXTRA_RELEASE_ALBUM_TITLE, release.title)
                putExtra(NotificationIntentExtras.EXTRA_RELEASE_ARTIST, release.artist)
                putExtra(NotificationIntentExtras.EXTRA_OPEN_SEARCH_QUERY, "${release.artist} ${release.title}".trim())
                putExtra(NotificationIntentExtras.EXTRA_AUTO_PLAY_NEW_RELEASE, true)
            }

            val pendingIntent = PendingIntent.getActivity(
                context,
                releaseKey.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val title = "${release.artist} released new music"
            val text = "${release.title} • Tap to open in VYBE"
            val artworkBitmap = NotificationArtworkLoader.loadBitmap(context, artworkUri)

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .setBigContentTitle(title)
                        .bigText("${release.artist} just released: ${release.title}. Open and listen in high quality on VYBE.")
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)

            if (artworkBitmap != null) {
                builder.setLargeIcon(artworkBitmap)
            }

            notificationManager.notify(releaseKey.hashCode(), builder.build())
            NotificationInboxRepository.addNotification(
                context = context,
                entry = AppNotificationEntry(
                    id = "release_$releaseKey",
                    title = title,
                    message = "${release.artist} just released: ${release.title}",
                    category = AppNotificationCategory.RELEASE,
                    artworkUri = artworkUri,
                    deepLinkDestination = NotificationIntentExtras.DEST_RELEASE_ALBUM,
                    releaseAlbumId = release.id,
                    releaseAlbumTitle = release.title,
                    releaseArtist = release.artist,
                    openSearchQuery = "${release.artist} ${release.title}".trim(),
                    autoPlay = true
                )
            )
            Log.d(TAG, "Notified new release: ${release.artist} - ${release.title}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post release notification", e)
        }
    }
}
