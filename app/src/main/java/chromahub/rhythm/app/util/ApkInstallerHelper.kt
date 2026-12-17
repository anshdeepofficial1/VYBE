/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import chromahub.rhythm.app.BuildConfig
import chromahub.rhythm.app.R
import chromahub.rhythm.app.activities.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream

/**
 * Installs downloaded VYBE updates via Android's modern [PackageInstaller.Session] API
 * with live Material progress tracking, `USER_ACTION_NOT_REQUIRED` + `requestUpdateOwnership`
 * support where permitted, and graceful legacy installer fallback.
 */
object ApkInstallerHelper {
    private const val TAG = "ApkInstallerHelper"
    internal const val PREFS_NAME = "vybe_self_update"
    internal const val KEY_PENDING_UPDATE_AT = "pending_update_at"
    private const val UPDATE_COMPLETE_CHANNEL_ID = "update_install_status"
    private const val UPDATE_COMPLETE_NOTIFICATION_ID = 1409

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isInstalling = MutableStateFlow(false)
    val isInstalling: StateFlow<Boolean> = _isInstalling.asStateFlow()

    private val _installProgress = MutableStateFlow(0f)
    val installProgress: StateFlow<Float> = _installProgress.asStateFlow()

    private val _installError = MutableStateFlow<String?>(null)
    val installError: StateFlow<String?> = _installError.asStateFlow()

    @Volatile
    private var activeCallback: PackageInstaller.SessionCallback? = null

    fun clearError() {
        _installError.value = null
    }

    fun installApk(
        context: Context,
        apkFile: File,
        onLegacyFallback: (File) -> Unit
    ) {
        if (_isInstalling.value) return
        val appContext = context.applicationContext
        _installError.value = null
        _installProgress.value = 0f
        _isInstalling.value = true

        scope.launch {
            var session: PackageInstaller.Session? = null
            var callbackRegistered: PackageInstaller.SessionCallback? = null
            val packageInstaller = appContext.packageManager.packageInstaller
            try {
                val params = PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL
                ).apply {
                    setAppPackageName(appContext.packageName)
                    setSize(apkFile.length())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        setRequestUpdateOwnership(true)
                    }
                }

                val sessionId = packageInstaller.createSession(params)
                val callback = object : PackageInstaller.SessionCallback() {
                    override fun onCreated(id: Int) = Unit
                    override fun onBadgingChanged(id: Int) = Unit
                    override fun onActiveChanged(id: Int, active: Boolean) = Unit
                    override fun onProgressChanged(id: Int, progress: Float) {
                        if (id == sessionId) {
                            _installProgress.value = (0.55f + progress * 0.45f).coerceIn(0f, 1f)
                        }
                    }

                    override fun onFinished(id: Int, success: Boolean) {
                        if (id == sessionId) {
                            if (success) {
                                _installProgress.value = 1f
                            }
                            _isInstalling.value = false
                            unregisterActiveCallback(packageInstaller)
                        }
                    }
                }
                callbackRegistered = callback
                activeCallback = callback
                packageInstaller.registerSessionCallback(callback, Handler(Looper.getMainLooper()))

                session = packageInstaller.openSession(sessionId)
                val totalBytes = apkFile.length().coerceAtLeast(1L)
                session.openWrite("vybe_update_base.apk", 0L, apkFile.length()).use { out ->
                    FileInputStream(apkFile).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = 0L
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            out.write(buffer, 0, read)
                            copied += read
                            _installProgress.value = ((copied.toFloat() / totalBytes) * 0.55f).coerceIn(0f, 0.55f)
                        }
                    }
                    session.fsync(out)
                }

                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putLong(KEY_PENDING_UPDATE_AT, System.currentTimeMillis())
                }

                val statusIntent = Intent(appContext, VybeInstallResultReceiver::class.java)
                val pendingIntent = PendingIntent.getBroadcast(
                    appContext,
                    sessionId,
                    statusIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(pendingIntent.intentSender)
                session.close()
                session = null
            } catch (t: Throwable) {
                Log.w(TAG, "PackageInstaller session failed; falling back to Intent installer: ${t.message}", t)
                runCatching { session?.abandon() }
                runCatching { session?.close() }
                callbackRegistered?.let { unregisterActiveCallback(packageInstaller) }
                _isInstalling.value = false
                _installProgress.value = 0f
                Handler(Looper.getMainLooper()).post {
                    onLegacyFallback(apkFile)
                }
            }
        }
    }

    internal fun onPendingUserAction() {
        // Keep progress at mid-point while system confirmation sheet is open
        _installProgress.value = _installProgress.value.coerceAtLeast(0.65f)
    }

    internal fun onInstallSucceeded(context: Context) {
        _installProgress.value = 1f
        _isInstalling.value = false
        unregisterActiveCallback(context.applicationContext.packageManager.packageInstaller)
    }

    internal fun onInstallFailed(context: Context, message: String?) {
        _isInstalling.value = false
        _installProgress.value = 0f
        if (!message.isNullOrBlank()) {
            _installError.value = message
        }
        unregisterActiveCallback(context.applicationContext.packageManager.packageInstaller)
    }

    private fun unregisterActiveCallback(installer: PackageInstaller) {
        activeCallback?.let { cb ->
            runCatching { installer.unregisterSessionCallback(cb) }
            activeCallback = null
        }
    }

    internal fun notifyUpdateAppliedAndMaybeRelaunch(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val triggeredAt = prefs.getLong(KEY_PENDING_UPDATE_AT, 0L)
        if (triggeredAt <= 0L) return
        prefs.edit { remove(KEY_PENDING_UPDATE_AT) }

        // Clean up old staged update APKs cleanly
        runCatching {
            val dirs = listOfNotNull(
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                context.filesDir
            )
            dirs.forEach { dir ->
                dir.listFiles()?.filter {
                    it.isFile && it.name.contains("VYBE", ignoreCase = true) && it.name.endsWith(".apk", ignoreCase = true)
                }?.forEach { it.delete() }
            }
        }

        val isRecentUpdate = System.currentTimeMillis() - triggeredAt <= 5 * 60 * 1000L
        if (!isRecentUpdate) return

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        } ?: Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm != null) {
            val channel = NotificationChannel(
                UPDATE_COMPLETE_CHANNEL_ID,
                "App Updates",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Confirms when VYBE finishes updating"
            }
            nm.createNotificationChannel(channel)
            val contentPi = PendingIntent.getActivity(
                context,
                UPDATE_COMPLETE_NOTIFICATION_ID,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, UPDATE_COMPLETE_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("VYBE ${BuildConfig.VERSION_NAME} installed")
                .setContentText("Updated smoothly — tap to continue listening")
                .setContentIntent(contentPi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            runCatching { nm.notify(UPDATE_COMPLETE_NOTIFICATION_ID, notification) }
        }

        runCatching { context.startActivity(launchIntent) }
    }
}

class VybeInstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                ApkInstallerHelper.onPendingUserAction()
                val confirmIntent = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                        .onFailure {
                            ApkInstallerHelper.onInstallFailed(
                                context,
                                "Could not open system installer confirmation. Tap Install to try again."
                            )
                        }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                ApkInstallerHelper.onInstallSucceeded(context)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                ApkInstallerHelper.onInstallFailed(context, null)
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                ApkInstallerHelper.onInstallFailed(
                    context,
                    "Existing VYBE installation uses a different package key or older database. Uninstall the old VYBE app first, then tap Install."
                )
            }
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                ApkInstallerHelper.onInstallFailed(
                    context,
                    if (msg.isNullOrBlank()) "Installation failed (code $status). Tap Install to try again." else msg
                )
            }
        }
    }
}

class VybePackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            ApkInstallerHelper.notifyUpdateAppliedAndMaybeRelaunch(context.applicationContext)
        }
    }
}
