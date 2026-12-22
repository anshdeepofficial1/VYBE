/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeRegistry
import java.util.concurrent.Executors

object VybeLauncherIconManager {
    const val MODE_AUTO = "AUTO"
    const val MODE_DEFAULT = "DEFAULT"

    private const val COMPONENT_NAMESPACE = "chromahub.rhythm.app"
    private const val PREFS_NAME = "vybe_launcher_icon_state"
    private const val KEY_APPLIED_ALIAS = "applied_alias_suffix"
    private const val KEY_DESIRED_ALIAS = "desired_alias_suffix"

    const val ALIAS_DEFAULT = ".LauncherDefault"
    const val ALIAS_DOOM = ".LauncherDoom"
    const val ALIAS_GOTHAM = ".LauncherGotham"
    const val ALIAS_SPIDERVERSE = ".LauncherSpiderverse"
    const val ALIAS_DUNE = ".LauncherDune"
    const val ALIAS_PANDORA = ".LauncherPandora"
    const val ALIAS_GALACTIC = ".LauncherGalactic"
    const val ALIAS_WINTER = ".LauncherWinter"

    val ALL_ALIASES = listOf(
        ALIAS_DEFAULT,
        ALIAS_DOOM,
        ALIAS_GOTHAM,
        ALIAS_SPIDERVERSE,
        ALIAS_DUNE,
        ALIAS_PANDORA,
        ALIAS_GALACTIC,
        ALIAS_WINTER
    )

    private val syncExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "VybeLauncherIconSync").apply { isDaemon = true }
    }

    private val scheduleLock = Any()

    @Volatile
    private var pendingSyncFuture: java.util.concurrent.ScheduledFuture<*>? = null

    @Volatile
    private var lastAppliedAlias: String? = null

    @Volatile
    private var pendingAlias: String? = null

    fun resolvePackIdForLogo(
        logoMode: String,
        activeThemePackId: String?
    ): String? {
        val normalized = logoMode.trim()
        return when {
            normalized.equals(MODE_DEFAULT, ignoreCase = true) -> null
            normalized.equals(MODE_AUTO, ignoreCase = true) || normalized.isBlank() ->
                activeThemePackId?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            else -> normalized.lowercase()
        }
    }

    fun resolveAliasSuffix(
        launcherIconMode: String,
        activeThemePackId: String?
    ): String {
        return when (resolvePackIdForLogo(launcherIconMode, activeThemePackId)) {
            RhythmThemeRegistry.ID_DOOM -> ALIAS_DOOM
            RhythmThemeRegistry.ID_GOTHAM -> ALIAS_GOTHAM
            RhythmThemeRegistry.ID_SPIDER_VERSE -> ALIAS_SPIDERVERSE
            RhythmThemeRegistry.ID_DUNE -> ALIAS_DUNE
            RhythmThemeRegistry.ID_PANDORA -> ALIAS_PANDORA
            RhythmThemeRegistry.ID_GALACTIC -> ALIAS_GALACTIC
            RhythmThemeRegistry.ID_WINTER -> ALIAS_WINTER
            else -> ALIAS_DEFAULT
        }
    }

    /**
     * Records the desired launcher icon alias without touching [PackageManager] while the app is
     * in the foreground (disabling the active `<activity-alias>` mid-session causes Android /
     * Samsung One UI to close the running app task even with `DONT_KILL_APP`).
     * The alias swap is flushed cleanly in [flushPendingLauncherIconSync] when the activity stops.
     */
    fun scheduleLauncherIconSync(
        context: Context,
        launcherIconMode: String,
        activeThemePackId: String?
    ) {
        val targetSuffix = resolveAliasSuffix(launcherIconMode, activeThemePackId)
        val appContext = context.applicationContext
        val storedApplied = lastAppliedAlias ?: runCatching {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_APPLIED_ALIAS, ALIAS_DEFAULT)
        }.getOrNull() ?: ALIAS_DEFAULT

        lastAppliedAlias = storedApplied
        if (storedApplied == targetSuffix && pendingAlias == null) {
            return
        }

        if (storedApplied == targetSuffix) {
            pendingAlias = null
            runCatching {
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .remove(KEY_DESIRED_ALIAS)
                    .apply()
            }
            return
        }

        pendingAlias = targetSuffix

        runCatching {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_DESIRED_ALIAS, targetSuffix)
                .apply()
        }

        synchronized(scheduleLock) {
            pendingSyncFuture?.cancel(false)
            pendingSyncFuture = null
        }
    }

    /**
     * Applies any pending launcher icon alias change off the main thread.
     */
    fun flushPendingLauncherIconSync(context: Context) {
        val appContext = context.applicationContext
        syncExecutor.execute {
            flushPendingLauncherIconSyncInternal(appContext)
        }
    }

    private fun flushPendingLauncherIconSyncInternal(appContext: Context) {
        val desired = pendingAlias ?: runCatching {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_DESIRED_ALIAS, null)
        }.getOrNull() ?: return

        val applied = lastAppliedAlias ?: runCatching {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_APPLIED_ALIAS, null)
        }.getOrNull()

        if (applied == desired) {
            pendingAlias = null
            return
        }

        applyAliasBlocking(appContext, desired)
    }

    fun syncLauncherIcon(
        context: Context,
        launcherIconMode: String,
        activeThemePackId: String?
    ) {
        scheduleLauncherIconSync(context, launcherIconMode, activeThemePackId)
    }

    @Synchronized
    private fun applyAliasBlocking(appContext: Context, targetSuffix: String) {
        val pm = runCatching { appContext.packageManager }.getOrNull() ?: return
        val pkg = appContext.packageName

        fun setAliasState(suffix: String, enable: Boolean) {
            val component = ComponentName(pkg, "$COMPONENT_NAMESPACE$suffix")
            val currentState = try {
                pm.getComponentEnabledSetting(component)
            } catch (_: Exception) {
                return
            }
            val alreadyInDesiredState = if (enable) {
                currentState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                    (currentState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && suffix == ALIAS_DEFAULT)
            } else {
                currentState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                    (currentState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && suffix != ALIAS_DEFAULT)
            }
            if (!alreadyInDesiredState) {
                val targetState = if (enable) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }
                pm.setComponentEnabledSetting(component, targetState, PackageManager.DONT_KILL_APP)
            }
        }

        try {
            // Enable desired launcher alias FIRST so an active MAIN/LAUNCHER entry always exists.
            setAliasState(targetSuffix, enable = true)
            for (alias in ALL_ALIASES) {
                if (alias != targetSuffix) {
                    setAliasState(alias, enable = false)
                }
            }
            lastAppliedAlias = targetSuffix
            pendingAlias = null
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_APPLIED_ALIAS, targetSuffix)
                .remove(KEY_DESIRED_ALIAS)
                .apply()
        } catch (_: Exception) {
            // Ignore on restricted environments / Robolectric
        }
    }
}
