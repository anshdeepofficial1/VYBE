/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class AppNotificationCategory {
    RELEASE,
    DOWNLOAD,
    UPDATE,
    ACCOUNT,
    PULSE
}

data class AppNotificationEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    val category: AppNotificationCategory = AppNotificationCategory.RELEASE,
    val artworkUri: String? = null,
    val deepLinkDestination: String? = null,
    val releaseAlbumId: String? = null,
    val releaseAlbumTitle: String? = null,
    val releaseArtist: String? = null,
    val openSearchQuery: String? = null,
    val autoPlay: Boolean = false,
    val openPlayer: Boolean = false
) {
    fun toDeepLinkTarget(): NotificationDeepLinkTarget? {
        return NotificationIntentParser.parseData(
            action = null,
            navigateTo = deepLinkDestination,
            releaseAlbumId = releaseAlbumId,
            releaseAlbumTitle = releaseAlbumTitle,
            releaseArtist = releaseArtist,
            openSearchQuery = openSearchQuery,
            autoPlayNewRelease = autoPlay,
            streamingServiceId = null,
            openPlayer = openPlayer,
            openQueue = false
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("message", message)
        put("timestampMs", timestampMs)
        put("isRead", isRead)
        put("category", category.name)
        artworkUri?.let { put("artworkUri", it) }
        deepLinkDestination?.let { put("deepLinkDestination", it) }
        releaseAlbumId?.let { put("releaseAlbumId", it) }
        releaseAlbumTitle?.let { put("releaseAlbumTitle", it) }
        releaseArtist?.let { put("releaseArtist", it) }
        openSearchQuery?.let { put("openSearchQuery", it) }
        put("autoPlay", autoPlay)
        put("openPlayer", openPlayer)
    }

    companion object {
        fun fromJson(obj: JSONObject): AppNotificationEntry? {
            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
            val title = obj.optString("title").takeIf { it.isNotBlank() } ?: return null
            val message = obj.optString("message")
            val categoryName = obj.optString("category", AppNotificationCategory.RELEASE.name)
            val category = AppNotificationCategory.entries.firstOrNull { it.name == categoryName }
                ?: AppNotificationCategory.RELEASE
            return AppNotificationEntry(
                id = id,
                title = title,
                message = message,
                timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
                isRead = obj.optBoolean("isRead", false),
                category = category,
                artworkUri = obj.optString("artworkUri").takeIf { it.isNotBlank() },
                deepLinkDestination = obj.optString("deepLinkDestination").takeIf { it.isNotBlank() },
                releaseAlbumId = obj.optString("releaseAlbumId").takeIf { it.isNotBlank() },
                releaseAlbumTitle = obj.optString("releaseAlbumTitle").takeIf { it.isNotBlank() },
                releaseArtist = obj.optString("releaseArtist").takeIf { it.isNotBlank() },
                openSearchQuery = obj.optString("openSearchQuery").takeIf { it.isNotBlank() },
                autoPlay = obj.optBoolean("autoPlay", false),
                openPlayer = obj.optBoolean("openPlayer", false)
            )
        }
    }
}

/**
 * Pure reducer operations for [AppNotificationEntry] lists so behavior is easily unit-testable.
 */
object NotificationInboxReducer {
    const val MAX_ENTRIES = 100

    fun addOrUpdate(
        current: List<AppNotificationEntry>,
        entry: AppNotificationEntry
    ): List<AppNotificationEntry> {
        val withoutExisting = current.filterNot { it.id == entry.id }
        return (listOf(entry) + withoutExisting)
            .sortedByDescending { it.timestampMs }
            .take(MAX_ENTRIES)
    }

    fun markAsRead(current: List<AppNotificationEntry>, id: String): List<AppNotificationEntry> =
        current.map { if (it.id == id) it.copy(isRead = true) else it }

    fun markAllAsRead(current: List<AppNotificationEntry>): List<AppNotificationEntry> =
        current.map { if (it.isRead) it else it.copy(isRead = true) }

    fun delete(current: List<AppNotificationEntry>, id: String): List<AppNotificationEntry> =
        current.filterNot { it.id == id }

    fun serialize(entries: List<AppNotificationEntry>): String {
        val array = JSONArray()
        entries.forEach { array.put(it.toJson()) }
        return array.toString()
    }

    fun deserialize(raw: String?): List<AppNotificationEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    AppNotificationEntry.fromJson(obj)?.let { add(it) }
                }
            }.sortedByDescending { it.timestampMs }
        } catch (_: Exception) {
            emptyList()
        }
    }
}

/**
 * Persistent app-wide notification inbox backed by SharedPreferences.
 * Notifications posted by VYBE are kept here even if cleared from the Android system shade,
 * until explicitly deleted by the user.
 */
object NotificationInboxRepository {
    private const val PREFS_NAME = "vybe_notification_inbox"
    private const val KEY_ENTRIES = "inbox_entries_json"

    private val lock = Any()
    @Volatile
    private var initialized = false
    private val _entries = MutableStateFlow<List<AppNotificationEntry>>(emptyList())

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun ensureLoadedLocked(context: Context) {
        if (initialized) return
        val raw = prefs(context).getString(KEY_ENTRIES, null)
        _entries.value = NotificationInboxReducer.deserialize(raw)
        initialized = true
    }

    fun notificationsFlow(context: Context): StateFlow<List<AppNotificationEntry>> {
        synchronized(lock) {
            ensureLoadedLocked(context)
        }
        return _entries.asStateFlow()
    }

    fun addNotification(context: Context, entry: AppNotificationEntry) {
        synchronized(lock) {
            ensureLoadedLocked(context)
            val updated = NotificationInboxReducer.addOrUpdate(_entries.value, entry)
            _entries.value = updated
            prefs(context).edit()
                .putString(KEY_ENTRIES, NotificationInboxReducer.serialize(updated))
                .apply()
        }
    }

    fun markAsRead(context: Context, id: String) {
        synchronized(lock) {
            ensureLoadedLocked(context)
            val updated = NotificationInboxReducer.markAsRead(_entries.value, id)
            _entries.value = updated
            prefs(context).edit()
                .putString(KEY_ENTRIES, NotificationInboxReducer.serialize(updated))
                .apply()
        }
    }

    fun markAllAsRead(context: Context) {
        synchronized(lock) {
            ensureLoadedLocked(context)
            val updated = NotificationInboxReducer.markAllAsRead(_entries.value)
            _entries.value = updated
            prefs(context).edit()
                .putString(KEY_ENTRIES, NotificationInboxReducer.serialize(updated))
                .apply()
        }
    }

    fun deleteNotification(context: Context, id: String) {
        synchronized(lock) {
            ensureLoadedLocked(context)
            val updated = NotificationInboxReducer.delete(_entries.value, id)
            _entries.value = updated
            prefs(context).edit()
                .putString(KEY_ENTRIES, NotificationInboxReducer.serialize(updated))
                .apply()
        }
    }

    fun clearAll(context: Context) {
        synchronized(lock) {
            ensureLoadedLocked(context)
            _entries.value = emptyList()
            prefs(context).edit().remove(KEY_ENTRIES).apply()
        }
    }
}
