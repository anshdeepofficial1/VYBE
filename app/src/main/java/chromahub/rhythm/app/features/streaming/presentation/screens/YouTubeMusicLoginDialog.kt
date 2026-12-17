/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * The sign-in flow follows InnerTune's WebView approach (GPL-3.0):
 * https://github.com/z-huang/InnerTune
 */

package chromahub.rhythm.app.features.streaming.presentation.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import kotlinx.coroutines.delay

/**
 * Google's own YouTube Music sign-in page in a WebView. VYBE never reads the password fields;
 * it only waits until Google redirects back to music.youtube.com and then captures the session
 * cookie plus the visitor id that the page exposes. The provider verifies the cookie with
 * YouTube.accountInfo() before anything is saved, so a cancelled or incomplete login cannot be
 * mistaken for a connected account.
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun YouTubeMusicLoginDialog(
    isSigningIn: Boolean,
    error: String?,
    onSignedIn: (cookie: String, visitorData: String?) -> Unit,
    onDismiss: () -> Unit,
    switchAccount: Boolean = false
) {
    val currentOnSignedIn by rememberUpdatedState(onSignedIn)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    var webView by remember { mutableStateOf<WebView?>(null) }
    var pendingCookie by remember { mutableStateOf<String?>(null) }
    var capturedVisitor by remember { mutableStateOf<String?>(null) }
    var submitted by remember { mutableStateOf(false) }

    fun submitIfReady() {
        val cookie = pendingCookie ?: return
        if (submitted || isSigningIn) return
        submitted = true
        currentOnSignedIn(cookie, capturedVisitor)
    }

    // The visitor id usually arrives a moment after the redirect; send the cookie immediately
    // if the page has already exposed it, otherwise give the page a short chance to do so.
    LaunchedEffect(pendingCookie, capturedVisitor) {
        if (pendingCookie != null && capturedVisitor != null) {
            submitIfReady()
        }
    }
    LaunchedEffect(pendingCookie) {
        if (pendingCookie != null) {
            delay(1200)
            submitIfReady()
        }
    }
    LaunchedEffect(error) {
        if (error != null) {
            // Verification failed. Let the retry action start a fresh capture.
            submitted = false
            pendingCookie = null
            capturedVisitor = null
        }
    }

    fun captureFrom(view: WebView, url: String?) {
        if (url?.startsWith("https://music.youtube.com") != true) return
        CookieManager.getInstance().flush()
        val cookie = CookieManager.getInstance().getCookie(url)
        if (!cookie.isNullOrBlank() && hasAuthCookie(cookie)) {
            pendingCookie = cookie
            // The JS bridge normally provides this on page load. Asking again here covers
            // redirects that happen after the first page-finished callback.
            view.loadUrl(
                "javascript:try{VYBEAndroid.onRetrieveVisitorData(window.yt && window.yt.config_ ? window.yt.config_.VISITOR_DATA : null)}catch(e){}"
            )
        }
    }

    fun restartSignIn() {
        submitted = false
        pendingCookie = null
        capturedVisitor = null
        webView?.loadUrl(LOGIN_URL)
    }

    BackHandler {
        val view = webView
        when {
            view?.canGoBack() == true -> view.goBack()
            !isSigningIn -> currentOnDismiss()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
        }
    }

    Dialog(
        onDismissRequest = { if (!isSigningIn) currentOnDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = currentOnDismiss,
                        enabled = !isSigningIn
                    ) {
                        Icon(
                            imageVector = MaterialSymbolIcon("close"),
                            contentDescription = stringResource(R.string.ui_close)
                        )
                    }
                    Text(
                        text = stringResource(R.string.youtube_music_login_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    if (isSigningIn) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 16.dp)
                                .size(22.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            WebView(context).apply {
                                webView = this
                                val createdWebView = this
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    setSupportZoom(true)
                                    builtInZoomControls = true
                                    displayZoomControls = false
                                }
                                CookieManager.getInstance().apply {
                                    setAcceptCookie(true)
                                    setAcceptThirdPartyCookies(createdWebView, true)
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun doUpdateVisitedHistory(
                                        view: WebView,
                                        url: String,
                                        isReload: Boolean
                                    ) {
                                        captureFrom(view, url)
                                    }

                                    override fun onPageFinished(view: WebView, url: String?) {
                                        if (url?.startsWith("https://music.youtube.com") == true) {
                                            view.loadUrl(
                                                "javascript:try{VYBEAndroid.onRetrieveVisitorData(window.yt && window.yt.config_ ? window.yt.config_.VISITOR_DATA : null)}catch(e){}"
                                            )
                                        }
                                        captureFrom(view, url)
                                    }
                                }
                                addJavascriptInterface(
                                    object {
                                        @JavascriptInterface
                                        fun onRetrieveVisitorData(value: String?) {
                                            val visitor = value?.takeIf { it.isNotBlank() }
                                            post {
                                                if (visitor != null) capturedVisitor = visitor
                                            }
                                        }
                                    },
                                    "VYBEAndroid"
                                )

                                if (switchAccount) {
                                    // The app's saved cookie is untouched until the new account is
                                    // verified. Clearing the WebView session only forces Google to
                                    // show its account chooser instead of silently reusing the old
                                    // account.
                                    CookieManager.getInstance().removeAllCookies {
                                        CookieManager.getInstance().flush()
                                        post { loadUrl(LOGIN_URL) }
                                    }
                                } else {
                                    loadUrl(LOGIN_URL)
                                }
                            }
                        }
                    )

                    if (isSigningIn) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(48.dp))
                                Text(
                                    text = stringResource(R.string.youtube_music_login_loading),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.youtube_music_privacy_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }
                    } else if (error != null) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer
                                    )
                                ) {
                                    Text(
                                        text = error,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(20.dp)
                                    )
                                }
                                Row(
                                    modifier = Modifier.padding(top = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Button(onClick = ::restartSignIn) {
                                        Text(stringResource(R.string.onboarding_retry))
                                    }
                                    OutlinedButton(onClick = currentOnDismiss) {
                                        Text(stringResource(R.string.ui_close))
                                    }
                                }
                            }
                        }
                    }
                }

                if (!isSigningIn && error == null) {
                    Text(
                        text = stringResource(R.string.youtube_music_login_waiting),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 12.dp)
                    )
                }
            }
        }
    }
}

private const val LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&passive=true&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26next%3Dhttps%253A%252F%252Fmusic.youtube.com%252F"

private fun hasAuthCookie(cookie: String): Boolean =
    cookie.contains("SAPISID=") ||
        cookie.contains("__Secure-3PAPISID=") ||
        cookie.contains("__Secure-1PAPISID=")
