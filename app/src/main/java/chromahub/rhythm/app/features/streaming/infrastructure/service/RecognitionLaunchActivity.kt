/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.infrastructure.service

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * Trampoline activity for Google Sound Search / Shazam-style instant song recognition.
 *
 * CRITICAL REQUIREMENTS:
 * 1. NEVER open the main VYBE app or any full-screen Activity when triggered from Quick Settings.
 * 2. Collapse the Quick Settings panel immediately and leave the user looking at their active
 *    foreground app (Instagram Reel, YouTube, etc.) with video and audio playing continuously.
 * 3. Start SongRecognitionOverlayService in the background to capture audio via microphone and
 *    post the recognized song via high-priority heads-up notification and floating overlay card.
 */
class RecognitionLaunchActivity : Activity() {

    companion object {
        private const val PERMISSION_REQUEST_MIC = 9012
        private const val PLAYBACK_CAPTURE_REQUEST = 9013
        private const val OVERLAY_PERMISSION_REQUEST = 9014
        const val EXTRA_MICROPHONE_ONLY = "extra_microphone_only"
    }

    private var projectionRequestStarted = false
    private var overlaySettingsOpened = false
    private var recognitionStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overridePendingTransition(0, 0)
        handleRecognitionLaunch()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        overridePendingTransition(0, 0)
        handleRecognitionLaunch()
    }

    override fun onResume() {
        super.onResume()
        if (overlaySettingsOpened && !recognitionStarted) {
            overlaySettingsOpened = false
            if (canDrawRecognitionOverlay()) {
                // Continue into playback-capture consent on the first setup run as well. The
                // previous path accidentally started microphone-only recognition immediately
                // after overlay permission was granted.
                requestPlaybackCaptureOrStartMicrophone()
            } else {
                Toast.makeText(
                    this,
                    "Overlay permission was skipped. The result will arrive as a notification.",
                    Toast.LENGTH_LONG
                ).show()
                requestPlaybackCaptureOrStartMicrophone()
            }
        }
    }

    private fun handleRecognitionLaunch() {
        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (hasMicPermission) {
            ensureOverlayThenStart()
        } else {
            // Request system permission directly over current screen without opening VYBE app
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                PERMISSION_REQUEST_MIC
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_MIC) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                ensureOverlayThenStart()
            } else {
                Toast.makeText(this, "Microphone permission required for Find Song", Toast.LENGTH_SHORT).show()
                finishWithoutAnimation()
            }
        }
    }

    private fun ensureOverlayThenStart() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || canDrawRecognitionOverlay()) {
            requestPlaybackCaptureOrStartMicrophone()
            return
        }

        // A non-focusable application overlay is the only app-owned UI that can remain visible
        // while Instagram/YouTube keeps window focus and continues playback. Ask once during
        // setup; every later Quick Settings tap goes straight to the listening card.
        overlaySettingsOpened = true
        val settingsIntent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivityForResult(settingsIntent, OVERLAY_PERMISSION_REQUEST) }
            .onFailure {
                overlaySettingsOpened = false
                Toast.makeText(
                    this,
                    "Could not open overlay settings. The result will arrive as a notification.",
                    Toast.LENGTH_LONG
                ).show()
                requestPlaybackCaptureOrStartMicrophone()
            }
    }

    private fun canDrawRecognitionOverlay(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)

    private fun requestPlaybackCaptureOrStartMicrophone() {
        // Quick Settings uses mic-only mode so this transparent activity disappears at once and
        // the foreground Reel resumes. MediaProjection remains available to explicit in-app
        // callers, where Android's mandatory system consent prompt is expected.
        if (intent?.getBooleanExtra(EXTRA_MICROPHONE_ONLY, false) == true ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
        ) {
            startRecognitionService()
            finishWithoutAnimation()
            return
        }
        if (projectionRequestStarted) return
        projectionRequestStarted = true
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), PLAYBACK_CAPTURE_REQUEST)
    }

    @Deprecated("Kept for platform-compatible MediaProjection consent handling")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PLAYBACK_CAPTURE_REQUEST) {
            if (resultCode == RESULT_OK && data != null) {
                startRecognitionService(resultCode, data)
            } else {
                // Consent is optional: the microphone route still works for audible speakers.
                startRecognitionService()
            }
            finishWithoutAnimation()
        }
    }

    private fun startRecognitionService(projectionResultCode: Int? = null, projectionData: Intent? = null) {
        if (recognitionStarted) return
        recognitionStarted = true
        val canOverlay = canDrawRecognitionOverlay()
        val serviceIntent = Intent(this, SongRecognitionOverlayService::class.java).apply {
            putExtra(SongRecognitionOverlayService.EXTRA_SHOW_OVERLAY, canOverlay)
            if (projectionResultCode != null && projectionData != null) {
                putExtra(SongRecognitionOverlayService.EXTRA_MEDIA_PROJECTION_RESULT_CODE, projectionResultCode)
                putExtra(SongRecognitionOverlayService.EXTRA_MEDIA_PROJECTION_DATA, projectionData)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                startForegroundService(serviceIntent)
            } catch (e: Exception) {
                var fallbackStarted = false
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    e !is android.app.ForegroundServiceStartNotAllowedException
                ) {
                    fallbackStarted = try {
                        startService(serviceIntent)
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
                if (!fallbackStarted) {
                    Toast.makeText(
                        this,
                        "Find Song could not start. Allow microphone and overlay permissions.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else {
            runCatching { startService(serviceIntent) }
                .onFailure {
                    Toast.makeText(this, "Find Song could not start", Toast.LENGTH_LONG).show()
                }
        }
    }

    private fun finishWithoutAnimation() {
        finish()
        overridePendingTransition(0, 0)
    }
}
