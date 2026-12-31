/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import chromahub.rhythm.app.R
import chromahub.rhythm.app.activities.MainActivity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Pure date/timing policy for the automatic New Year 2027 greeting notification.
 * Fires once right at 2027-01-01 00:00:00 local time (or immediately on Jan 1, 2027 if missed).
 */
internal object NewYearGreetingPolicy {
    const val TARGET_YEAR: Int = 2027
    val TARGET_DATE: LocalDate = LocalDate.of(TARGET_YEAR, Month.JANUARY, 1)

    fun targetEpochMillis(zoneId: ZoneId = ZoneId.systemDefault()): Long {
        return LocalDateTime.of(TARGET_YEAR, Month.JANUARY, 1, 0, 0, 0)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
    }

    fun delayUntilTargetMs(
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        val targetMs = targetEpochMillis(zoneId)
        return if (nowMs < targetMs) {
            (targetMs - nowMs).coerceAtLeast(1_000L)
        } else {
            null
        }
    }

    fun shouldSendNow(
        nowMs: Long,
        alreadySent: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        if (alreadySent) return false
        val localDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        return localDate == TARGET_DATE
    }
}

object NewYearGreetingScheduler {
    private const val TAG = "NewYearGreeting"
    private const val PREFS_NAME = "vybe_seasonal_greetings_prefs"
    private const val KEY_NEW_YEAR_2027_SENT = "new_year_2027_sent"
    private const val CHANNEL_ID = "vybe_seasonal_greetings"
    private const val CHANNEL_NAME = "Seasonal Greetings"
    private const val NOTIFICATION_ID = 20270101
    private const val WORK_NAME = "vybe_new_year_2027_greeting"
    const val ACTION_SEND_NEW_YEAR_2027 = "chromahub.rhythm.app.ACTION_SEND_NEW_YEAR_2027"

    private val sendLock = Any()

    fun scheduleOrDeliver(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val alreadySent = prefs.getBoolean(KEY_NEW_YEAR_2027_SENT, false)
        if (alreadySent) return

        val nowMs = System.currentTimeMillis()
        if (NewYearGreetingPolicy.shouldSendNow(nowMs, alreadySent = false)) {
            sendIfDue(appContext)
            return
        }

        val delayMs = NewYearGreetingPolicy.delayUntilTargetMs(nowMs) ?: return
        val targetMs = nowMs + delayMs

        // 1. AlarmManager fallback wakes right at 12:00 AM without requiring SCHEDULE_EXACT_ALARM.
        try {
            val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            val intent = Intent(appContext, NewYearGreetingReceiver::class.java).apply {
                action = ACTION_SEND_NEW_YEAR_2027
            }
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager?.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                targetMs,
                pendingIntent
            )
            Log.d(TAG, "Scheduled New Year 2027 AlarmManager delivery in ${delayMs / 1000}s")
        } catch (e: Exception) {
            Log.w(TAG, "Failed scheduling AlarmManager for New Year 2027", e)
        }

        // 2. WorkManager backup guarantees delivery even if AlarmManager is throttled.
        try {
            val request = OneTimeWorkRequestBuilder<NewYearGreetingWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(appContext).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
            Log.d(TAG, "Scheduled New Year 2027 WorkManager delivery in ${delayMs / 1000}s")
        } catch (e: Exception) {
            Log.w(TAG, "Failed scheduling WorkManager for New Year 2027", e)
        }
    }

    fun sendIfDue(context: Context): Boolean {
        val appContext = context.applicationContext
        synchronized(sendLock) {
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val alreadySent = prefs.getBoolean(KEY_NEW_YEAR_2027_SENT, false)
            if (!NewYearGreetingPolicy.shouldSendNow(System.currentTimeMillis(), alreadySent)) {
                return false
            }
            prefs.edit { putBoolean(KEY_NEW_YEAR_2027_SENT, true) }
        }

        val title = "Happy New Year 2027! 🎉"
        val message = "Wishing you crisp sound, great playlists, and an unforgettable 2027. Thank you for listening on VYBE."

        // Always record inside the in-app Notification Inbox so users never miss it.
        runCatching {
            NotificationInboxRepository.addNotification(
                context = appContext,
                entry = AppNotificationEntry(
                    id = "new_year_2027",
                    title = title,
                    message = message,
                    category = AppNotificationCategory.PULSE
                )
            )
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    Log.d(TAG, "POST_NOTIFICATIONS not granted; saved New Year greeting to inbox only")
                    return true
                }
            }

            ensureChannel(appContext)
            val openIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                NOTIFICATION_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText("Wishing you amazing music and an unforgettable 2027 on VYBE.")
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .setBigContentTitle(title)
                        .bigText(message)
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_EVENT)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, notification)
            Log.d(TAG, "Delivered Happy New Year 2027 notification")
            return true
        } catch (e: Exception) {
            Log.w(TAG, "Failed posting New Year 2027 notification", e)
            return false
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Special festival and New Year wishes from VYBE"
                    enableLights(true)
                    enableVibration(true)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }
}

class NewYearGreetingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            NewYearGreetingScheduler.ACTION_SEND_NEW_YEAR_2027 -> {
                NewYearGreetingScheduler.sendIfDue(context)
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                NewYearGreetingScheduler.scheduleOrDeliver(context)
            }
        }
    }
}

class NewYearGreetingWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        NewYearGreetingScheduler.sendIfDue(applicationContext)
        return Result.success()
    }
}
