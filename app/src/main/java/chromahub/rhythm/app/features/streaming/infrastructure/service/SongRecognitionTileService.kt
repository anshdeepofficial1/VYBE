/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.infrastructure.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import chromahub.rhythm.app.R

/**
 * Quick Settings tile providing 1-tap song recognition from the notification panel.
 * Users can tap this tile while watching Instagram Reels, YouTube, or browsing to
 * immediately identify audio and open/play it in VYBE.
 *
 * It launches RecognitionLaunchActivity via startActivityAndCollapse() so the notification shade
 * closes immediately and Android 14's BG-FGS microphone foreground service permission is satisfied.
 */
class SongRecognitionTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.state = Tile.STATE_INACTIVE
        tile.label = getString(R.string.quick_settings_find_song_title)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(R.string.quick_settings_find_song_subtitle)
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_find_song)
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        launchRecognitionOverlay()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchRecognitionOverlay() {
        val launchIntent = Intent(this, RecognitionLaunchActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
            // Quick Settings must not take focus away from the Reel/video. Listen through the
            // microphone and show the non-focusable overlay; explicit in-app recognition can
            // still request Android's mandatory playback-capture consent when the user chooses it.
            putExtra(RecognitionLaunchActivity.EXTRA_MICROPHONE_ONLY, true)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                9012,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(launchIntent)
        }
    }
}
