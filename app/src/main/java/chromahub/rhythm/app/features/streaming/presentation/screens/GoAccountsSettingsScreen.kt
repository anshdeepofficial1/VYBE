/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.presentation.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import chromahub.rhythm.app.R
import chromahub.rhythm.app.features.streaming.data.provider.YouTubeMusicAccountMode
import chromahub.rhythm.app.features.streaming.presentation.components.YouTubeMusicAccountCard
import chromahub.rhythm.app.features.streaming.presentation.viewmodel.StreamingMusicViewModel
import chromahub.rhythm.app.shared.presentation.components.common.CollapsibleHeaderScreen
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.ui.LocalMiniPlayerPadding
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun GoAccountsSettingsScreen(
    onBackClick: () -> Unit,
    viewModel: StreamingMusicViewModel = viewModel()
) {
    val youtubeAccount by viewModel.youtubeAccount.collectAsState()
    val isYouTubeSigningIn by viewModel.isYouTubeSigningIn.collectAsState()
    val youtubeSignInError by viewModel.youtubeSignInError.collectAsState()
    var showYouTubeLogin by remember { mutableStateOf(false) }
    var switchYouTubeAccount by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    var showContent by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        showContent = true
        viewModel.refreshYouTubeAccountProfileIfMissing()
    }

    val contentAlpha by animateFloatAsState(
        targetValue = if (showContent) 1f else 0f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "accountsAlpha"
    )
    val contentOffset by animateFloatAsState(
        targetValue = if (showContent) 0f else 18f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "accountsOffset"
    )

    CollapsibleHeaderScreen(
        title = stringResource(R.string.settings_accounts),
        showBackButton = true,
        onBackClick = {
            showContent = false
            scope.launch {
                delay(280)
                onBackClick()
            }
        },
        headerContent = {
            val containerColor = if (youtubeAccount.isSignedIn) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = containerColor),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(48.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = MaterialSymbolIcon("account_circle"),
                                contentDescription = null,
                                tint = if (youtubeAccount.isSignedIn) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(30.dp)
                            )
                            val avatarUrl = youtubeAccount.avatarUrl
                            if (youtubeAccount.isSignedIn && !avatarUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = avatarUrl,
                                    contentDescription = youtubeAccount.displayName ?: stringResource(R.string.settings_accounts),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(CircleShape)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                youtubeAccount.isSignedIn ->
                                    youtubeAccount.displayName?.takeIf { it.isNotBlank() }
                                        ?: youtubeAccount.email?.takeIf { it.isNotBlank() }
                                        ?: "Google Account"
                                youtubeAccount.mode == YouTubeMusicAccountMode.ANONYMOUS ->
                                    stringResource(R.string.youtube_music_anonymous_connected)
                                else -> "Sign in with Google"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = when {
                            youtubeAccount.isSignedIn ->
                                youtubeAccount.email?.takeIf { it.isNotBlank() }
                                    ?: youtubeAccount.channelHandle?.takeIf { it.isNotBlank() }
                                    ?: "Library and playlists synced"
                            youtubeAccount.mode == YouTubeMusicAccountMode.ANONYMOUS ->
                                "Tap below to connect your Google account"
                            else -> "Sync your likes, playlists, and library across sessions"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    ) { modifier ->
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp)
                .graphicsLayer {
                    alpha = contentAlpha
                    translationY = contentOffset
                },
            contentPadding = PaddingValues(bottom = 24.dp + LocalMiniPlayerPadding.current.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                YouTubeMusicAccountCard(
                    account = youtubeAccount,
                    isBusy = isYouTubeSigningIn,
                    onSignIn = {
                        viewModel.clearYouTubeSignInError()
                        switchYouTubeAccount = youtubeAccount.isSignedIn
                        showYouTubeLogin = true
                    },
                    onContinueAnonymous = {
                        viewModel.connectYouTubeAnonymous()
                    },
                    onSignOut = {
                        viewModel.signOutYouTube()
                    },
                    onDisconnect = {
                        viewModel.signOutYouTube()
                    },
                    error = youtubeSignInError
                )
            }
        }
    }

    if (showYouTubeLogin) {
        YouTubeMusicLoginDialog(
            isSigningIn = isYouTubeSigningIn,
            error = youtubeSignInError,
            switchAccount = switchYouTubeAccount,
            onSignedIn = { cookie, visitorData ->
                showYouTubeLogin = false
                switchYouTubeAccount = false
                viewModel.signInYouTube(cookie, visitorData)
            },
            onDismiss = {
                showYouTubeLogin = false
                switchYouTubeAccount = false
                viewModel.clearYouTubeSignInError()
            }
        )
    }
}
