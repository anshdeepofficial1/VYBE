/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class Badge(
    val id: String,
    val title: String,
    val description: String,
    val icon: String,
    val isUnlocked: Boolean,
    val currentProgress: Int,
    val targetProgress: Int,
    val category: String,
    val unlockedTimestamp: Long? = null
)

object BadgesManager {

    private const val PREFS_NAME = "vybe_badges_prefs"

    // Badge IDs
    const val BADGE_DAILY_10 = "badge_daily_10"
    const val BADGE_DAILY_50 = "badge_daily_50"
    const val BADGE_CENTURY_100 = "badge_century_100"
    const val BADGE_LEGEND_500 = "badge_legend_500"
    const val BADGE_NIGHT_OWL = "badge_night_owl"
    const val BADGE_EARLY_BIRD = "badge_early_bird"
    const val BADGE_MARATHON = "badge_marathon"
    const val BADGE_AUDIOPHILE = "badge_audiophile"
    const val BADGE_GENRE_HOPPER = "badge_genre_hopper"
    const val BADGE_ARTIST_SUPERFAN = "badge_artist_superfan"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun getTodayDateString(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    /**
     * Record a song playback (disabled: badge/trophy notifications are turned off).
     */
    @Suppress("UNUSED_PARAMETER")
    fun onSongPlayed(
        context: Context,
        songTitle: String,
        artist: String,
        genre: String? = null,
        isHighQuality: Boolean = false,
        sessionPlayTimeMinutes: Long = 0L
    ) {
        // Badges & unlock popup notifications disabled per product configuration.
    }

    /**
     * Get all badges with their current unlock status and progress.
     */
    fun getAllBadges(context: Context): List<Badge> {
        val prefs = getPrefs(context)
        val today = getTodayDateString()
        val lastDay = prefs.getString("last_play_date", "")
        val dailyCount = if (today == lastDay) prefs.getInt("daily_play_count", 0) else 0
        val totalPlays = prefs.getInt("total_plays_count", 0)
        val hqPlays = prefs.getInt("hq_plays_count", 0)
        val genresCount = prefs.getStringSet("genres_set", emptySet())?.size ?: 0
        val maxArtistPlays = prefs.getInt("max_artist_plays", 0)
        val hasNight = prefs.getBoolean("has_played_night", false)
        val hasEarly = prefs.getBoolean("has_played_early", false)
        val hasMarathon = prefs.getBoolean("has_marathon_session", false)

        fun isUnlocked(id: String) = prefs.getBoolean("unlocked_$id", false)
        fun unlockedAt(id: String): Long? = if (isUnlocked(id)) prefs.getLong("unlocked_at_$id", 0L) else null

        return listOf(
            Badge(
                id = BADGE_DAILY_10,
                title = "Daily Jammer",
                description = "Listen to 10 songs in a single day",
                icon = "headphones",
                isUnlocked = isUnlocked(BADGE_DAILY_10),
                currentProgress = dailyCount.coerceAtMost(10),
                targetProgress = 10,
                category = "Daily Milestone",
                unlockedTimestamp = unlockedAt(BADGE_DAILY_10)
            ),
            Badge(
                id = BADGE_DAILY_50,
                title = "Power Streamer",
                description = "Listen to 50 songs in a single day",
                icon = "local_fire_department",
                isUnlocked = isUnlocked(BADGE_DAILY_50),
                currentProgress = dailyCount.coerceAtMost(50),
                targetProgress = 50,
                category = "Daily Milestone",
                unlockedTimestamp = unlockedAt(BADGE_DAILY_50)
            ),
            Badge(
                id = BADGE_CENTURY_100,
                title = "Centurion",
                description = "Stream or play 100 total tracks in VYBE",
                icon = "military_tech",
                isUnlocked = isUnlocked(BADGE_CENTURY_100),
                currentProgress = totalPlays.coerceAtMost(100),
                targetProgress = 100,
                category = "All-Time",
                unlockedTimestamp = unlockedAt(BADGE_CENTURY_100)
            ),
            Badge(
                id = BADGE_LEGEND_500,
                title = "Music Legend",
                description = "Reach 500 total tracks played",
                icon = "workspace_premium",
                isUnlocked = isUnlocked(BADGE_LEGEND_500),
                currentProgress = totalPlays.coerceAtMost(500),
                targetProgress = 500,
                category = "All-Time",
                unlockedTimestamp = unlockedAt(BADGE_LEGEND_500)
            ),
            Badge(
                id = BADGE_AUDIOPHILE,
                title = "Audiophile High-Res",
                description = "Play 5 tracks in High Quality 256kbps or Lossless audio",
                icon = "high_quality",
                isUnlocked = isUnlocked(BADGE_AUDIOPHILE),
                currentProgress = hqPlays.coerceAtMost(5),
                targetProgress = 5,
                category = "Audio Quality",
                unlockedTimestamp = unlockedAt(BADGE_AUDIOPHILE)
            ),
            Badge(
                id = BADGE_GENRE_HOPPER,
                title = "Genre Explorer",
                description = "Discover and listen to tracks from 5 distinct genres",
                icon = "explore",
                isUnlocked = isUnlocked(BADGE_GENRE_HOPPER),
                currentProgress = genresCount.coerceAtMost(5),
                targetProgress = 5,
                category = "Discovery",
                unlockedTimestamp = unlockedAt(BADGE_GENRE_HOPPER)
            ),
            Badge(
                id = BADGE_ARTIST_SUPERFAN,
                title = "Artist Superfan",
                description = "Stream 20+ songs by your favorite artist",
                icon = "favorite",
                isUnlocked = isUnlocked(BADGE_ARTIST_SUPERFAN),
                currentProgress = maxArtistPlays.coerceAtMost(20),
                targetProgress = 20,
                category = "Dedication",
                unlockedTimestamp = unlockedAt(BADGE_ARTIST_SUPERFAN)
            ),
            Badge(
                id = BADGE_NIGHT_OWL,
                title = "Night Owl",
                description = "Enjoy late-night tunes between 12:00 AM and 5:00 AM",
                icon = "bedtime",
                isUnlocked = isUnlocked(BADGE_NIGHT_OWL),
                currentProgress = if (hasNight || isUnlocked(BADGE_NIGHT_OWL)) 1 else 0,
                targetProgress = 1,
                category = "Lifestyle",
                unlockedTimestamp = unlockedAt(BADGE_NIGHT_OWL)
            ),
            Badge(
                id = BADGE_EARLY_BIRD,
                title = "Early Riser",
                description = "Play morning music between 5:00 AM and 8:00 AM",
                icon = "wb_sunny",
                isUnlocked = isUnlocked(BADGE_EARLY_BIRD),
                currentProgress = if (hasEarly || isUnlocked(BADGE_EARLY_BIRD)) 1 else 0,
                targetProgress = 1,
                category = "Lifestyle",
                unlockedTimestamp = unlockedAt(BADGE_EARLY_BIRD)
            ),
            Badge(
                id = BADGE_MARATHON,
                title = "Marathon Session",
                description = "Continuous listening session of 2 or more hours",
                icon = "timelapse",
                isUnlocked = isUnlocked(BADGE_MARATHON),
                currentProgress = if (hasMarathon || isUnlocked(BADGE_MARATHON)) 1 else 0,
                targetProgress = 1,
                category = "Dedication",
                unlockedTimestamp = unlockedAt(BADGE_MARATHON)
            )
        )
    }

    fun getBadgeStats(context: Context): Pair<Int, Int> {
        val badges = getAllBadges(context)
        val unlocked = badges.count { it.isUnlocked }
        return Pair(unlocked, badges.size)
    }
}
