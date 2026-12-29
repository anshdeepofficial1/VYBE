/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3WindowSizeClassApi::class)

package chromahub.rhythm.app.features.local.presentation.screens

import chromahub.rhythm.app.shared.presentation.components.icons.RhythmIcons
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.common.CircularDownloadStatusIcon
import chromahub.rhythm.app.shared.presentation.components.theme.RhythmHomeMoodBanner
import chromahub.rhythm.app.shared.presentation.theme.dynamic.LocalRhythmDynamicTheme
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeEffectTrigger
import chromahub.rhythm.app.shared.presentation.components.common.DownloadCardProgressFill
import chromahub.rhythm.app.shared.presentation.components.common.DownloadCardBottomProgressBar
import chromahub.rhythm.app.ui.LocalMiniPlayerPadding
import chromahub.rhythm.app.features.streaming.presentation.components.StreamingServiceStateCard
import chromahub.rhythm.app.features.streaming.data.repository.StreamingServiceSession
import chromahub.rhythm.app.features.streaming.domain.model.StreamingSong
import chromahub.rhythm.app.features.streaming.domain.model.StreamingAlbum
import chromahub.rhythm.app.features.streaming.domain.model.StreamingArtist
import chromahub.rhythm.app.features.streaming.domain.model.StreamingPlaylist
import chromahub.rhythm.app.features.streaming.domain.model.StreamingHomeSection
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.PlaylistOverflowBottomSheet
import chromahub.rhythm.app.util.ShareUtils
import chromahub.rhythm.app.features.streaming.domain.model.StreamingServiceId
import chromahub.rhythm.app.features.streaming.presentation.model.StreamingServiceOptions
import chromahub.rhythm.app.features.streaming.presentation.viewmodel.StreamingMusicViewModel
import chromahub.rhythm.app.shared.presentation.components.Material3SettingsGroup
import chromahub.rhythm.app.shared.presentation.components.Material3SettingsItem
import chromahub.rhythm.app.features.streaming.presentation.screens.toLibrarySong
import chromahub.rhythm.app.features.streaming.presentation.screens.toLibraryAlbum
import chromahub.rhythm.app.features.streaming.presentation.screens.toLibraryArtist
import chromahub.rhythm.app.util.ArtistSeparator
import chromahub.rhythm.app.util.rememberOffMain

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.draw.shadow
import androidx.compose.material3.carousel.CarouselDefaults
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.WindowHeightSizeClass
import chromahub.rhythm.app.shared.presentation.components.common.RhythmGuardCard
import chromahub.rhythm.app.shared.data.repository.PlaybackStatsRepository
import chromahub.rhythm.app.shared.data.repository.StatsTimeRange
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import chromahub.rhythm.app.shared.presentation.components.common.CollapsibleHeaderScreen
import chromahub.rhythm.app.shared.presentation.components.common.HeaderAction
import chromahub.rhythm.app.shared.presentation.components.common.HeaderActionGroup
import androidx.compose.foundation.layout.statusBarsPadding
import chromahub.rhythm.app.ui.theme.festive.FestiveConfig
import chromahub.rhythm.app.ui.theme.festive.FestiveThemeEngine
import chromahub.rhythm.app.shared.data.model.AppSettings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import chromahub.rhythm.app.util.PerformIfEnabled
import chromahub.rhythm.app.util.HapticUtils
import chromahub.rhythm.app.util.HapticType
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.data.model.Album
import chromahub.rhythm.app.shared.data.model.Artist
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.presentation.components.player.MiniPlayer
import chromahub.rhythm.app.features.local.presentation.components.settings.HomeSectionOrderBottomSheet
import chromahub.rhythm.app.shared.presentation.components.common.M3PlaceholderType
import chromahub.rhythm.app.shared.presentation.components.common.ShimmerBox
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveFilledButton
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveFilledTonalButton
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveOutlinedButton
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveFilledIconButton
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveFilledTonalIconButton
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveLargeIconButton
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveCard
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveElevatedCard
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveShapes
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveShapeTarget
import chromahub.rhythm.app.shared.presentation.components.common.rememberExpressiveShapeFor
import chromahub.rhythm.app.shared.presentation.theme.ExpressiveMaterialShape
import chromahub.rhythm.app.shared.presentation.theme.rememberExpressiveShape
import chromahub.rhythm.app.shared.presentation.components.common.RhythmGroupedButton
import chromahub.rhythm.app.shared.presentation.components.common.RhythmButtonWeighted
import chromahub.rhythm.app.shared.presentation.components.common.RhythmButtonSize
import chromahub.rhythm.app.shared.presentation.components.common.ActionProgressLoader
import chromahub.rhythm.app.shared.presentation.components.common.NetworkOperationLoader
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveAnimatedCounter
import chromahub.rhythm.app.shared.presentation.components.common.horizontalEdgeBlend

import chromahub.rhythm.app.shared.presentation.components.bottomsheets.AddToPlaylistBottomSheet
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.SongOverflowBottomSheet
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.SongInfoBottomSheet
import chromahub.rhythm.app.shared.presentation.components.AudioQualityBadges
import chromahub.rhythm.app.shared.presentation.components.AudioQualityIcon
import chromahub.rhythm.app.util.ImageUtils
import chromahub.rhythm.app.util.M3ImageUtils
import chromahub.rhythm.app.shared.presentation.viewmodel.AppVersion
import chromahub.rhythm.app.shared.presentation.components.dialogs.CreatePlaylistDialog
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import java.util.Calendar
import kotlin.random.Random
import androidx.core.text.HtmlCompat
import androidx.compose.ui.res.stringResource
import chromahub.rhythm.app.util.windowScreenWidthDp
import chromahub.rhythm.app.util.windowScreenHeightDp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    musicViewModel: chromahub.rhythm.app.viewmodel.MusicViewModel,
    songs: List<Song>,
    albums: List<Album>,
    artists: List<Artist>,
    recentlyPlayed: List<Song>,
    currentSong: Song?,
    isPlaying: Boolean,
    onSongClick: (Song) -> Unit,
    onAlbumClick: (Album) -> Unit,
    onArtistClick: (Artist) -> Unit,
    onPlayPause: () -> Unit,
    onPlayerClick: () -> Unit,
    onViewAllSongs: () -> Unit,
    onViewAllAlbums: () -> Unit,
    onViewAllArtists: () -> Unit,
    onSkipNext: () -> Unit = {},
    onSearchClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onNavigateToLibrary: () -> Unit = {},
    onAddToQueue: (Song) -> Unit = {},
    onAddSongToPlaylist: (Song, String) -> Unit = { _, _ -> },
    onNavigateToPlaylist: (String) -> Unit = {},
    onCreatePlaylist: (String) -> Unit = { _ -> },
    onNavigateToStats: () -> Unit = {},
    onNavigateToRhythmGuard: () -> Unit = {},
    onNavigateToArtist: (Artist) -> Unit = {},
    isStreamingMode: Boolean = false,
    streamingViewModel: chromahub.rhythm.app.features.streaming.presentation.viewmodel.StreamingMusicViewModel? = null,
    streamingSongs: List<Song> = emptyList(),
    streamingAlbums: List<Album> = emptyList(),
    streamingArtists: List<Artist> = emptyList(),
    streamingPlaylists: List<chromahub.rhythm.app.shared.data.model.Playlist> = emptyList(),
    streamingRecentlyPlayed: List<Song> = emptyList(),
    streamingServiceName: String = "",
    streamingServiceConnected: Boolean = false,
    streamingIsLoading: Boolean = false,
    streamingError: String? = null,
    onConfigureService: (String) -> Unit = {},
    onSwitchToLocalMode: () -> Unit = {},
    onStreamingNavigateToArtist: (chromahub.rhythm.app.features.streaming.domain.model.StreamingArtist) -> Unit = {},
    onStreamingNavigateToAlbum: (chromahub.rhythm.app.features.streaming.domain.model.StreamingAlbum) -> Unit = {},
    onStreamingNavigateToPlaylist: (chromahub.rhythm.app.features.streaming.domain.model.StreamingPlaylist) -> Unit = {},
    onStreamingPlayQueue: (List<chromahub.rhythm.app.features.streaming.domain.model.StreamingSong>, Int, Boolean) -> Unit = { _, _, _ -> },
    onStreamingShuffleQueue: (List<chromahub.rhythm.app.features.streaming.domain.model.StreamingSong>) -> Unit = {},
    onViewAllDownloads: () -> Unit = {}
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val coroutineScope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val isTablet = windowScreenWidthDp() >= 600
    val isLandscapeTablet = isTablet && windowScreenWidthDp() > windowScreenHeightDp()
    val appSettings = remember { AppSettings.getInstance(context) }

    // Home header customization
    val headerDisplayMode by appSettings.homeHeaderDisplayMode.collectAsState()
    val showAppIcon by appSettings.homeShowAppIcon.collectAsState()
    val iconVisibilityMode by appSettings.homeAppIconVisibility.collectAsState()
    val floatingNavigationBar by appSettings.floatingNavigationBar.collectAsState()

    // State for AddToPlaylist bottom sheet
    var showAddToPlaylistSheet by remember { mutableStateOf(false) }
    var selectedSongForPlaylist by remember { mutableStateOf<Song?>(null) }
    val addToPlaylistSheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }

    // Song info bottom sheet state
    var showSongInfoSheet by remember { mutableStateOf(false) }

    // State for tap & hold (long press) song options
    var songForOverflow by remember { mutableStateOf<Song?>(null) }
    var selectedPlaylistForOverflow by remember { mutableStateOf<StreamingPlaylist?>(null) }

    // Home section order bottom sheet state
    var showHomeSectionOrderSheet by remember { mutableStateOf(false) }
    var showFindSongSheet by remember { mutableStateOf(false) }
    var showNotificationInboxSheet by remember { mutableStateOf(false) }
    val inboxNotifications by chromahub.rhythm.app.util.NotificationInboxRepository.notificationsFlow(context).collectAsState()
    val unreadNotificationCount = remember(inboxNotifications) { inboxNotifications.count { !it.isRead } }

    val isLibraryRefreshing by musicViewModel.isLibraryRefreshing.collectAsState()
    var streamingIsRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(streamingIsLoading) {
        if (!streamingIsLoading) streamingIsRefreshing = false
    }

    // Pending write request for metadata editing (Android 11+)
    val pendingWriteRequest by musicViewModel.pendingWriteRequest.collectAsState()

    var pendingMetadataEditCompleteCallback by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }

    // Write permission launcher for Android 11+ metadata editing
    val writePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            if (musicViewModel.pendingBatchWriteRequest.value != null) {
                musicViewModel.completeBatchMetadataWriteAfterPermission(
                    onSuccess = {
                        Toast.makeText(context, R.string.localnavigation_metadata_saved_successfully, Toast.LENGTH_SHORT).show()
                    },
                    onError = { errorMessage ->
                        Toast.makeText(context, errorMessage, Toast.LENGTH_LONG).show()
                    }
                )
            } else {
                musicViewModel.completeMetadataWriteAfterPermission(
                    onSuccess = {
                        Toast.makeText(context, R.string.localnavigation_metadata_saved_successfully, Toast.LENGTH_SHORT).show()
                        pendingMetadataEditCompleteCallback?.invoke(true)
                        pendingMetadataEditCompleteCallback = null
                    },
                    onError = { errorMessage ->
                        Toast.makeText(context, errorMessage, Toast.LENGTH_LONG).show()
                        pendingMetadataEditCompleteCallback?.invoke(false)
                        pendingMetadataEditCompleteCallback = null
                    }
                )
            }
        } else {
            if (musicViewModel.pendingBatchWriteRequest.value != null) {
                musicViewModel.cancelPendingBatchMetadataWrite()
            } else {
                musicViewModel.cancelPendingMetadataWrite()
                pendingMetadataEditCompleteCallback?.invoke(false)
                pendingMetadataEditCompleteCallback = null
            }
            Toast.makeText(context, R.string.localnavigation_permission_denied_changes_saved, Toast.LENGTH_LONG).show()
        }
    }

    // Select featured content from all albums (enhanced selection)
    val featuredContent = albums

    // Get all unique artists
    val availableArtists = remember(artists) {
        artists.sortedBy { it.name }
    }

    val quickPicks = songs.take(8)
    val topArtists = availableArtists

    // Enhanced filtering for new releases
    val currentYear = Calendar.getInstance().get(Calendar.YEAR)
    val currentYearReleases = remember(albums, currentYear) {
        albums.filter { it.year == currentYear }
            .ifEmpty {
                albums.sortedByDescending { it.year }.take(6)
            }
    }

    // Enhanced recently added songs
    val recentlyAddedSongs by rememberOffMain(emptyList<Song>(), songs) {
        val oneMonthAgo = Calendar.getInstance().apply { add(Calendar.MONTH, -1) }.timeInMillis
        songs.filter { it.dateAdded >= oneMonthAgo }
            .sortedByDescending { it.dateAdded }
    }

    // Enhanced recently added albums
    val recentlyAddedAlbums by rememberOffMain(emptyList<Album>(), albums, songs) {
        val oneMonthAgo = Calendar.getInstance().apply { add(Calendar.MONTH, -1) }.timeInMillis
        val recentSongIds = songs.filter { it.dateAdded >= oneMonthAgo }.map { it.id }.toSet()
        albums.filter { album ->
            album.songs.any { song -> song.id in recentSongIds }
        }.sortedByDescending { album ->
            album.songs.mapNotNull { song ->
                if (song.id in recentSongIds) song.dateAdded else null
            }.maxOfOrNull { it } ?: 0L
        }
    }



    val homeDownloadedSongs = streamingViewModel?.downloadedSongs?.collectAsState()?.value ?: emptyList()
    val homeDownloadedSongSizesById = streamingViewModel?.downloadedSongSizesById?.collectAsState()?.value ?: emptyMap()
    val homeDownloadingSongIds = streamingViewModel?.downloadingSongIds?.collectAsState()?.value ?: emptySet()
    val homeDownloadedSongIds = remember(homeDownloadedSongs) { homeDownloadedSongs.map { it.id }.toSet() }
    val rawHomeSections = streamingViewModel?.homeSections?.collectAsState()?.value ?: emptyList()
    var pendingRemoveDownloadSongId by remember { mutableStateOf<String?>(null) }
    var pendingRemoveDownloadSongTitle by remember { mutableStateOf<String?>(null) }

    if (pendingRemoveDownloadSongId != null && streamingViewModel != null) {
        val targetId = pendingRemoveDownloadSongId!!
        val targetTitle = pendingRemoveDownloadSongTitle.orEmpty()
        val sizeText = chromahub.rhythm.app.shared.presentation.components.common
            .formatDownloadFileSize(homeDownloadedSongSizesById[targetId] ?: 0L)
            .takeIf { it.isNotBlank() }
            ?.let { " ($it)" }
            .orEmpty()
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {
                pendingRemoveDownloadSongId = null
                pendingRemoveDownloadSongTitle = null
            },
            title = { Text("Delete downloaded song?") },
            text = {
                Text(
                    if (targetTitle.isNotBlank()) "Remove \"$targetTitle\"$sizeText from offline downloads?"
                    else "Remove this song$sizeText from offline downloads?"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        streamingViewModel.removeDownload(targetId)
                        pendingRemoveDownloadSongId = null
                        pendingRemoveDownloadSongTitle = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingRemoveDownloadSongId = null
                        pendingRemoveDownloadSongTitle = null
                    }
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Song info bottom sheet
    if (showSongInfoSheet && selectedSongForPlaylist != null) {
        val songForInfo = selectedSongForPlaylist!!
        SongInfoBottomSheet(
            song = songForInfo,
            onDismiss = { showSongInfoSheet = false },
            appSettings = AppSettings.getInstance(context),
            isStreamingMode = isStreamingMode,
            isDownloaded = homeDownloadedSongIds.contains(songForInfo.id),
            isDownloading = homeDownloadingSongIds.contains(songForInfo.id),
            onToggleDownload = if (isStreamingMode && streamingViewModel != null) ({
                if (homeDownloadedSongIds.contains(songForInfo.id)) {
                    pendingRemoveDownloadSongId = songForInfo.id
                    pendingRemoveDownloadSongTitle = songForInfo.title
                } else {
                    val orig = streamingViewModel.allSongs.value.firstOrNull { it.id == songForInfo.id }
                        ?: streamingViewModel.recommendations.value.firstOrNull { it.id == songForInfo.id }
                    if (orig != null) {
                        streamingViewModel.downloadSong(orig)
                    } else {
                        streamingViewModel.downloadSongById(songForInfo.id)
                    }
                }
            }) else null,
            onEditSong = { title, artist, album, genre, year, trackNumber, artworkUri, removeArtwork, albumArtist, composer, discNumber, onComplete ->
                pendingMetadataEditCompleteCallback = onComplete
                musicViewModel.saveMetadataChanges(
                    song = selectedSongForPlaylist!!,
                    title = title,
                    artist = artist,
                    album = album,
                    genre = genre,
                    year = year,
                    trackNumber = trackNumber,
                    artworkUri = artworkUri,
                    removeArtwork = removeArtwork,
                    albumArtist = albumArtist,
                    composer = composer,
                    discNumber = discNumber,
                    onSuccess = { fileWriteSucceeded ->
                        if (fileWriteSucceeded) {
                            Toast.makeText(context, R.string.localnavigation_metadata_saved_successfully_to, Toast.LENGTH_SHORT).show()
                        }
                        pendingMetadataEditCompleteCallback?.invoke(true)
                        pendingMetadataEditCompleteCallback = null
                    },
                    onError = { errorMessage ->
                        Toast.makeText(context, errorMessage, Toast.LENGTH_LONG).show()
                        pendingMetadataEditCompleteCallback?.invoke(false)
                        pendingMetadataEditCompleteCallback = null
                    },
                    onPermissionRequired = { pendingRequest ->
                        try {
                            val intentSenderRequest = androidx.activity.result.IntentSenderRequest.Builder(
                                pendingRequest.intentSender
                            ).build()
                            writePermissionLauncher.launch(intentSenderRequest)
                        } catch (e: Exception) {
                            Toast.makeText(
                                context,
                                "Failed to request permission: ${e.message}",
                                Toast.LENGTH_LONG
                            ).show()
                            musicViewModel.cancelPendingMetadataWrite()
                            pendingMetadataEditCompleteCallback?.invoke(false)
                            pendingMetadataEditCompleteCallback = null
                        }
                    }
                )
            }
        )
    }

    // Tap & Hold Context Menu for Home screen songs
    if (songForOverflow != null) {
        val targetSong = songForOverflow!!
        SongOverflowBottomSheet(
            song = targetSong,
            onDismiss = { songForOverflow = null },
            onPlay = {
                onSongClick(targetSong)
                songForOverflow = null
            },
            onPlayNext = {
                musicViewModel.playNext(targetSong)
                android.widget.Toast.makeText(context, "Playing next: ${targetSong.title}", android.widget.Toast.LENGTH_SHORT).show()
                songForOverflow = null
            },
            onAddToQueue = {
                musicViewModel.addSongToQueue(targetSong)
                android.widget.Toast.makeText(context, "Added to queue: ${targetSong.title}", android.widget.Toast.LENGTH_SHORT).show()
                songForOverflow = null
            },
            onAddToPlaylist = {
                selectedSongForPlaylist = targetSong
                showAddToPlaylistSheet = true
                songForOverflow = null
            },
            onShowSongInfo = {
                selectedSongForPlaylist = targetSong
                showSongInfoSheet = true
                songForOverflow = null
            },
            onShare = {
                chromahub.rhythm.app.util.ShareUtils.shareSong(context, targetSong)
                songForOverflow = null
            },
            isDownloaded = homeDownloadedSongIds.contains(targetSong.id),
            isDownloading = homeDownloadingSongIds.contains(targetSong.id),
            onToggleDownload = if (isStreamingMode && streamingViewModel != null) ({
                if (homeDownloadedSongIds.contains(targetSong.id)) {
                    pendingRemoveDownloadSongId = targetSong.id
                    pendingRemoveDownloadSongTitle = targetSong.title
                } else {
                    val orig = streamingViewModel.allSongs.value.firstOrNull { it.id == targetSong.id }
                        ?: streamingViewModel.recommendations.value.firstOrNull { it.id == targetSong.id }
                    if (orig != null) {
                        streamingViewModel.downloadSong(orig)
                    } else {
                        streamingViewModel.downloadSongById(targetSong.id)
                    }
                }
                songForOverflow = null
            }) else null
        )
    }

    if (selectedPlaylistForOverflow != null) {
        val targetPlaylist = selectedPlaylistForOverflow!!
        PlaylistOverflowBottomSheet(
            playlist = targetPlaylist,
            onDismiss = { selectedPlaylistForOverflow = null },
            onPlay = {
                streamingViewModel?.playPlaylist(targetPlaylist)
                selectedPlaylistForOverflow = null
            },
            onPlayNext = {
                val tracks = targetPlaylist.getTracks()
                if (tracks.isNotEmpty()) {
                    tracks.reversed().forEach { musicViewModel.playNext(it.toLibrarySong()) }
                    Toast.makeText(context, "Playing next: ${targetPlaylist.name}", Toast.LENGTH_SHORT).show()
                }
                selectedPlaylistForOverflow = null
            },
            onAddToQueue = {
                val tracks = targetPlaylist.getTracks()
                if (tracks.isNotEmpty()) {
                    tracks.forEach { musicViewModel.addSongToQueue(it.toLibrarySong()) }
                    Toast.makeText(context, "Added to queue: ${targetPlaylist.name}", Toast.LENGTH_SHORT).show()
                }
                selectedPlaylistForOverflow = null
            },
            onDownload = {
                val tracks = targetPlaylist.getTracks()
                if (tracks.isNotEmpty() && streamingViewModel != null) {
                    tracks.forEach { streamingViewModel.downloadSongById(it.id) }
                    Toast.makeText(context, "Downloading ${tracks.size} songs from ${targetPlaylist.name}", Toast.LENGTH_SHORT).show()
                }
                selectedPlaylistForOverflow = null
            },
            onShare = {
                ShareUtils.shareStreamingSong(
                    context = context,
                    id = targetPlaylist.id,
                    title = targetPlaylist.name,
                    artist = "Playlist",
                    artworkUri = targetPlaylist.artworkUri
                )
                selectedPlaylistForOverflow = null
            }
        )
    }

    if (showAddToPlaylistSheet && selectedSongForPlaylist != null) {
        val localPlaylists by musicViewModel.playlists.collectAsState()
        val sheetPlaylists = if (isStreamingMode && streamingViewModel != null) streamingPlaylists else localPlaylists

        AddToPlaylistBottomSheet(
            song = selectedSongForPlaylist!!,
            playlists = sheetPlaylists,
            onDismissRequest = { showAddToPlaylistSheet = false },
            onAddToPlaylist = { playlist ->
                val chosenSong = selectedSongForPlaylist!!
                if (isStreamingMode && streamingViewModel != null) {
                    val target = streamingViewModel.resolveStreamingSongFromLocal(chosenSong)
                    streamingViewModel.addSongToPlaylist(playlist.id, target)
                } else {
                    onAddSongToPlaylist(chosenSong, playlist.id)
                }
                coroutineScope.launch {
                    addToPlaylistSheetState.hide()
                }.invokeOnCompletion {
                    if (!addToPlaylistSheetState.isVisible) {
                        showAddToPlaylistSheet = false
                    }
                }
            },
            onCreateNewPlaylist = {
                coroutineScope.launch {
                    addToPlaylistSheetState.hide()
                }.invokeOnCompletion {
                    if (!addToPlaylistSheetState.isVisible) {
                        showAddToPlaylistSheet = false
                        showCreatePlaylistDialog = true
                    }
                }
            },
            sheetState = addToPlaylistSheetState
        )
    }

    if (showNotificationInboxSheet) {
        chromahub.rhythm.app.shared.presentation.components.bottomsheets.NotificationInboxBottomSheet(
            notifications = inboxNotifications,
            onDismissRequest = { showNotificationInboxSheet = false },
            onNotificationClick = { entry ->
                chromahub.rhythm.app.util.NotificationInboxRepository.markAsRead(context, entry.id)
                showNotificationInboxSheet = false
                entry.toDeepLinkTarget()?.let { target ->
                    chromahub.rhythm.app.util.NotificationDeepLinkCoordinator.emit(target)
                }
            },
            onMarkAsRead = { id ->
                chromahub.rhythm.app.util.NotificationInboxRepository.markAsRead(context, id)
            },
            onMarkAllAsRead = {
                chromahub.rhythm.app.util.NotificationInboxRepository.markAllAsRead(context)
            },
            onDeleteNotification = { id ->
                chromahub.rhythm.app.util.NotificationInboxRepository.deleteNotification(context, id)
            },
            onClearAll = {
                chromahub.rhythm.app.util.NotificationInboxRepository.clearAll(context)
            }
        )
    }

    if (showFindSongSheet) {
        chromahub.rhythm.app.features.streaming.presentation.components.bottomsheets.FindSongBottomSheet(
            onDismissRequest = { showFindSongSheet = false },
            onPlayRecognizedSong = { recognized ->
                val searchQuery = "${recognized.artist} ${recognized.title}".trim()
                coroutineScope.launch {
                    val results = streamingViewModel?.searchSongsDirectly(searchQuery) ?: emptyList()
                    val songToPlay = chromahub.rhythm.app.features.streaming.domain.recognition.RecognizedSongMatcher
                        .selectBestMatch(results, recognized.title, recognized.artist)
                    if (songToPlay != null) {
                        streamingViewModel?.playSongAt(songToPlay, 0L)
                    } else {
                        streamingViewModel?.search(searchQuery)
                    }
                }
                showFindSongSheet = false
            },
            onPlayRecognizedSongAt = { recognized, positionMs ->
                val searchQuery = "${recognized.artist} ${recognized.title}".trim()
                coroutineScope.launch {
                    val results = streamingViewModel?.searchSongsDirectly(searchQuery) ?: emptyList()
                    val songToPlay = chromahub.rhythm.app.features.streaming.domain.recognition.RecognizedSongMatcher
                        .selectBestMatch(results, recognized.title, recognized.artist)
                    if (songToPlay != null) {
                        if (positionMs > 0L) {
                            streamingViewModel?.playSongAt(songToPlay, positionMs)
                        } else {
                            streamingViewModel?.playSong(songToPlay)
                        }
                    } else {
                        streamingViewModel?.search(searchQuery)
                    }
                }
                showFindSongSheet = false
            },
            onSearchTrack = { recognized ->
                val searchQuery = "${recognized.artist} ${recognized.title}".trim()
                streamingViewModel?.search(searchQuery)
                showFindSongSheet = false
            }
        )
    }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onDismiss = { 
                showCreatePlaylistDialog = false
                selectedSongForPlaylist = null
            },
            onConfirm = { name ->
                if (isStreamingMode && streamingViewModel != null) {
                    streamingViewModel.createPlaylist(name)
                } else {
                    musicViewModel.createPlaylist(name)
                }
                showCreatePlaylistDialog = false
                selectedSongForPlaylist = null
            },
            song = selectedSongForPlaylist,
            onConfirmWithSong = { name ->
                selectedSongForPlaylist?.let { song ->
                    if (isStreamingMode && streamingViewModel != null) {
                        val target = streamingViewModel.resolveStreamingSongFromLocal(song)
                        streamingViewModel.createPlaylist(name, listOf(target))
                    } else {
                        musicViewModel.createPlaylist(name, listOf(song)) { message ->
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        }
                    }
                } ?: run {
                    if (isStreamingMode && streamingViewModel != null) {
                        streamingViewModel.createPlaylist(name)
                    } else {
                        musicViewModel.createPlaylist(name)
                    }
                }
                showCreatePlaylistDialog = false
                selectedSongForPlaylist = null
            }
        )
    }

    if (showHomeSectionOrderSheet) {
        if (isStreamingMode) {
            chromahub.rhythm.app.features.streaming.presentation.components.settings.StreamingHomeSectionOrderBottomSheet(
                onDismiss = { showHomeSectionOrderSheet = false },
                appSettings = AppSettings.getInstance(context),
                dynamicSections = rawHomeSections
            )
        } else {
            HomeSectionOrderBottomSheet(
                onDismiss = { showHomeSectionOrderSheet = false },
                appSettings = AppSettings.getInstance(context)
            )
        }
    }

    val homeHeaderActions = buildList {
        val showReorder = !isLandscapeTablet
        val showSettings = isStreamingMode || !isLandscapeTablet

        if (showReorder) {
            add(
                HeaderAction(
                    icon = RhythmIcons.Edit,
                    contentDescription = context.getString(R.string.cd_reorder_home_sections),
                    onClick = {
                        HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                        showHomeSectionOrderSheet = true
                    }
                )
            )
        }
        add(
            HeaderAction(
                contentDescription = "Search Song",
                onClick = {
                    HapticUtils.performHapticFeedback(context, haptics, HapticType.LIGHT)
                    showFindSongSheet = true
                },
                content = {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_find_song),
                        contentDescription = "Search Song",
                        modifier = Modifier.size(21.dp)
                    )
                }
            )
        )
        add(
            HeaderAction(
                contentDescription = context.getString(R.string.notifications_inbox_title),
                onClick = {
                    HapticUtils.performHapticFeedback(context, haptics, HapticType.LIGHT)
                    showNotificationInboxSheet = true
                },
                content = {
                    Box(
                        modifier = Modifier.size(width = 32.dp, height = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (unreadNotificationCount > 0) {
                                chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon(
                                    "notifications_active",
                                    filled = true
                                )
                            } else {
                                chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon(
                                    "notifications",
                                    filled = false
                                )
                            },
                            contentDescription = context.getString(R.string.notifications_inbox_title),
                            modifier = Modifier.size(21.dp)
                        )
                        if (unreadNotificationCount > 0) {
                            androidx.compose.material3.Surface(
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                shape = CircleShape,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .height(15.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                ) {
                                    Text(
                                        text = if (unreadNotificationCount > 99) "99+" else unreadNotificationCount.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.sp,
                                            lineHeight = 11.sp
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            )
        )
        if (showSettings) {
            add(
                HeaderAction(
                    icon = RhythmIcons.Settings,
                    contentDescription = context.getString(R.string.home_settings_cd),
                    onClick = {
                        HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                        onSettingsClick()
                    }
                )
            )
        }
    }

    CollapsibleHeaderScreen(
        title = if (isStreamingMode) context.getString(R.string.streaming_integration_title) else context.getString(R.string.home_title),
        headerDisplayMode = headerDisplayMode,
        alwaysCollapsed = isStreamingMode,
        showAppIcon = showAppIcon,
        iconVisibilityMode = iconVisibilityMode,
        compactHeader = isStreamingMode,
        contentBehindHeader = isStreamingMode,
        showVybeGoWordmark = isStreamingMode,
        hideTopBar = isStreamingMode,
        headerActions = if (isStreamingMode) emptyList() else homeHeaderActions,
    ) { modifier ->
        if (isStreamingMode) {
            StreamingHomeBody(
                modifier = modifier
                    .fillMaxSize()
                    .padding(bottom = if (currentSong != null) 0.dp else 0.dp),
                headerActions = homeHeaderActions,
                streamingViewModel = streamingViewModel,
                songs = streamingSongs,
                albums = streamingAlbums,
                artists = streamingArtists,
                playlists = streamingPlaylists,
                recentlyPlayed = if (streamingRecentlyPlayed.isNotEmpty()) streamingRecentlyPlayed else recentlyPlayed,
                serviceName = streamingServiceName,
                serviceConnected = streamingServiceConnected,
                isLoading = streamingIsLoading,
                errorMessage = streamingError,
                onSearchClick = onSearchClick,
                onConfigureService = onConfigureService,
                onSwitchToLocalMode = onSwitchToLocalMode,
                onNavigateToArtist = onStreamingNavigateToArtist,
                onNavigateToAlbum = onStreamingNavigateToAlbum,
                onNavigateToPlaylist = onStreamingNavigateToPlaylist,
                onPlayQueue = onStreamingPlayQueue,
                onShuffleQueue = onStreamingShuffleQueue,
                onViewAllArtists = onViewAllArtists,
                onViewAllDownloads = onViewAllDownloads,
                onNavigateToLibrary = onNavigateToLibrary,
                onSongClick = onSongClick,
                onNavigateToStats = onNavigateToStats,
                onNavigateToRhythmGuard = onNavigateToRhythmGuard,
                musicViewModel = musicViewModel,
                coroutineScope = coroutineScope,
                isRefreshing = streamingIsRefreshing,
                onSongOverflow = { songForOverflow = it },
                onPlaylistOverflow = { selectedPlaylistForOverflow = it },
                onRefresh = {
                    streamingIsRefreshing = true
                    streamingViewModel?.refreshHome()
                }
            )
        } else {
            ModernScrollableContent(
                modifier = modifier
                    .fillMaxSize()
                    .padding(bottom = if (currentSong != null) 0.dp else 0.dp),
                featuredContent = featuredContent,
                albums = albums,
                topArtists = topArtists,
                newReleases = currentYearReleases,
                recentlyAddedSongs = recentlyAddedSongs,
                recentlyAddedAlbums = recentlyAddedAlbums,
                recentlyPlayed = recentlyPlayed,
                songs = songs,
                onSongClick = onSongClick,
                onAlbumClick = onAlbumClick,
                onArtistClick = { artist: Artist ->
                    onNavigateToArtist(artist)
                },
                onViewAllSongs = onViewAllSongs,
                onViewAllAlbums = onViewAllAlbums,
                onViewAllArtists = onViewAllArtists,
                onSearchClick = onSearchClick,
                onSettingsClick = onSettingsClick,
                onNavigateToLibrary = onNavigateToLibrary,
                onNavigateToPlaylist = onNavigateToPlaylist,
                onNavigateToStats = onNavigateToStats,
                onNavigateToRhythmGuard = onNavigateToRhythmGuard,
                musicViewModel = musicViewModel,
                coroutineScope = coroutineScope,
                isRefreshing = isLibraryRefreshing,
                onRefresh = {
                    musicViewModel.refreshLibrary(showMediaScanLoader = false)
                }
            )
        }
    }
}

/**
 * Go-mode (streaming) home body.
 *
 * Renders streaming content through the exact same local Modern* card language:
 * streaming models are converted to local model types by the caller, and play
 * actions are routed back to the streaming view model (which hands off to the
 * shared local player via the playback handler).
 */
@Composable
private fun StreamingInlineTopHeader(
    headerActions: List<HeaderAction>,
    overHeroArtwork: Boolean,
    modifier: Modifier = Modifier
) {
    val foregroundColor = if (overHeroArtwork) Color.White else MaterialTheme.colorScheme.onSurface
    val actionContainerColor = if (overHeroArtwork) {
        Color.Black.copy(alpha = 0.38f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val scrimModifier = if (overHeroArtwork) {
        Modifier.background(
            Brush.verticalGradient(
                listOf(
                    Color.Black.copy(alpha = 0.72f),
                    Color.Black.copy(alpha = 0.34f),
                    Color.Transparent
                )
            )
        )
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(scrimModifier)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                chromahub.rhythm.app.shared.presentation.components.common.ThemedVybeWordmark(
                    drawableRes = R.drawable.vybe_wordmark,
                    contentDescription = "VYBE",
                    defaultTint = foregroundColor,
                    chromaticOffset = 1.dp,
                    modifier = Modifier
                        .width(64.dp)
                        .height(28.dp)
                )
            }

            HeaderActionGroup(
                actions = headerActions,
                containerColor = actionContainerColor,
                contentColor = foregroundColor
            )
        }
    }
}

@Composable
private fun StreamingHomeBody(
    modifier: Modifier = Modifier,
    headerActions: List<HeaderAction> = emptyList(),
    streamingViewModel: chromahub.rhythm.app.features.streaming.presentation.viewmodel.StreamingMusicViewModel?,
    songs: List<Song>,
    albums: List<Album>,
    artists: List<Artist>,
    playlists: List<chromahub.rhythm.app.shared.data.model.Playlist>,
    recentlyPlayed: List<Song>,
    serviceName: String,
    serviceConnected: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    onSearchClick: () -> Unit = {},
    onConfigureService: (String) -> Unit,
    onSwitchToLocalMode: () -> Unit = {},
    onNavigateToArtist: (chromahub.rhythm.app.features.streaming.domain.model.StreamingArtist) -> Unit,
    onNavigateToAlbum: (chromahub.rhythm.app.features.streaming.domain.model.StreamingAlbum) -> Unit,
    onNavigateToPlaylist: (chromahub.rhythm.app.features.streaming.domain.model.StreamingPlaylist) -> Unit,
    onPlayQueue: (List<chromahub.rhythm.app.features.streaming.domain.model.StreamingSong>, Int, Boolean) -> Unit,
    onShuffleQueue: (List<chromahub.rhythm.app.features.streaming.domain.model.StreamingSong>) -> Unit,
    onViewAllArtists: () -> Unit,
    onViewAllDownloads: () -> Unit = {},
    onNavigateToLibrary: () -> Unit,
    onSongClick: (Song) -> Unit,
    onNavigateToStats: () -> Unit = {},
    onNavigateToRhythmGuard: () -> Unit = {},
    onSongOverflow: ((Song) -> Unit)? = null,
    onPlaylistOverflow: ((chromahub.rhythm.app.features.streaming.domain.model.StreamingPlaylist) -> Unit)? = null,
    musicViewModel: chromahub.rhythm.app.viewmodel.MusicViewModel,
    coroutineScope: CoroutineScope,
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {}
) {
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val windowSizeClass = calculateWindowSizeClass(context as android.app.Activity)
    val widthSizeClass = windowSizeClass.widthSizeClass
    val heightSizeClass = windowSizeClass.heightSizeClass
    val scrollState = rememberScrollState()

    val appSettings = AppSettings.getInstance(context)
    val showDiscoverCarousel by appSettings.homeShowDiscoverCarousel.collectAsState()
    val discoverItemCount by appSettings.homeDiscoverItemCount.collectAsState()
    val discoverShowAlbumName by appSettings.homeDiscoverShowAlbumName.collectAsState()
    val discoverShowArtistName by appSettings.homeDiscoverShowArtistName.collectAsState()
    val discoverShowYear by appSettings.homeDiscoverShowYear.collectAsState()
    val discoverShowPlayButton by appSettings.homeDiscoverShowPlayButton.collectAsState()
    val discoverShowGradient by appSettings.homeDiscoverShowGradient.collectAsState()
    val showRhythmGuardSection by appSettings.streamingHomeShowRhythmGuard.collectAsState()
    val showRhythmStatsSection by appSettings.streamingHomeShowRhythmStats.collectAsState()
    val rhythmThemesShowHomeBanner by appSettings.rhythmThemesShowHomeBanner.collectAsState()

    val rhythmGuardMode by appSettings.rhythmGuardMode.collectAsState()
    val rhythmGuardAge by appSettings.rhythmGuardAge.collectAsState()
    val rhythmGuardAlertThresholdMinutes by appSettings.rhythmGuardAlertThresholdMinutes.collectAsState()
    val rhythmGuardTimeoutUntilMs by appSettings.rhythmGuardTimeoutUntilMs.collectAsState()
    val dailyListeningStats by appSettings.dailyListeningStats.collectAsState()
    val persistedSongsPlayed by appSettings.songsPlayed.collectAsState()
    val listeningTimeMs by appSettings.listeningTime.collectAsState()

    val rhythmGuardPolicy = remember(rhythmGuardAge) { appSettings.getRhythmGuardPolicy(rhythmGuardAge) }
    val rhythmGuardRecommendedMinutes = when (rhythmGuardMode) {
        AppSettings.RHYTHM_GUARD_MODE_MANUAL -> rhythmGuardAlertThresholdMinutes
            .takeIf { it > 0 }
            ?: rhythmGuardPolicy.recommendedDailyMinutes
        else -> rhythmGuardPolicy.recommendedDailyMinutes
    }
    val playbackStatsRepository = remember(context) { PlaybackStatsRepository.getInstance(context) }
    var todayListeningMinutes by remember { mutableIntStateOf(0) }

    val currentProgress by musicViewModel.progress.collectAsState()
    val currentDurationMs by musicViewModel.duration.collectAsState()
    val currentIsPlaying by musicViewModel.isPlaying.collectAsState()

    LaunchedEffect(dailyListeningStats, persistedSongsPlayed, listeningTimeMs, currentProgress, currentDurationMs, currentIsPlaying) {
        val todaySummary = runCatching {
            playbackStatsRepository.loadSummary(StatsTimeRange.TODAY)
        }.getOrNull()
        val dbDurationMs = todaySummary?.totalDurationMs ?: 0L
        val activeSessionDurationMs = if (currentIsPlaying && currentDurationMs > 0) {
            (currentProgress * currentDurationMs).toLong()
        } else {
            0L
        }
        val totalMs = dbDurationMs + activeSessionDurationMs
        todayListeningMinutes = (totalMs / 60000L).toInt().coerceAtLeast(0)
    }

    val horizontalPadding = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> 20.dp
        WindowWidthSizeClass.Medium -> 48.dp
        WindowWidthSizeClass.Expanded -> 64.dp
        else -> 20.dp
    }
    val sectionSpacing = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 32.dp
            else -> 40.dp
        }
        WindowWidthSizeClass.Medium -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 48.dp
            else -> 56.dp
        }
        WindowWidthSizeClass.Expanded -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 52.dp
            else -> 64.dp
        }
        else -> 40.dp
    }

    val vm = streamingViewModel
    val blockedArtists by appSettings.blockedArtists.collectAsState()
    val rawAllSongsUnfiltered = vm?.allSongs?.collectAsState()?.value ?: emptyList()
    val rawRecommendationsUnfiltered = vm?.recommendations?.collectAsState()?.value ?: emptyList()
    val rawNewReleasesUnfiltered = vm?.newReleases?.collectAsState()?.value ?: emptyList()
    val rawArtistsUnfiltered = vm?.followedArtists?.collectAsState()?.value ?: emptyList()
    val rawPlaylists = vm?.savedPlaylists?.collectAsState()?.value ?: emptyList()
    val rawDownloadedSongs = vm?.downloadedSongs?.collectAsState()?.value ?: emptyList()
    val homeDownloadedSongSizesById = vm?.downloadedSongSizesById?.collectAsState()?.value ?: emptyMap()
    val rawDownloadedAlbums = vm?.downloadedAlbums?.collectAsState()?.value ?: emptyList()
    val rawDownloadedArtists = vm?.downloadedArtists?.collectAsState()?.value ?: emptyList()
    val rawHomeSectionsUnfiltered = vm?.homeSections?.collectAsState()?.value ?: emptyList()
    val aiCuratedFeed = vm?.aiCuratedFeed?.collectAsState()?.value
    val aiCuratedSongsUnfiltered = vm?.aiCuratedSongs?.collectAsState()?.value ?: emptyList()
    val aiCuratedSongs = remember(aiCuratedSongsUnfiltered, blockedArtists) {
        if (blockedArtists.isEmpty()) aiCuratedSongsUnfiltered
        else aiCuratedSongsUnfiltered.filterNot { appSettings.hasBlockedArtistInCredit(it.artist, it.artistNames) }
    }

    val rawAllSongs = remember(rawAllSongsUnfiltered, blockedArtists) {
        if (blockedArtists.isEmpty()) rawAllSongsUnfiltered
        else rawAllSongsUnfiltered.filterNot { appSettings.hasBlockedArtistInCredit(it.artist, it.artistNames) }
    }
    val rawRecommendations = remember(rawRecommendationsUnfiltered, blockedArtists) {
        if (blockedArtists.isEmpty()) rawRecommendationsUnfiltered
        else rawRecommendationsUnfiltered.filterNot { appSettings.hasBlockedArtistInCredit(it.artist, it.artistNames) }
    }
    val rawNewReleases = remember(rawNewReleasesUnfiltered, blockedArtists) {
        if (blockedArtists.isEmpty()) rawNewReleasesUnfiltered
        else rawNewReleasesUnfiltered.filterNot { appSettings.hasBlockedArtistInCredit(it.artist) }
    }
    val rawArtists = remember(rawArtistsUnfiltered, blockedArtists) {
        if (blockedArtists.isEmpty()) rawArtistsUnfiltered
        else rawArtistsUnfiltered.filterNot { appSettings.isArtistBlocked(it.name) }
    }
    val rawHomeSections = remember(rawHomeSectionsUnfiltered, blockedArtists, aiCuratedFeed) {
        val filtered = if (blockedArtists.isEmpty()) rawHomeSectionsUnfiltered
        else rawHomeSectionsUnfiltered.mapNotNull { section ->
            val songsFiltered = section.songs.filterNot {
                appSettings.hasBlockedArtistInCredit(it.artist, it.artistNames)
            }
            val albumsFiltered = section.albums.filterNot {
                appSettings.hasBlockedArtistInCredit(it.artist)
            }
            val artistsFiltered = section.artists.filterNot {
                appSettings.isArtistBlocked(it.name)
            }
            if (songsFiltered.isEmpty() && albumsFiltered.isEmpty() && artistsFiltered.isEmpty() && section.playlists.isEmpty()) {
                null
            } else {
                section.copy(
                    songs = songsFiltered,
                    albums = albumsFiltered,
                    artists = artistsFiltered
                )
            }
        }
        val preferredOrder = aiCuratedFeed?.sectionOrder.orEmpty()
        if (preferredOrder.isEmpty() || filtered.size <= 1) {
            filtered
        } else {
            val rankMap = preferredOrder.mapIndexed { idx, title -> title.trim().lowercase() to idx }.toMap()
            filtered.sortedBy { section -> rankMap[section.title.trim().lowercase()] ?: (rankMap.size + 1) }
        }
    }
    val homeDownloadingSongIds = vm?.downloadingSongIds?.collectAsState()?.value ?: emptySet()
    val homeDownloadProgressById = vm?.downloadProgressById?.collectAsState()?.value ?: emptyMap()
    val homeDownloadedSongIds = remember(rawDownloadedSongs) { rawDownloadedSongs.map { it.id }.toSet() }
    val syncProgress = vm?.syncProgress?.collectAsState()?.value ?: chromahub.rhythm.app.features.streaming.presentation.viewmodel.StreamingSyncProgress()
    val isSyncing = syncProgress.isSyncing

    val streamingSongById by rememberOffMain(emptyMap<String, StreamingSong>(), rawAllSongs, rawRecommendations, rawNewReleases, rawDownloadedSongs, rawHomeSections) {
        (rawAllSongs + rawRecommendations + rawNewReleases.flatMap { it.tracks } + rawHomeSections.flatMap { it.songs } + rawDownloadedSongs)
            .distinctBy { it.id }
            .associateBy { it.id }
    }
    val homeDownloadItems = remember(rawDownloadedSongs, homeDownloadingSongIds, streamingSongById) {
        val activeSongs = homeDownloadingSongIds.mapNotNull { id ->
            streamingSongById[id] ?: rawDownloadedSongs.firstOrNull { it.id == id }
        }
        (activeSongs + rawDownloadedSongs.asReversed()).distinctBy { it.id }
    }
    val streamingAlbumById = remember(rawNewReleases, rawDownloadedAlbums) {
        (rawNewReleases + rawDownloadedAlbums).distinctBy { it.id }.associateBy { it.id }
    }
    val streamingArtistById = remember(rawArtists, rawDownloadedArtists) {
        (rawArtists + rawDownloadedArtists).distinctBy { it.id }.associateBy { it.id }
    }
    val streamingPlaylistById = remember(rawPlaylists) { rawPlaylists.associateBy { it.id } }

    val offlineMode by appSettings.offlineMode.collectAsState()
    val customPlaylistArtworks by appSettings.customPlaylistArtworks.collectAsState()
    val isVmOnline = vm?.isOnline?.collectAsState()?.value ?: true
    val isEffectivelyOffline = !serviceConnected || offlineMode || !isVmOnline

    val streamingMappedSongs = remember(rawRecommendations, rawAllSongs) {
        val list = if (rawRecommendations.isNotEmpty()) rawRecommendations else rawAllSongs
        list.map { it.toLibrarySong() }
    }
    val streamingMappedAlbums = remember(rawNewReleases) {
        rawNewReleases.map { it.toLibraryAlbum(emptyList()) }
    }
    val streamingMappedArtists = remember(rawArtists, rawAllSongs) {
        rawArtists.map {
            it.toLibraryArtist(
                librarySongs = rawAllSongs.map { s -> s.toLibrarySong() },
                libraryAlbums = emptyList(),
                separatorEnabled = false,
                separatorDelimiters = ""
            )
        }
    }

    val effectiveSongs = remember(isSyncing, isEffectivelyOffline, rawDownloadedSongs, streamingMappedSongs, songs) {
        if (isSyncing || isEffectivelyOffline) {
            val downloaded = rawDownloadedSongs.map { it.toLibrarySong() }
            if (downloaded.isNotEmpty()) downloaded else streamingMappedSongs.ifEmpty { songs }
        } else {
            if (streamingMappedSongs.isNotEmpty()) streamingMappedSongs else songs
        }
    }
    val effectiveAlbums = remember(isSyncing, isEffectivelyOffline, rawDownloadedAlbums, streamingMappedAlbums, albums) {
        if (isSyncing || isEffectivelyOffline) {
            val downloaded = rawDownloadedAlbums.map { it.toLibraryAlbum(emptyList()) }
            if (downloaded.isNotEmpty()) downloaded else streamingMappedAlbums.ifEmpty { albums }
        } else {
            if (streamingMappedAlbums.isNotEmpty()) streamingMappedAlbums else albums
        }
    }
    val effectiveArtists = remember(isSyncing, isEffectivelyOffline, rawDownloadedArtists, streamingMappedArtists, effectiveSongs, effectiveAlbums, artists) {
        if (isSyncing || isEffectivelyOffline) {
            rawDownloadedArtists.map {
                it.toLibraryArtist(
                    librarySongs = effectiveSongs,
                    libraryAlbums = effectiveAlbums,
                    separatorEnabled = false,
                    separatorDelimiters = ""
                )
            }
        } else {
            if (streamingMappedArtists.isNotEmpty()) streamingMappedArtists else artists
        }
    }
    val effectiveRecentlyPlayed = remember(isSyncing, isEffectivelyOffline, rawDownloadedSongs, recentlyPlayed) {
        if (isSyncing || isEffectivelyOffline) {
            val downloadedIds = rawDownloadedSongs.map { it.id }.toSet()
            recentlyPlayed.filter { it.id in downloadedIds }
        } else {
            recentlyPlayed
        }
    }
    val hasStreamingContent = effectiveSongs.isNotEmpty() ||
        effectiveAlbums.isNotEmpty() ||
        effectiveArtists.isNotEmpty() ||
        effectiveRecentlyPlayed.isNotEmpty() ||
        homeDownloadItems.isNotEmpty() ||
        rawHomeSections.isNotEmpty()

    val hasLoadedHomeContent = vm?.hasLoadedHomeContent?.collectAsState()?.value ?: false
    val hasLoadedLibrary = vm?.hasLoadedLibrary?.collectAsState()?.value ?: false
    LaunchedEffect(vm, hasLoadedHomeContent) {
        if (vm != null && !hasLoadedHomeContent) {
            vm.loadHomeContent()
        }
    }
    LaunchedEffect(vm, hasLoadedLibrary) {
        if (vm != null && !hasLoadedLibrary) {
            vm.loadLibrary()
        }
    }

    val playQueueFromMapped: (List<Song>, Int, Boolean) -> Unit = { mappedSongs, startIndex, shuffle ->
        val originals = mappedSongs.mapNotNull { streamingSongById[it.id] }
        if (originals.isNotEmpty()) onPlayQueue(originals, startIndex, shuffle)
    }

    val serviceSessions = vm?.serviceSessions?.collectAsState()?.value ?: emptyMap()
    val isAuthenticated = vm?.isAuthenticated?.collectAsState()?.value ?: false
    val hasOfflineContent = rawDownloadedSongs.isNotEmpty() || rawDownloadedAlbums.isNotEmpty()
    val hasConfiguredSession = serviceSessions.values.any { it.serverUrl.isNotBlank() }

    if (!hasConfiguredSession && !hasOfflineContent) {
        StreamingHomeWelcomeContent(
            modifier = modifier.fillMaxSize(),
            serviceSessions = serviceSessions,
            isAuthenticated = isAuthenticated,
            onConfigureService = onConfigureService,
            onSwitchToLocalMode = onSwitchToLocalMode
        )
        return
    }

    val pullToRefreshState = rememberPullToRefreshState()
    val isListAtTop by remember { derivedStateOf { scrollState.value == 0 } }
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = pullToRefreshState,
        enabled = isListAtTop,
        modifier = modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = pullToRefreshState,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    ) {
        if (!hasStreamingContent) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
            ) {
                StreamingInlineTopHeader(
                    headerActions = headerActions,
                    overHeroArtwork = false,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 88.dp),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isEffectivelyOffline || !serviceConnected || errorMessage != null -> {
                            EmptyState(
                                message = context.getString(R.string.streaming_home_selected_service_unavailable),
                                icon = RhythmIcons.Connectivity.WifiOff,
                                subtitle = errorMessage?.takeIf { it.isNotBlank() }
                                    ?: context.getString(
                                        R.string.streaming_home_connect_selected_service,
                                        serviceName.ifBlank { context.getString(R.string.streaming_not_selected) }
                                    ),
                                actionLabel = context.getString(R.string.streaming_service_setup_reconnect),
                                onRefresh = { onConfigureService(serviceName) }
                            )
                        }
                        isSyncing || isLoading -> {
                            EmptyState(
                                message = context.getString(R.string.streaming_library_syncing),
                                icon = MaterialSymbolIcon("sync"),
                                subtitle = context.getString(R.string.streaming_home_no_content_hint),
                                actionLabel = null,
                                onRefresh = null
                            )
                        }
                        else -> {
                            ModernEmptyState(
                                icon = MaterialSymbolIcon("cloud_sync", filled = true),
                                title = context.getString(R.string.streaming_home_no_content_title),
                                subtitle = context.getString(R.string.streaming_home_no_content_hint)
                            )
                        }
                    }
                }
            }
        } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(sectionSpacing)
        ) {
        val canRenderLoadedHome = hasLoadedHomeContent || isEffectivelyOffline || rawHomeSections.isNotEmpty()
        val discoverCarouselAlbums = remember(effectiveRecentlyPlayed, rawHomeSections, effectiveAlbums) {
            fun StreamingSong.toDiscoverAlbum() = Album(
                id = id,
                title = title,
                artist = artist,
                year = 0,
                artworkUri = artworkUri?.let { android.net.Uri.parse(it) },
                songs = listOf(toLibrarySong())
            )
            val listenAgainSection = rawHomeSections.firstOrNull {
                it.title.contains("listen again", ignoreCase = true) ||
                it.title.contains("recent", ignoreCase = true) ||
                it.title.contains("favorites", ignoreCase = true)
            }
            val quickPicksSection = rawHomeSections.firstOrNull {
                it.title.contains("quick picks", ignoreCase = true) ||
                it.title.contains("mixed for you", ignoreCase = true) ||
                it.title.contains("picks for you", ignoreCase = true)
            }
            val fallbackSections = rawHomeSections.filter { it !== listenAgainSection && it !== quickPicksSection }

            val primarySongs = (
                listenAgainSection?.songs.orEmpty() +
                quickPicksSection?.songs.orEmpty() +
                fallbackSections.flatMap { it.songs }
            ).map { it.toDiscoverAlbum() }

            val primaryAlbums = (
                listenAgainSection?.albums.orEmpty() +
                quickPicksSection?.albums.orEmpty() +
                fallbackSections.flatMap { it.albums }
            ).map { it.toLibraryAlbum(emptyList()) }

            val recentFallback = effectiveRecentlyPlayed.map { song ->
                Album(
                    id = song.albumId ?: song.id,
                    title = song.title,
                    artist = song.artist,
                    year = song.year,
                    artworkUri = song.artworkUri,
                    songs = listOf(song)
                )
            }

            (primarySongs + primaryAlbums + recentFallback + effectiveAlbums)
                .distinctBy { it.id }
        }
        val showHeroWithHeaderOverlay = canRenderLoadedHome && showDiscoverCarousel && discoverCarouselAlbums.isNotEmpty()
        if (showHeroWithHeaderOverlay) {
            Box(modifier = Modifier.fillMaxWidth()) {
                ModernFeaturedSection(
                    albums = discoverCarouselAlbums.take(discoverItemCount),
                    onAlbumClick = { album ->
                        streamingAlbumById[album.id]?.let(onNavigateToAlbum)
                    },
                    showAlbumName = discoverShowAlbumName,
                    showArtistName = discoverShowArtistName,
                    showYear = discoverShowYear,
                    showPlayButton = discoverShowPlayButton,
                    showGradient = discoverShowGradient,
                    widthSizeClass = widthSizeClass,
                    heightSizeClass = heightSizeClass,
                    onPlayAlbum = { album ->
                        playQueueFromMapped(album.songs, 0, false)
                    }
                )
                StreamingInlineTopHeader(
                    headerActions = headerActions,
                    overHeroArtwork = true,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        } else {
            StreamingInlineTopHeader(
                headerActions = headerActions,
                overHeroArtwork = false
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            verticalArrangement = Arrangement.spacedBy(sectionSpacing)
        ) {
        val activeStreamingTheme = LocalRhythmDynamicTheme.current
        if (activeStreamingTheme != null && activeStreamingTheme.isTakeoverActive && rhythmThemesShowHomeBanner) {
            RhythmHomeMoodBanner(
                activeTheme = activeStreamingTheme,
                onTriggerEffect = { RhythmThemeEffectTrigger.triggerPreviewBurst() },
                onDismiss = {
                    HapticUtils.performHapticFeedback(context, haptics, HapticType.LIGHT)
                    appSettings.setRhythmThemesShowHomeBanner(false)
                    Toast.makeText(
                        context,
                        context.getString(R.string.rhythm_themes_home_banner_hidden_toast),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
        if (!isEffectivelyOffline && errorMessage != null && !syncProgress.isSyncing && !isLoading) {
            StreamingServiceStateCard(
                title = errorMessage,
                subtitle = context.getString(R.string.streaming_home_widget_empty_hint),
                actionText = context.getString(R.string.streaming_service_setup_reconnect),
                onAction = {
                    vm?.clearError()
                    onConfigureService(serviceName)
                }
            )
        }

        val isTablet = widthSizeClass != WindowWidthSizeClass.Compact || windowScreenWidthDp() >= 600
        val isLandscapeTablet = isTablet && windowScreenWidthDp() > windowScreenHeightDp()
        val sectionOrder by appSettings.streamingHomeSectionOrder.collectAsState()
        val showRecentlyPlayed by appSettings.streamingHomeShowRecentlyPlayed.collectAsState()
        val showArtists by appSettings.streamingHomeShowArtists.collectAsState()
        val showNewReleases by appSettings.streamingHomeShowNewReleases.collectAsState()
        val showDownloaded by appSettings.streamingHomeShowDownloaded.collectAsState()
        val showRecommended by appSettings.streamingHomeShowRecommended.collectAsState()

        if (!canRenderLoadedHome) {
            StreamingHomeLoadingShelves()
        }

        @Composable
        fun RenderStreamingSection(sectionId: String) {
            when (sectionId) {
                "DOWNLOADED" -> {
                    if (homeDownloadItems.isNotEmpty()) {
                        Column {
                            ModernSectionTitle(
                                title = stringResource(R.string.streaming_downloaded),
                                subtitle = if (homeDownloadingSongIds.isNotEmpty()) {
                                    "${stringResource(R.string.streaming_downloading)} (${homeDownloadingSongIds.size})"
                                } else {
                                    val baseSubtitle = context.getString(
                                        R.string.streaming_home_downloaded_subtitle,
                                        rawDownloadedSongs.size
                                    )
                                    val totalBytes = rawDownloadedSongs.sumOf { homeDownloadedSongSizesById[it.id] ?: 0L }
                                    val totalLabel = chromahub.rhythm.app.shared.presentation.components.common
                                        .formatDownloadFileSize(totalBytes)
                                    if (totalLabel.isNotBlank()) "$baseSubtitle • $totalLabel" else baseSubtitle
                                },
                                viewAllAction = onViewAllDownloads,
                                onPlayAll = if (rawDownloadedSongs.isNotEmpty()) {
                                    { onPlayQueue(rawDownloadedSongs, 0, false) }
                                } else null,
                                onShufflePlay = if (rawDownloadedSongs.isNotEmpty()) {
                                    { onShuffleQueue(rawDownloadedSongs) }
                                } else null
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            val downloadedRowState = rememberLazyListState()
                            LazyRow(
                                state = downloadedRowState,
                                modifier = Modifier.horizontalEdgeBlend(
                                    lazyListState = downloadedRowState,
                                    fadeWidth = 16.dp
                                ),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(
                                    items = homeDownloadItems,
                                    key = { "home_downloaded_${it.id}" }
                                ) { song ->
                                    val isDownloading = homeDownloadingSongIds.contains(song.id)
                                    val isDownloaded = homeDownloadedSongIds.contains(song.id)
                                    ModernStreamingSongCard(
                                        song = song,
                                        onClick = {
                                            val playableQueue = rawDownloadedSongs.ifEmpty { homeDownloadItems }
                                            val index = playableQueue.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
                                            onPlayQueue(playableQueue, index, false)
                                        },
                                        onLongClick = onSongOverflow?.let { callback ->
                                            {
                                                HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                                                callback(song.toLibrarySong())
                                            }
                                        },
                                        widthSizeClass = widthSizeClass,
                                        heightSizeClass = heightSizeClass,
                                        isDownloaded = isDownloaded,
                                        downloadedFileSizeBytes = homeDownloadedSongSizesById[song.id],
                                        isDownloading = isDownloading,
                                        downloadProgress = homeDownloadProgressById[song.id],
                                        onToggleDownload = vm?.let { streamingVm ->
                                            {
                                                if (!isDownloading && !isDownloaded) {
                                                    streamingVm.downloadSong(song)
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                "RECENTLY_PLAYED" -> {
                    if (effectiveRecentlyPlayed.isNotEmpty()) {
                        ModernRecentlyPlayedSection(
                            recentlyPlayed = effectiveRecentlyPlayed,
                            onSongClick = onSongClick,
                            onSongOverflow = onSongOverflow,
                            musicViewModel = musicViewModel,
                            coroutineScope = coroutineScope,
                            widthSizeClass = widthSizeClass,
                            heightSizeClass = heightSizeClass
                        )
                    }
                }
                "NEW_RELEASES" -> {
                    if (effectiveAlbums.isNotEmpty()) {
                        Column {
                            ModernSectionTitle(
                                title = if (isSyncing || isEffectivelyOffline) stringResource(R.string.streaming_downloaded_albums) else context.getString(R.string.home_new_releases),
                                subtitle = if (isSyncing) {
                                    stringResource(R.string.streaming_syncing_downloads_subtitle)
                                } else {
                                    context.getString(
                                        R.string.streaming_home_widget_new_releases_subtitle,
                                        serviceName.ifBlank { context.getString(R.string.streaming_not_selected) }
                                    )
                                },
                                onPlayAll = {
                                    playQueueFromMapped(effectiveAlbums.flatMap { it.songs }, 0, false)
                                },
                                onShufflePlay = {
                                    onShuffleQueue(effectiveAlbums.flatMap { it.songs }.mapNotNull { streamingSongById[it.id] })
                                }
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            val streamingAlbumsListState = rememberLazyListState()
                            LazyRow(
                                state = streamingAlbumsListState,
                                modifier = Modifier.horizontalEdgeBlend(
                                    lazyListState = streamingAlbumsListState,
                                    fadeWidth = 16.dp
                                ),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                items(
                                    items = effectiveAlbums,
                                    key = { "streaming_album_${it.id}" }
                                ) { album ->
                                    ModernAlbumCard(
                                        album = album,
                                        onClick = { clickedAlbum ->
                                            streamingAlbumById[clickedAlbum.id]?.let { raw ->
                                                onNavigateToAlbum(raw)
                                            }
                                        },
                                        widthSizeClass = widthSizeClass,
                                        heightSizeClass = heightSizeClass,
                                        onPlayClick = { clickedAlbum ->
                                            playQueueFromMapped(clickedAlbum.songs, 0, false)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                "ARTISTS" -> {
                    if (effectiveArtists.isNotEmpty()) {
                        Column {
                            ModernSectionTitle(
                                title = context.getString(R.string.home_top_artists),
                                subtitle = if (isSyncing) stringResource(R.string.streaming_syncing_downloads_subtitle) else context.getString(R.string.home_top_artists_subtitle),
                                viewAllAction = onViewAllArtists
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            val streamingArtistsListState = rememberLazyListState()
                            LazyRow(
                                state = streamingArtistsListState,
                                modifier = Modifier.horizontalEdgeBlend(
                                    lazyListState = streamingArtistsListState,
                                    fadeWidth = 16.dp
                                ),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                items(
                                    items = effectiveArtists,
                                    key = { "streaming_artist_${it.id}" }
                                ) { artist ->
                                    ModernArtistCard(
                                        artist = artist,
                                        songs = artist.songs,
                                        onClick = {
                                            streamingArtistById[artist.id]?.let { raw ->
                                                onNavigateToArtist(raw)
                                            }
                                        },
                                        widthSizeClass = widthSizeClass,
                                        heightSizeClass = heightSizeClass,
                                        onPlayClick = { clickedArtist ->
                                            playQueueFromMapped(clickedArtist.songs, 0, false)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                "RECOMMENDED", "DISCOVER" -> {
                    if (!isSyncing && effectiveSongs.isNotEmpty()) {
                        ModernRecommendedSection(
                            recommendedSongs = effectiveSongs,
                            artists = effectiveArtists,
                            onSongClick = { song ->
                                val index = effectiveSongs.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
                                playQueueFromMapped(effectiveSongs, index, false)
                            },
                            onPlayClick = { songsToPlay ->
                                playQueueFromMapped(songsToPlay, 0, false)
                            }
                        )
                    }
                }
                "RHYTHM_GUARD" -> {
                    if (hasStreamingContent && showRhythmGuardSection && rhythmGuardMode != AppSettings.RHYTHM_GUARD_MODE_OFF) {
                        val rhythmGuardTimeoutRemainingMs = (rhythmGuardTimeoutUntilMs - System.currentTimeMillis()).coerceAtLeast(0L)
                        val isRhythmGuardTimeoutActive = rhythmGuardTimeoutRemainingMs > 0L

                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            ModernSectionTitle(
                                title = stringResource(id = R.string.settings_rhythm_guard),
                                subtitle = stringResource(id = R.string.settings_rhythm_guard_list_desc)
                            )
                            RhythmGuardCard(
                                rhythmGuardMode = rhythmGuardMode,
                                rhythmGuardRecommendedMinutes = rhythmGuardRecommendedMinutes,
                                todayListeningMinutes = todayListeningMinutes,
                                isGuardTimeoutActive = isRhythmGuardTimeoutActive,
                                guardTimeoutRemainingMs = rhythmGuardTimeoutRemainingMs,
                                onCardClick = onNavigateToRhythmGuard
                            )
                        }
                    }
                }
                "STATS", "RHYTHM_STATS" -> {
                    if (!isSyncing && hasStreamingContent && showRhythmStatsSection &&
                        chromahub.rhythm.app.shared.data.repository.YearRecapPolicy.isActive()
                    ) {
                        ModernListeningStatsSection(
                            onClick = onNavigateToStats
                        )
                    }
                }
            }
        }

        fun isStreamingSectionVisible(sectionId: String): Boolean = when (sectionId) {
            "DOWNLOADED" -> showDownloaded && homeDownloadItems.isNotEmpty()
            "RECENTLY_PLAYED" -> canRenderLoadedHome && showRecentlyPlayed && effectiveRecentlyPlayed.isNotEmpty()
            "NEW_RELEASES" -> canRenderLoadedHome && showNewReleases && effectiveAlbums.isNotEmpty() && rawHomeSections.none { it.albums.isNotEmpty() }
            "ARTISTS" -> canRenderLoadedHome && showArtists && effectiveArtists.isNotEmpty() && rawHomeSections.none { it.artists.isNotEmpty() }
            "RECOMMENDED", "DISCOVER" -> canRenderLoadedHome && showRecommended && !isSyncing && effectiveSongs.isNotEmpty() && rawHomeSections.none { it.songs.isNotEmpty() }
            "RHYTHM_GUARD" -> hasStreamingContent && showRhythmGuardSection && rhythmGuardMode != AppSettings.RHYTHM_GUARD_MODE_OFF
            "STATS", "RHYTHM_STATS" -> !isSyncing && hasStreamingContent && showRhythmStatsSection &&
                chromahub.rhythm.app.shared.data.repository.YearRecapPolicy.isActive()
            else -> false
        }

        if (isLandscapeTablet) {
            val visibleSections = sectionOrder.filter { it != "DISCOVER" && isStreamingSectionVisible(it) }
            val leftSections = visibleSections.filterIndexed { index, _ -> index % 2 == 0 }
            val rightSections = visibleSections.filterIndexed { index, _ -> index % 2 == 1 }

            if (visibleSections.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(sectionSpacing)
                    ) {
                        for (sectionId in leftSections) {
                            RenderStreamingSection(sectionId)
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(sectionSpacing)
                    ) {
                        for (sectionId in rightSections) {
                            RenderStreamingSection(sectionId)
                        }
                    }
                }
            }
        } else {
            for (sectionId in sectionOrder) {
                if (sectionId != "DISCOVER" && isStreamingSectionVisible(sectionId)) {
                    RenderStreamingSection(sectionId)
                }
            }
        }

        // Render optional Gemini AI Personalized Feed shelf right above dynamic sections
        if (aiCuratedFeed != null && aiCuratedSongs.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ModernSectionTitle(
                    title = "✨ ${aiCuratedFeed.headline}",
                    subtitle = aiCuratedFeed.reason,
                    onPlayAll = { onPlayQueue(aiCuratedSongs, 0, false) },
                    onShufflePlay = { onShuffleQueue(aiCuratedSongs) }
                )
                val aiGridState = rememberLazyGridState()
                val aiRows = when {
                    aiCuratedSongs.size >= 8 -> 4
                    aiCuratedSongs.size >= 4 -> 3
                    aiCuratedSongs.size >= 2 -> 2
                    else -> 1
                }
                val aiGridHeight = when (aiRows) {
                    4 -> 348.dp
                    3 -> 262.dp
                    2 -> 176.dp
                    else -> 88.dp
                }
                LazyHorizontalGrid(
                    rows = GridCells.Fixed(aiRows),
                    state = aiGridState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(aiGridHeight),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = aiCuratedSongs,
                        key = { "ai_feed_${it.id}" }
                    ) { song ->
                        val isDownloading = homeDownloadingSongIds.contains(song.id)
                        val isDownloaded = homeDownloadedSongIds.contains(song.id)
                        ModernStreamingSongCard(
                            song = song,
                            onClick = {
                                val index = aiCuratedSongs.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
                                onPlayQueue(aiCuratedSongs, index, false)
                            },
                            onLongClick = onSongOverflow?.let { callback ->
                                {
                                    HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                                    callback(song.toLibrarySong())
                                }
                            },
                            widthSizeClass = widthSizeClass,
                            heightSizeClass = heightSizeClass,
                            isDownloaded = isDownloaded,
                            downloadedFileSizeBytes = homeDownloadedSongSizesById[song.id],
                            isDownloading = isDownloading,
                            downloadProgress = homeDownloadProgressById[song.id],
                            onToggleDownload = vm?.let { streamingVm ->
                                {
                                    if (!isDownloading && !isDownloaded) {
                                        streamingVm.downloadSong(song)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }

        // Render full dynamic YouTube Music sections (Quick picks, Speed dial, Community, Covers & remixes, Indian Pop, Albums for you, etc.)
        for (section in rawHomeSections) {
            when {
                section.songs.isNotEmpty() -> {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ModernSectionTitle(
                            title = section.title,
                            subtitle = section.subtitle,
                            onPlayAll = {
                                onPlayQueue(section.songs, 0, false)
                            },
                            onShufflePlay = {
                                onShuffleQueue(section.songs)
                            }
                        )
                        val gridState = rememberLazyGridState()
                        val rowCount = when {
                            section.songs.size >= 8 -> 4
                            section.songs.size >= 4 -> 3
                            section.songs.size >= 2 -> 2
                            else -> 1
                        }
                        val gridHeight = when (rowCount) {
                            4 -> 348.dp
                            3 -> 262.dp
                            2 -> 176.dp
                            else -> 88.dp
                        }
                        LazyHorizontalGrid(
                            rows = GridCells.Fixed(rowCount),
                            state = gridState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(gridHeight),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(
                                items = section.songs,
                                key = { "${section.id}_${it.id}" }
                            ) { song ->
                                val isDownloading = homeDownloadingSongIds.contains(song.id)
                                val isDownloaded = homeDownloadedSongIds.contains(song.id)
                                ModernStreamingSongCard(
                                    song = song,
                                    onClick = {
                                        val index = section.songs.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
                                        onPlayQueue(section.songs, index, false)
                                    },
                                    onLongClick = onSongOverflow?.let { callback ->
                                        {
                                            HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                                            callback(song.toLibrarySong())
                                        }
                                    },
                                    widthSizeClass = widthSizeClass,
                                    heightSizeClass = heightSizeClass,
                                    isDownloaded = isDownloaded,
                                    downloadedFileSizeBytes = homeDownloadedSongSizesById[song.id],
                                    isDownloading = isDownloading,
                                    downloadProgress = homeDownloadProgressById[song.id],
                                    onToggleDownload = vm?.let { streamingVm ->
                                        {
                                            if (!isDownloading && !isDownloaded) {
                                                streamingVm.downloadSong(song)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                section.albums.isNotEmpty() -> {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ModernSectionTitle(
                            title = section.title,
                            subtitle = section.subtitle,
                            onPlayAll = {
                                val allTracks = section.albums.flatMap { it.tracks }
                                if (allTracks.isNotEmpty()) onPlayQueue(allTracks, 0, false)
                            },
                            onShufflePlay = {
                                val allTracks = section.albums.flatMap { it.tracks }
                                if (allTracks.isNotEmpty()) onShuffleQueue(allTracks)
                            }
                        )
                        val listState = rememberLazyListState()
                        LazyRow(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(
                                items = section.albums,
                                key = { "${section.id}_${it.id}" }
                            ) { album ->
                                ModernAlbumCard(
                                    album = album.toLibraryAlbum(emptyList()),
                                    onClick = { onNavigateToAlbum(album) },
                                    widthSizeClass = widthSizeClass,
                                    heightSizeClass = heightSizeClass,
                                    onPlayClick = {
                                        if (album.tracks.isNotEmpty()) {
                                            onPlayQueue(album.tracks, 0, false)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                section.playlists.isNotEmpty() -> {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ModernSectionTitle(
                            title = section.title,
                            subtitle = section.subtitle
                        )
                        val listState = rememberLazyListState()
                        LazyRow(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(
                                items = section.playlists,
                                key = { "${section.id}_${it.id}" }
                            ) { playlist ->
                                ModernStreamingPlaylistCard(
                                    playlist = playlist,
                                    customArtworkUri = customPlaylistArtworks[playlist.id],
                                    onClick = { onNavigateToPlaylist(playlist) },
                                    onLongClick = onPlaylistOverflow?.let { callback ->
                                        {
                                            HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                                            callback(playlist)
                                        }
                                    },
                                    widthSizeClass = widthSizeClass,
                                    heightSizeClass = heightSizeClass
                                )
                            }
                        }
                    }
                }
                section.artists.isNotEmpty() -> {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ModernSectionTitle(
                            title = section.title,
                            subtitle = section.subtitle
                        )
                        val listState = rememberLazyListState()
                        LazyRow(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(
                                items = section.artists,
                                key = { "${section.id}_${it.id}" }
                            ) { artist ->
                                ModernArtistCard(
                                    artist = artist.toLibraryArtist(
                                        librarySongs = emptyList(),
                                        libraryAlbums = emptyList(),
                                        separatorEnabled = false,
                                        separatorDelimiters = ""
                                    ),
                                    songs = emptyList(),
                                    onClick = { onNavigateToArtist(artist) },
                                    widthSizeClass = widthSizeClass,
                                    heightSizeClass = heightSizeClass
                                )
                            }
                        }
                    }
                }
            }
        }

        val homePlaylists = remember(rawPlaylists, rawHomeSections) {
            val sectionIds = rawHomeSections.flatMap { it.playlists }.map { it.id }.toSet()
            rawPlaylists.filter { it.id !in sectionIds }
                .ifEmpty { rawPlaylists }
        }
        if (canRenderLoadedHome && homePlaylists.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ModernSectionTitle(
                    title = stringResource(R.string.settings_tab_playlists),
                    subtitle = if (serviceName.isNotBlank()) serviceName else null,
                    viewAllAction = onNavigateToLibrary
                )
                val listState = rememberLazyListState()
                LazyRow(
                    state = listState,
                    modifier = Modifier.horizontalEdgeBlend(
                        lazyListState = listState,
                        fadeWidth = 16.dp
                    ),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(
                        items = homePlaylists,
                        key = { "home_saved_playlist_${it.id}" }
                    ) { playlist ->
                        ModernStreamingPlaylistCard(
                            playlist = playlist,
                            customArtworkUri = customPlaylistArtworks[playlist.id],
                            onClick = { onNavigateToPlaylist(playlist) },
                            onLongClick = onPlaylistOverflow?.let { callback ->
                                {
                                    HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                                    callback(playlist)
                                }
                            },
                            widthSizeClass = widthSizeClass,
                            heightSizeClass = heightSizeClass
                        )
                    }
                }
            }
        }

        // Explore Section (New Releases, Charts, Moods & Genres, Podcasts)
        if (canRenderLoadedHome) {
            ModernExploreSection(
                onCategoryClick = { onSearchClick() }
            )
        }

        Spacer(
            modifier = Modifier.height(24.dp + LocalMiniPlayerPadding.current.calculateBottomPadding())
        )
        }
    }
    }
    }
}

@Composable
private fun StreamingHomeLoadingShelves() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(32.dp)
    ) {
        listOf("Listen again", "Quick picks").forEach { title ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(3) { index ->
                        Column(
                            modifier = Modifier.width(132.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ShimmerBox(
                                modifier = Modifier
                                    .size(132.dp)
                                    .clip(RoundedCornerShape(18.dp))
                            )
                            ShimmerBox(
                                modifier = Modifier
                                    .fillMaxWidth(if (index == 1) 0.72f else 0.88f)
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(7.dp))
                            )
                            ShimmerBox(
                                modifier = Modifier
                                    .fillMaxWidth(0.58f)
                                    .height(11.dp)
                                    .clip(RoundedCornerShape(6.dp))
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingHomeWelcomeContent(
    modifier: Modifier = Modifier,
    serviceSessions: Map<String, StreamingServiceSession>,
    isAuthenticated: Boolean,
    onConfigureService: (String) -> Unit,
    onSwitchToLocalMode: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val appSettings = remember { AppSettings.getInstance(context) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        chromahub.rhythm.app.shared.presentation.components.common.ThemedVybeWordmark(
                            drawableRes = R.drawable.vybe_wordmark,
                            contentDescription = "VYBE",
                            defaultTint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier
                                .width(136.dp)
                                .height(62.dp)
                        )
                    }
                }

                Text(
                    text = if (isAuthenticated) {
                        stringResource(R.string.streaming_status_ready_to_connect)
                    } else {
                        stringResource(R.string.streaming_status_not_connected)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Button(
                    onClick = {
                        HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                        onSwitchToLocalMode()
                    }
                ) {
                    Text(text = stringResource(R.string.streaminghomescreen_leave_go_mode))
                }
            }
        }

        item {
            val settingsItems = remember(serviceSessions) {
                // JioSaavn runs silently underneath the YouTube Music catalogue, so it must
                // never appear as a catalogue the listener can switch the whole app to.
                StreamingServiceOptions.defaults
                    .filter { it.id != StreamingServiceOptions.JIOSAAVN }
                    .map { service ->
                    val isConnected = serviceSessions[service.id]?.isConnected == true

                    Material3SettingsItem(
                        leadingContent = {
                            val providerIconRes = when (service.id) {
                                StreamingServiceId.SUBSONIC -> R.drawable.ic_subsonic
                                StreamingServiceId.JELLYFIN -> R.drawable.ic_jellyfin
                                StreamingServiceId.YOUTUBE_MUSIC -> R.drawable.ic_youtube_music
                                else -> null
                            }
                            if (providerIconRes != null) {
                                Image(
                                    painter = painterResource(id = providerIconRes),
                                    contentDescription = null,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        },
                        title = {
                            Text(
                                text = stringResource(id = service.nameRes),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        description = {
                            Text(
                                text = stringResource(id = service.descriptionRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        trailingContent = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        appSettings.setStreamingService(service.id)
                                        onConfigureService(service.id)
                                    }
                                ) {
                                    Text(
                                        text = if (isConnected) {
                                            stringResource(id = R.string.streaming_manage)
                                        } else {
                                            stringResource(id = R.string.streaming_connect)
                                        }
                                    )
                                }
                            }
                        },
                        onClick = {
                            appSettings.setStreamingService(service.id)
                            onConfigureService(service.id)
                        }
                    )
                }
            }

            Material3SettingsGroup(items = settingsItems)
        }

        item {
            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ModernScrollableContent(
    modifier: Modifier = Modifier,
    featuredContent: List<Album>,
    albums: List<Album>,
    topArtists: List<Artist>,
    newReleases: List<Album>,
    recentlyAddedSongs: List<Song>,
    recentlyAddedAlbums: List<Album>,
    recentlyPlayed: List<Song>,
    songs: List<Song>,
    onSongClick: (Song) -> Unit,
    onAlbumClick: (Album) -> Unit,
    onArtistClick: (Artist) -> Unit,
    onViewAllSongs: () -> Unit,
    onViewAllAlbums: () -> Unit,
    onViewAllArtists: () -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit = {},
    onNavigateToLibrary: () -> Unit = {},
    onNavigateToPlaylist: (String) -> Unit = {},
    onNavigateToStats: () -> Unit = {},
    onNavigateToRhythmGuard: () -> Unit = {},
    musicViewModel: chromahub.rhythm.app.viewmodel.MusicViewModel,
    coroutineScope: CoroutineScope,
    isRefreshing: Boolean = false,
    onRefresh: () -> Unit = {}
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val windowSizeClass = calculateWindowSizeClass(context as android.app.Activity)
    val widthSizeClass = windowSizeClass.widthSizeClass
    val heightSizeClass = windowSizeClass.heightSizeClass
    val scrollState = rememberScrollState()
    val allSongs by musicViewModel.filteredSongs.collectAsState()

    // Home Screen Customization Settings
    val appSettings = AppSettings.getInstance(context)
    val sectionOrder by appSettings.homeSectionOrder.collectAsState()
    val showRecentlyPlayed by appSettings.homeShowRecentlyPlayed.collectAsState()
    val showDiscoverCarousel by appSettings.homeShowDiscoverCarousel.collectAsState()
    val showArtists by appSettings.homeShowArtists.collectAsState()
    val showNewReleases by appSettings.homeShowNewReleases.collectAsState()
    val showRecentlyAdded by appSettings.homeShowRecentlyAdded.collectAsState()
    val showRecommended by appSettings.homeShowRecommended.collectAsState()
    val showListeningStats by appSettings.homeShowListeningStats.collectAsState()
    val rhythmThemesShowHomeBanner by appSettings.rhythmThemesShowHomeBanner.collectAsState()
    val discoverItemCount by appSettings.homeDiscoverItemCount.collectAsState()
    val recentlyPlayedCount by appSettings.homeRecentlyPlayedCount.collectAsState()
    val artistsCount by appSettings.homeArtistsCount.collectAsState()
    val newReleasesCount by appSettings.homeNewReleasesCount.collectAsState()
    val recentlyAddedCount by appSettings.homeRecentlyAddedCount.collectAsState()
    val recommendedCount by appSettings.homeRecommendedCount.collectAsState()

    // Rhythm Guard States (pulled up from LazyColumn block)
    val rhythmGuardMode by appSettings.rhythmGuardMode.collectAsState()
    val showRhythmGuardWidget by appSettings.homeShowRhythmGuard.collectAsState()
    val rhythmGuardAge by appSettings.rhythmGuardAge.collectAsState()
    val rhythmGuardAlertThresholdMinutes by appSettings.rhythmGuardAlertThresholdMinutes.collectAsState()
    val rhythmGuardTimeoutUntilMs by appSettings.rhythmGuardTimeoutUntilMs.collectAsState()
    val dailyListeningStats by appSettings.dailyListeningStats.collectAsState()
    val persistedSongsPlayed by appSettings.songsPlayed.collectAsState()
    val listeningTimeMs by appSettings.listeningTime.collectAsState()

    val rhythmGuardPolicy = remember(rhythmGuardAge) { appSettings.getRhythmGuardPolicy(rhythmGuardAge) }
    val rhythmGuardRecommendedMinutes = when (rhythmGuardMode) {
        AppSettings.RHYTHM_GUARD_MODE_MANUAL -> rhythmGuardAlertThresholdMinutes
            .takeIf { it > 0 }
            ?: rhythmGuardPolicy.recommendedDailyMinutes
        else -> rhythmGuardPolicy.recommendedDailyMinutes
    }
    val playbackStatsRepository = remember(context) { PlaybackStatsRepository.getInstance(context) }
    var todayListeningMinutes by remember { mutableIntStateOf(0) }

    val currentProgress by musicViewModel.progress.collectAsState()
    val currentDurationMs by musicViewModel.duration.collectAsState()
    val currentIsPlaying by musicViewModel.isPlaying.collectAsState()

    LaunchedEffect(dailyListeningStats, persistedSongsPlayed, listeningTimeMs, currentProgress, currentDurationMs, currentIsPlaying) {
        val todaySummary = runCatching {
            playbackStatsRepository.loadSummary(StatsTimeRange.TODAY)
        }.getOrNull()
        val dbDurationMs = todaySummary?.totalDurationMs ?: 0L
        val activeSessionDurationMs = if (currentIsPlaying && currentDurationMs > 0) {
            (currentProgress * currentDurationMs).toLong()
        } else {
            0L
        }
        val totalMs = dbDurationMs + activeSessionDurationMs
        todayListeningMinutes = (totalMs / 60000L).toInt().coerceAtLeast(0)
    }

    // Discover widget card content visibility settings
    val discoverShowAlbumName by appSettings.homeDiscoverShowAlbumName.collectAsState()
    val discoverShowArtistName by appSettings.homeDiscoverShowArtistName.collectAsState()
    val discoverShowYear by appSettings.homeDiscoverShowYear.collectAsState()
    val discoverShowPlayButton by appSettings.homeDiscoverShowPlayButton.collectAsState()
    val discoverShowGradient by appSettings.homeDiscoverShowGradient.collectAsState()

    // Enhanced artist computation
    val availableArtists = remember(topArtists) {
        val collaborationSeparators = listOf(
            ", ", ",", " & ", " and ", "&", " feat. ", " featuring ", " ft. ",
            " with ", " x ", " X ", " + ", " vs ", " VS ", " / ", ";", " · "
        )

        val collaborationRegex = collaborationSeparators
            .map { Regex.escape(it) }
            .joinToString("|")
            .toRegex(RegexOption.IGNORE_CASE)

        topArtists.filter { artist ->
            !artist.name.contains(collaborationRegex)
        }
    }

    // Featured albums with stable ID preservation across library & background metadata updates
    var currentFeaturedAlbums by remember { mutableStateOf<List<Album>>(emptyList()) }

    // Synchronize currentFeaturedAlbums: Prioritize user's favorites & Listen Again / Recently Played
    LaunchedEffect(albums, discoverItemCount, recentlyPlayed) {
        if (albums.isEmpty()) {
            currentFeaturedAlbums = emptyList()
            return@LaunchedEffect
        }
        val targetCount = discoverItemCount.coerceAtLeast(1)
        val recentAlbumNames = recentlyPlayed.mapNotNull { it.album.takeIf { a -> a.isNotBlank() } }.toSet()
        val recentAlbumIds = recentlyPlayed.mapNotNull { it.albumId.takeIf { a -> a.isNotBlank() } }.toSet()

        val sorted = albums.sortedWith(
            compareByDescending<Album> { album ->
                if (album.id in recentAlbumIds || album.title in recentAlbumNames) 1 else 0
            }
        )
        currentFeaturedAlbums = sorted.take(targetCount)
    }

    // Auto-refresh featured content periodically every 45s (stable loop, decoupled from album list emissions)
    val latestAlbums by rememberUpdatedState(albums)
    val latestDiscoverItemCount by rememberUpdatedState(discoverItemCount)
    LaunchedEffect(Unit) {
        while (true) {
            delay(45000)
            val currentList = latestAlbums
            val targetCount = latestDiscoverItemCount.coerceAtLeast(1)
            if (currentList.isNotEmpty()) {
                currentFeaturedAlbums = if (currentList.size > targetCount) {
                    currentList.shuffled().take(targetCount)
                } else {
                    currentList.shuffled()
                }
            }
        }
    }

    val lazyListState = rememberLazyListState()
    val isTablet = widthSizeClass != WindowWidthSizeClass.Compact || windowScreenWidthDp() >= 600
    val isLandscapeTablet = isTablet && windowScreenWidthDp() > windowScreenHeightDp()

    val horizontalPadding = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> 20.dp
        WindowWidthSizeClass.Medium -> 48.dp
        WindowWidthSizeClass.Expanded -> 64.dp
        else -> 20.dp
    }
    val sectionSpacing = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 32.dp
            else -> 40.dp
        }
        WindowWidthSizeClass.Medium -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 48.dp
            else -> 56.dp
        }
        WindowWidthSizeClass.Expanded -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 52.dp
            else -> 64.dp
        }
        else -> 40.dp
    }

    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.background
    ) {
        val activeLocalTheme = LocalRhythmDynamicTheme.current
        val pullToRefreshState = rememberPullToRefreshState()
        val isListAtTop by remember { derivedStateOf { lazyListState.firstVisibleItemIndex == 0 && lazyListState.firstVisibleItemScrollOffset == 0 } }
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            state = pullToRefreshState,
            enabled = isListAtTop,
            modifier = Modifier.fillMaxSize(),
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullToRefreshState,
                    isRefreshing = isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        ) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(sectionSpacing),
            contentPadding = PaddingValues(bottom = 24.dp + LocalMiniPlayerPadding.current.calculateBottomPadding())
        ) {
        @Composable
        fun RenderLocalSection(sectionId: String) {
            when (sectionId) {
                "RECENTLY_PLAYED" -> {
                    if (showRecentlyPlayed) {
                        ModernRecentlyPlayedSection(
                            recentlyPlayed = recentlyPlayed.take(recentlyPlayedCount),
                            onSongClick = onSongClick,
                            musicViewModel = musicViewModel,
                            coroutineScope = coroutineScope,
                            widthSizeClass = widthSizeClass,
                            heightSizeClass = heightSizeClass
                        )
                    }
                }
                "ARTISTS" -> {
                    if (showArtists) {
                        if (availableArtists.isNotEmpty()) {
                            ModernArtistsSection(
                                artists = availableArtists.take(artistsCount),
                                songs = allSongs,
                                onArtistClick = onArtistClick,
                                onViewAllArtists = onViewAllArtists,
                                widthSizeClass = widthSizeClass,
                                heightSizeClass = heightSizeClass
                            )
                        } else {
                            Column {
                                ModernSectionTitle(
                                    title = context.getString(R.string.home_artists),
                                    subtitle = context.getString(R.string.home_explore_musicians),
                                    viewAllAction = onViewAllArtists
                                )
                                Spacer(modifier = Modifier.height(20.dp))
                                ModernEmptyState(
                                    icon = RhythmIcons.ArtistFilled,
                                    title = context.getString(R.string.home_no_artists),
                                    subtitle = context.getString(R.string.home_no_artists_desc),
                                    iconSize = 32.dp
                                )
                            }
                        }
                    }
                }
                "NEW_RELEASES" -> {
                    if (showNewReleases) {
                        Column {
                            ModernSectionTitle(
                                title = context.getString(R.string.home_new_releases),
                                subtitle = context.getString(R.string.home_fresh_music),
                                onPlayAll = {
                                    coroutineScope.launch {
                                        val allNewReleaseSongs = newReleases.flatMap { album ->
                                            musicViewModel.getMusicRepository().getSongsForAlbumLocal(album.id)
                                        }
                                        if (allNewReleaseSongs.isNotEmpty()) {
                                            musicViewModel.playSongs(allNewReleaseSongs)
                                        }
                                    }
                                },
                                onShufflePlay = {
                                    coroutineScope.launch {
                                        val allNewReleaseSongs = newReleases.flatMap { album ->
                                            musicViewModel.getMusicRepository().getSongsForAlbumLocal(album.id)
                                        }
                                        if (allNewReleaseSongs.isNotEmpty()) {
                                            musicViewModel.playShuffled(allNewReleaseSongs)
                                        }
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            if (newReleases.isNotEmpty()) {
                                val newReleasesListState = rememberLazyListState()
                                LazyRow(
                                    state = newReleasesListState,
                                    modifier = Modifier.horizontalEdgeBlend(
                                        lazyListState = newReleasesListState,
                                        fadeWidth = 16.dp
                                    ),
                                    contentPadding = PaddingValues(horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    items(
                                        items = newReleases.take(newReleasesCount),
                                        key = { "newrelease_${it.id}" },
                                        contentType = { "album" }
                                    ) { album ->
                                        ModernAlbumCard(
                                            album = album,
                                            onClick = { onAlbumClick(album) },
                                            widthSizeClass = widthSizeClass,
                                            heightSizeClass = heightSizeClass
                                        )
                                    }
                                }
                            } else {
                                ModernEmptyState(
                                    icon = MaterialSymbolIcon("new_releases", filled = true),
                                    title = context.getString(R.string.home_no_new_releases),
                                    subtitle = context.getString(R.string.home_no_new_releases_desc),
                                    iconSize = 32.dp
                                )
                            }
                        }
                    }
                }
                "RECENTLY_ADDED" -> {
                    if (showRecentlyAdded) {
                        Column {
                            ModernSectionTitle(
                                title = context.getString(R.string.home_recently_added),
                                subtitle = context.getString(R.string.home_latest_additions),
                                onPlayAll = {
                                    if (recentlyAddedSongs.isNotEmpty()) {
                                        musicViewModel.playSongs(recentlyAddedSongs)
                                    }
                                },
                                onShufflePlay = {
                                    if (recentlyAddedSongs.isNotEmpty()) {
                                        musicViewModel.playShuffled(recentlyAddedSongs)
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            if (recentlyAddedAlbums.isNotEmpty()) {
                                val recentlyAddedListState = rememberLazyListState()
                                LazyRow(
                                    state = recentlyAddedListState,
                                    modifier = Modifier.horizontalEdgeBlend(
                                        lazyListState = recentlyAddedListState,
                                        fadeWidth = 16.dp
                                    ),
                                    contentPadding = PaddingValues(horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    items(
                                        items = recentlyAddedAlbums.take(recentlyAddedCount),
                                        key = { "recentalbum_${it.id}" },
                                        contentType = { "album" }
                                    ) { album ->
                                        ModernAlbumCard(
                                            album = album,
                                            onClick = { onAlbumClick(album) },
                                            widthSizeClass = widthSizeClass,
                                            heightSizeClass = heightSizeClass
                                        )
                                    }
                                }
                            } else {
                                ModernEmptyState(
                                    icon = MaterialSymbolIcon("library_add", filled = true),
                                    title = context.getString(R.string.home_no_recently_added),
                                    subtitle = context.getString(R.string.home_no_recently_added_desc),
                                    iconSize = 32.dp
                                )
                            }
                        }
                    }
                }
                "RECOMMENDED" -> {
                    if (showRecommended) {
                        val favoriteSongsState = musicViewModel.favoriteSongs.collectAsState()
                        val recommendedSongs by rememberOffMain(emptyList<Song>(), recentlyPlayed, songs, recommendedCount, favoriteSongsState.value) {
                            val favoriteIds = favoriteSongsState.value
                            val favoriteSongsList = songs.filter { it.id in favoriteIds }

                            var result = if (recentlyPlayed.isNotEmpty()) {
                                val playedArtists = recentlyPlayed.map { it.artist }.distinct()
                                val playedAlbums = recentlyPlayed.map { it.album }.distinct()

                                songs.filter { song ->
                                    (song.artist in playedArtists || song.album in playedAlbums) &&
                                            !recentlyPlayed.contains(song)
                                }.shuffled()
                            } else {
                                emptyList()
                            }

                            if (result.isEmpty() && recentlyPlayed.isNotEmpty()) {
                                val playedArtists = recentlyPlayed.map { it.artist }.distinct()
                                val playedAlbums = recentlyPlayed.map { it.album }.distinct()
                                result = songs.filter { song ->
                                    song.artist in playedArtists || song.album in playedAlbums
                                }.shuffled()
                            }

                            if (result.isEmpty()) {
                                result = favoriteSongsList.shuffled()
                            }

                            if (result.isEmpty()) {
                                result = songs.shuffled()
                            }

                            result.take(recommendedCount)
                        }

                        ModernRecommendedSection(
                            recommendedSongs = recommendedSongs,
                            artists = availableArtists,
                            onSongClick = onSongClick,
                            onPlayClick = { songsToPlay ->
                                musicViewModel.playSongs(songsToPlay)
                            }
                        )
                    }
                }
                "RHYTHM_GUARD" -> {
                    if (showRhythmGuardWidget && rhythmGuardMode != AppSettings.RHYTHM_GUARD_MODE_OFF) {
                        val rhythmGuardTimeoutRemainingMs = (rhythmGuardTimeoutUntilMs - System.currentTimeMillis()).coerceAtLeast(0L)
                        val isRhythmGuardTimeoutActive = rhythmGuardTimeoutRemainingMs > 0L

                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            ModernSectionTitle(
                                title = stringResource(id = R.string.settings_rhythm_guard),
                                subtitle = stringResource(id = R.string.settings_rhythm_guard_list_desc)
                            )
                            RhythmGuardCard(
                                rhythmGuardMode = rhythmGuardMode,
                                rhythmGuardRecommendedMinutes = rhythmGuardRecommendedMinutes,
                                todayListeningMinutes = todayListeningMinutes,
                                isGuardTimeoutActive = isRhythmGuardTimeoutActive,
                                guardTimeoutRemainingMs = rhythmGuardTimeoutRemainingMs,
                                onCardClick = onNavigateToRhythmGuard
                            )
                        }
                    }
                }
                "STATS" -> {
                    if (showListeningStats && chromahub.rhythm.app.shared.data.repository.YearRecapPolicy.isActive()) {
                        ModernListeningStatsSection(
                            onClick = onNavigateToStats
                        )
                    }
                }
            }
        }

        fun isLocalSectionVisible(sectionId: String): Boolean = when (sectionId) {
            "RECENTLY_PLAYED" -> showRecentlyPlayed
            "ARTISTS" -> showArtists
            "NEW_RELEASES" -> showNewReleases
            "RECENTLY_ADDED" -> showRecentlyAdded
            "RECOMMENDED" -> showRecommended
            "RHYTHM_GUARD" -> showRhythmGuardWidget && rhythmGuardMode != AppSettings.RHYTHM_GUARD_MODE_OFF
            "STATS" -> showListeningStats && chromahub.rhythm.app.shared.data.repository.YearRecapPolicy.isActive()
            else -> false
        }

        if (activeLocalTheme != null && activeLocalTheme.isTakeoverActive && rhythmThemesShowHomeBanner) {
            item(key = "rhythm_theme_mood_banner") {
                Box(modifier = Modifier.padding(horizontal = horizontalPadding)) {
                    RhythmHomeMoodBanner(
                        activeTheme = activeLocalTheme,
                        onTriggerEffect = { RhythmThemeEffectTrigger.triggerPreviewBurst() },
                        onDismiss = {
                            HapticUtils.performHapticFeedback(context, haptics, HapticType.LIGHT)
                            appSettings.setRhythmThemesShowHomeBanner(false)
                            Toast.makeText(
                                context,
                                context.getString(R.string.rhythm_themes_home_banner_hidden_toast),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    )
                }
            }
        }

        if (isLandscapeTablet) {
            if (showDiscoverCarousel && sectionOrder.contains("DISCOVER")) {
                item(key = "section_discover") {
                    if (currentFeaturedAlbums.isNotEmpty()) {
                        ModernFeaturedSection(
                            albums = currentFeaturedAlbums,
                            onAlbumClick = onAlbumClick,
                            showAlbumName = discoverShowAlbumName,
                            showArtistName = discoverShowArtistName,
                            showYear = discoverShowYear,
                            showPlayButton = discoverShowPlayButton,
                            showGradient = discoverShowGradient,
                            widthSizeClass = widthSizeClass,
                            heightSizeClass = heightSizeClass
                        )
                    } else {
                        Box(modifier = Modifier.padding(horizontal = horizontalPadding)) {
                            ModernEmptyState(
                                icon = RhythmIcons.AlbumFilled,
                                title = context.getString(R.string.home_no_featured_albums),
                                subtitle = context.getString(R.string.home_no_featured_albums_desc),
                                iconSize = 32.dp
                            )
                        }
                    }
                }
            }

            val visibleSections = sectionOrder.filter { it != "DISCOVER" && isLocalSectionVisible(it) }
            val leftSections = visibleSections.filterIndexed { index, _ -> index % 2 == 0 }
            val rightSections = visibleSections.filterIndexed { index, _ -> index % 2 == 1 }

            if (visibleSections.isNotEmpty()) {
                item(key = "two_column_home_sections") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPadding),
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(sectionSpacing)
                        ) {
                            for (sectionId in leftSections) {
                                RenderLocalSection(sectionId)
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(sectionSpacing)
                        ) {
                            for (sectionId in rightSections) {
                                RenderLocalSection(sectionId)
                            }
                        }
                    }
                }
            }
        } else {
            sectionOrder.forEach { sectionId ->
                when (sectionId) {
                    "DISCOVER" -> {
                        if (showDiscoverCarousel) {
                            item(key = "section_discover") {
                                Column {
                                    if (currentFeaturedAlbums.isNotEmpty()) {
                                        ModernFeaturedSection(
                                            albums = currentFeaturedAlbums,
                                            onAlbumClick = onAlbumClick,
                                            showAlbumName = discoverShowAlbumName,
                                            showArtistName = discoverShowArtistName,
                                            showYear = discoverShowYear,
                                            showPlayButton = discoverShowPlayButton,
                                            showGradient = discoverShowGradient,
                                            widthSizeClass = widthSizeClass,
                                            heightSizeClass = heightSizeClass
                                        )
                                    } else {
                                        Box(modifier = Modifier.padding(horizontal = horizontalPadding)) {
                                            ModernEmptyState(
                                                icon = RhythmIcons.AlbumFilled,
                                                title = context.getString(R.string.home_no_featured_albums),
                                                subtitle = context.getString(R.string.home_no_featured_albums_desc),
                                                iconSize = 32.dp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        if (isLocalSectionVisible(sectionId)) {
                            item(key = "section_${sectionId.lowercase()}") {
                                Box(modifier = Modifier.padding(horizontal = horizontalPadding)) {
                                    RenderLocalSection(sectionId)
                                }
                            }
                        }
                    }
                }
            }
        }

            item {
                Spacer(modifier = Modifier.height(30.dp))
            }
        }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ModernRecentlyPlayedSection(
    recentlyPlayed: List<Song>,
    onSongClick: (Song) -> Unit,
    onSongOverflow: ((Song) -> Unit)? = null,
    musicViewModel: chromahub.rhythm.app.viewmodel.MusicViewModel,
    coroutineScope: CoroutineScope,
    widthSizeClass: WindowWidthSizeClass = WindowWidthSizeClass.Compact,
    heightSizeClass: WindowHeightSizeClass = WindowHeightSizeClass.Medium
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    Column {
        ModernSectionTitle(
            title = context.getString(R.string.home_recently_played),
            subtitle = context.getString(R.string.home_recently_played_subtitle),
            onPlayAll = {
                coroutineScope.launch {
                    if (recentlyPlayed.isNotEmpty()) {
                        musicViewModel.playSongs(recentlyPlayed)
                    }
                }
            },
            onShufflePlay = {
                coroutineScope.launch {
                    if (recentlyPlayed.isNotEmpty()) {
                        musicViewModel.playShuffled(recentlyPlayed)
                    }
                }
            }
        )

        Spacer(modifier = Modifier.height(20.dp))

        if (recentlyPlayed.isNotEmpty()) {
            val isTablet = widthSizeClass != WindowWidthSizeClass.Compact
            if (isTablet) {
                // Grid layout for tablets - better use of space
                val gridColumns = when (widthSizeClass) {
                    WindowWidthSizeClass.Medium -> 2
                    WindowWidthSizeClass.Expanded -> 3
                    else -> 2
                }
                val gridState = rememberLazyGridState()
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    state = gridState,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.height(300.dp)
                ) {
                    items(
                        items = recentlyPlayed.filter { !it.title.equals("No lyrics", ignoreCase = true) && it.title.isNotBlank() }.take(24),
                        key = { "recentplay_${it.id}" },
                        contentType = { "song" }
                    ) { song ->
                        ModernRecentSongCard(
                            song = song,
                            onClick = { onSongClick(song) },
                            onLongClick = onSongOverflow?.let { callback ->
                                {
                                    HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                                    callback(song)
                                }
                            },
                            widthSizeClass = widthSizeClass,
                            heightSizeClass = heightSizeClass
                        )
                    }
                }
            } else {
                // Horizontal scroll for phones
                val recentlyPlayedListState = rememberLazyListState()
                LazyRow(
                    state = recentlyPlayedListState,
                    modifier = Modifier.horizontalEdgeBlend(
                        lazyListState = recentlyPlayedListState,
                        fadeWidth = 16.dp
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(
                        items = recentlyPlayed.filter { !it.title.equals("No lyrics", ignoreCase = true) && it.title.isNotBlank() }.take(24),
                        key = { "recentplay_${it.id}" },
                        contentType = { "song" }
                    ) { song ->
                        ModernRecentSongCard(
                            song = song,
                            onClick = { onSongClick(song) },
                            onLongClick = onSongOverflow?.let { callback ->
                                {
                                    HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                                    callback(song)
                                }
                            },
                            widthSizeClass = widthSizeClass,
                            heightSizeClass = heightSizeClass
                        )
                    }
                }
            }
        } else {
            // Empty state for recently played
            ModernEmptyState(
                icon = MaterialSymbolIcon("history", filled = true),
                title = context.getString(R.string.home_no_recent_activity),
                subtitle = context.getString(R.string.home_no_recent_activity_desc),
                iconSize = 32.dp
            )
        }
    }
}

@Composable
private fun ModernRecentSongCard(
    song: Song,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    widthSizeClass: WindowWidthSizeClass = WindowWidthSizeClass.Compact,
    heightSizeClass: WindowHeightSizeClass = WindowHeightSizeClass.Medium
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val (cardWidth, cardHeight) = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 160.dp to 70.dp
            else -> 180.dp to 80.dp
        }
        WindowWidthSizeClass.Medium -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> Dp.Unspecified to 90.dp
            else -> Dp.Unspecified to 95.dp
        }
        WindowWidthSizeClass.Expanded -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> Dp.Unspecified to 100.dp
            else -> Dp.Unspecified to 100.dp
        }
        else -> 180.dp to 80.dp
    }

    val cardModifier = if (cardWidth == Dp.Unspecified) {
        Modifier
            .fillMaxWidth()
            .height(cardHeight)
    } else {
        Modifier
            .width(cardWidth)
            .height(cardHeight)
    }

    ExpressiveCard(
        onClick = {
            HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
            onClick()
        },
        onLongClick = onLongClick,
        modifier = cardModifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        shape = ExpressiveShapes.Large
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            M3ImageUtils.TrackImage(
                imageUrl = song.artworkUri,
                trackName = song.title,
                modifier = Modifier.size(52.dp),
                applyExpressiveShape = true
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Icon(
                imageVector = RhythmIcons.Play,
                contentDescription = context.getString(R.string.cd_play),
                tint = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color.White else Color(0xFF141414),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun ModernSectionTitle(
    title: String,
    subtitle: String? = null,
    viewAllAction: (() -> Unit)? = null,
    onPlayAll: (() -> Unit)? = null,
    onShufflePlay: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val screenWidthDp = windowScreenWidthDp()
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val isCompactPhone = screenWidthDp < 360 || fontScale > 1.15f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.let {
                    if (isCompactPhone) it.copy(fontSize = 18.sp, lineHeight = 22.sp) else it
                },
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )

            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (onPlayAll != null || onShufflePlay != null || viewAllAction != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(if (isCompactPhone) 4.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onPlayAll != null || onShufflePlay != null) {
                    if (isCompactPhone) {
                        onPlayAll?.let { playAction ->
                            androidx.compose.material3.FilledTonalIconButton(
                                onClick = {
                                    HapticUtils.performHapticFeedback(context, haptic, HapticType.HEAVY)
                                    playAction()
                                },
                                modifier = Modifier.size(34.dp),
                                colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Icon(
                                    imageVector = RhythmIcons.Play,
                                    contentDescription = context.getString(R.string.action_play),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        onShufflePlay?.let { shuffleAction ->
                            androidx.compose.material3.FilledTonalIconButton(
                                onClick = {
                                    HapticUtils.performHapticFeedback(context, haptic, HapticType.HEAVY)
                                    shuffleAction()
                                },
                                modifier = Modifier.size(34.dp),
                                colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            ) {
                                Icon(
                                    imageVector = RhythmIcons.Shuffle,
                                    contentDescription = context.getString(R.string.cd_shuffle),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    } else {
                        RhythmGroupedButton(
                            size = RhythmButtonSize.Small,
                            isFillMaxWidth = false,
                            modifier = Modifier.widthIn(max = 108.dp)
                        ) {
                            val playAction = onPlayAll
                            val shuffleAction = onShufflePlay
                            if (playAction != null) {
                                RhythmButtonWeighted(
                                    onClick = {
                                        HapticUtils.performHapticFeedback(context, haptic, HapticType.HEAVY)
                                        playAction()
                                    },
                                    weight = 1f,
                                    isFirst = true,
                                    isLast = shuffleAction == null,
                                    text = context.getString(R.string.action_play)
                                )
                            }

                            if (shuffleAction != null) {
                                RhythmButtonWeighted(
                                    onClick = {
                                        HapticUtils.performHapticFeedback(context, haptic, HapticType.HEAVY)
                                        shuffleAction()
                                    },
                                    weight = 1f,
                                    isFirst = playAction == null,
                                    isLast = true,
                                    icon = RhythmIcons.Shuffle,
                                    text = if (playAction == null) context.getString(R.string.cd_shuffle) else null
                                )
                            }
                        }
                    }
                }

                viewAllAction?.let { action ->
                    IconButton(
                        onClick = {
                            HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                            action()
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = MaterialSymbolIcon("arrow_forward", filled = true),
                            contentDescription = context.getString(R.string.ui_view_all),
                            tint = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color.White else Color(0xFF141414),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun ModernFeaturedSection(
    albums: List<Album>,
    onAlbumClick: (Album) -> Unit,
    showAlbumName: Boolean = true,
    showArtistName: Boolean = true,
    showYear: Boolean = true,
    showPlayButton: Boolean = true,
    showGradient: Boolean = true,
    widthSizeClass: WindowWidthSizeClass = WindowWidthSizeClass.Compact,
    heightSizeClass: WindowHeightSizeClass = WindowHeightSizeClass.Medium,
    onPlayAlbum: ((Album) -> Unit)? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val viewModel = viewModel<chromahub.rhythm.app.viewmodel.MusicViewModel>()

    val screenWidth = windowScreenWidthDp().dp
    val isTablet = widthSizeClass != WindowWidthSizeClass.Compact
    val coroutineScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val appSettings = remember(context) { AppSettings.getInstance(context) }
    val autoScrollEnabled by appSettings.homeDiscoverAutoScroll.collectAsState()
    val autoScrollIntervalSec by appSettings.homeDiscoverAutoScrollInterval.collectAsState()

    if (isTablet) {
        val virtualCount = if (albums.size > 1) albums.size * 1000 else albums.size
        val initialItem = if (albums.size > 1) (virtualCount / 2) - ((virtualCount / 2) % albums.size) else 0
        val carouselState = androidx.compose.runtime.key(albums.size) {
            rememberCarouselState(initialItem = initialItem) { virtualCount }
        }

        DisposableEffect(lifecycleOwner, albums.size) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    if (albums.isNotEmpty() && !carouselState.isScrollInProgress) {
                        coroutineScope.launch {
                            carouselState.scrollToItem(carouselState.currentItem.coerceIn(0, (virtualCount - 1).coerceAtLeast(0)))
                        }
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }

        LaunchedEffect(albums.size, autoScrollEnabled, autoScrollIntervalSec) {
            if (albums.size > 1 && autoScrollEnabled) {
                val intervalMs = autoScrollIntervalSec.coerceIn(2, 30) * 1000L
                while (true) {
                    delay(intervalMs)
                    if (!carouselState.isScrollInProgress) {
                        val nextItem = (carouselState.currentItem + 1) % virtualCount
                        carouselState.animateScrollToItem(
                            nextItem,
                            animationSpec = tween(durationMillis = 800)
                        )
                    }
                }
            }
        }

        val carouselHeight = when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 240.dp
            else -> 280.dp
        }
        val preferredItemWidth = when (widthSizeClass) {
            WindowWidthSizeClass.Expanded -> 360.dp
            else -> 280.dp
        }
        val horizontalPadding = when (widthSizeClass) {
            WindowWidthSizeClass.Expanded -> 32.dp
            else -> 16.dp
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 32.dp, bottom = 8.dp)
        ) {
            HorizontalMultiBrowseCarousel(
                state = carouselState,
                preferredItemWidth = preferredItemWidth,
                itemSpacing = 16.dp,
                contentPadding = PaddingValues(horizontal = horizontalPadding),
                minSmallItemWidth = 48.dp,
                maxSmallItemWidth = 140.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(carouselHeight)
            ) { page ->
                val album = albums.getOrNull(page % albums.size) ?: return@HorizontalMultiBrowseCarousel
                Card(
                    onClick = {
                        HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                        onAlbumClick(album)
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .maskClip(MaterialTheme.shapes.extraLarge),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        M3ImageUtils.AlbumArt(
                            imageUrl = album.artworkUri,
                            albumName = album.title,
                            modifier = Modifier.fillMaxSize(),
                            applyExpressiveShape = false
                        )

                        if (showGradient) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.Transparent,
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.35f),
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                                            ),
                                            startY = 0f,
                                            endY = Float.POSITIVE_INFINITY
                                        )
                                    )
                            )
                        }

                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            if (showAlbumName) {
                                Text(
                                    text = album.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (showArtistName) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = album.artist,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (showPlayButton) {
                                    Button(
                                        onClick = {
                                            HapticUtils.performHapticFeedback(context, haptic, HapticType.HEAVY)
                                            if (onPlayAlbum != null) onPlayAlbum(album) else viewModel.playAlbum(album)
                                        },
                                        shape = RoundedCornerShape(percent = 50),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                        modifier = Modifier.height(44.dp)
                                    ) {
                                        Text(
                                            text = context.getString(R.string.action_play),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                } else {
                                    Spacer(modifier = Modifier.width(8.dp))
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (showYear && album.year > 0) {
                                        Text(
                                            text = album.year.toString(),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                            modifier = Modifier.padding(end = 4.dp)
                                        )
                                    }
                                    album.songs.firstOrNull()?.let { firstSong ->
                                        AudioQualityIcon(song = firstSong)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        val safeCount = albums.size
        val virtualPageCount = if (safeCount > 1) safeCount * 1000 else safeCount
        val initialPage = if (safeCount > 1) (virtualPageCount / 2) - ((virtualPageCount / 2) % safeCount) else 0
        val pagerState = androidx.compose.runtime.key(safeCount) {
            rememberPagerState(initialPage = initialPage) { virtualPageCount }
        }

        LaunchedEffect(safeCount, autoScrollEnabled, autoScrollIntervalSec) {
            if (safeCount > 1 && autoScrollEnabled) {
                val intervalMs = autoScrollIntervalSec.coerceIn(2, 30) * 1000L
                while (true) {
                    delay(intervalMs)
                    if (!pagerState.isScrollInProgress) {
                        val nextPage = (pagerState.currentPage + 1) % virtualPageCount
                        pagerState.animateScrollToPage(
                            page = nextPage,
                            animationSpec = tween(
                                durationMillis = 750,
                                easing = androidx.compose.animation.core.FastOutSlowInEasing
                            )
                        )
                    }
                }
            }
        }
        val headerHeight = when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 280.dp
            else -> screenWidth
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(headerHeight)
        ) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                userScrollEnabled = safeCount > 1,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val album = albums.getOrNull(page % safeCount) ?: return@HorizontalPager

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RectangleShape)
                        .clickable {
                            HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                            onAlbumClick(album)
                        }
                ) {
                    M3ImageUtils.AlbumArt(
                        imageUrl = album.artworkUri,
                        albumName = album.title,
                        modifier = Modifier.fillMaxSize(),
                        applyExpressiveShape = false
                    )

                    if (showGradient) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.background,
                                            MaterialTheme.colorScheme.background.copy(alpha = 0.6f),
                                            Color.Transparent,
                                            Color.Transparent,
                                            MaterialTheme.colorScheme.background.copy(alpha = 0.6f),
                                            MaterialTheme.colorScheme.background.copy(alpha = 0.95f),
                                            MaterialTheme.colorScheme.background
                                        ),
                                        startY = 0f,
                                        endY = Float.POSITIVE_INFINITY
                                    )
                                )
                        )
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        if (showAlbumName) {
                            Text(
                                text = album.title,
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (showArtistName) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = album.artist,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (showPlayButton) {
                                Button(
                                    onClick = {
                                        HapticUtils.performHapticFeedback(context, haptic, HapticType.HEAVY)
                                        if (onPlayAlbum != null) onPlayAlbum(album) else viewModel.playAlbum(album)
                                    },
                                    shape = RoundedCornerShape(percent = 50),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    contentPadding = PaddingValues(horizontal = 32.dp, vertical = 16.dp),
                                    modifier = Modifier.height(56.dp)
                                ) {
                                    Text(
                                        text = context.getString(R.string.action_play),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.width(8.dp))
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (showYear && album.year > 0) {
                                    Text(
                                        text = album.year.toString(),
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f),
                                        modifier = Modifier.padding(end = 4.dp)
                                    )
                                }
                                album.songs.firstOrNull()?.let { firstSong ->
                                    AudioQualityIcon(song = firstSong)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// Additional Modern Components

@Composable
private fun ModernArtistsSection(
    artists: List<Artist>,
    songs: List<Song>,
    onArtistClick: (Artist) -> Unit,
    onViewAllArtists: () -> Unit,
    widthSizeClass: WindowWidthSizeClass = WindowWidthSizeClass.Compact,
    heightSizeClass: WindowHeightSizeClass = WindowHeightSizeClass.Medium
) {
    val context = LocalContext.current
    Column {
        ModernSectionTitle(
            title = context.getString(R.string.home_top_artists),
            subtitle = context.getString(R.string.home_top_artists_subtitle),
            viewAllAction = onViewAllArtists
        )

        Spacer(modifier = Modifier.height(16.dp))

        val artistsListState = rememberLazyListState()
        LazyRow(
            state = artistsListState,
            modifier = Modifier.horizontalEdgeBlend(
                lazyListState = artistsListState,
                fadeWidth = 16.dp
            ),
            contentPadding = PaddingValues(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(
                items = artists,
                key = { "artist_${it.id}" },
                contentType = { "artist" }
            ) { artist ->
                ModernArtistCard(
                    artist = artist,
                    songs = songs,
                    onClick = { onArtistClick(artist) },
                    widthSizeClass = widthSizeClass,
                    heightSizeClass = heightSizeClass
                )
            }
        }
    }
}

@Composable
private fun ModernArtistCard(
    artist: Artist,
    songs: List<Song>,
    onClick: () -> Unit,
    widthSizeClass: WindowWidthSizeClass = WindowWidthSizeClass.Compact,
    heightSizeClass: WindowHeightSizeClass = WindowHeightSizeClass.Medium,
    onPlayClick: ((Artist) -> Unit)? = null
) {
    val context = LocalContext.current
    val viewModel = viewModel<chromahub.rhythm.app.viewmodel.MusicViewModel>()
    val haptic = LocalHapticFeedback.current
    val handleArtistPlayClick = onPlayClick ?: { artistToPlay -> viewModel.playArtist(artistToPlay) }

    val cardSize = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 100.dp
            else -> 120.dp
        }
        WindowWidthSizeClass.Medium -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 110.dp
            else -> 120.dp
        }
        WindowWidthSizeClass.Expanded -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 115.dp
            else -> 125.dp
        }
        else -> 120.dp
    }

    val columnModifier = Modifier
        .width(cardSize)
        .clickable {
            HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
            onClick()
        }

    Column(
        modifier = columnModifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.size(cardSize)) {
            M3ImageUtils.ArtistImage(
                imageUrl = artist.artworkUri,
                artistName = artist.name,
                modifier = Modifier.fillMaxSize()
            )

            ExpressiveFilledIconButton(
                onClick = {
                    HapticUtils.performHapticFeedback(context, haptic, HapticType.HEAVY)
                    handleArtistPlayClick(artist)
                    onClick()
                },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier
                    .size(40.dp)
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
            ) {
                Icon(
                    imageVector = RhythmIcons.Play,
                    contentDescription = context.getString(R.string.cd_play_artist, artist.name),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun ModernAlbumCard(
    album: Album,
    onClick: (Album) -> Unit,
    widthSizeClass: WindowWidthSizeClass = WindowWidthSizeClass.Compact,
    heightSizeClass: WindowHeightSizeClass = WindowHeightSizeClass.Medium,
    onPlayClick: ((Album) -> Unit)? = null
) {
    val context = LocalContext.current
    val viewModel = viewModel<chromahub.rhythm.app.viewmodel.MusicViewModel>()
    val haptic = LocalHapticFeedback.current
    val handlePlayClick = onPlayClick ?: { albumToPlay -> viewModel.playAlbum(albumToPlay) }

    val (cardWidth, cardHeight) = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 140.dp to 210.dp
            else -> 160.dp to 240.dp
        }
        WindowWidthSizeClass.Medium -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 180.dp to 270.dp
            else -> 200.dp to 300.dp
        }
        WindowWidthSizeClass.Expanded -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> 200.dp to 300.dp
            else -> 220.dp to 330.dp
        }
        else -> 160.dp to 240.dp
    }

    ExpressiveCard(
        onClick = {
            HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
            onClick(album)
        },
        modifier = Modifier
            .width(cardWidth)
            .height(cardHeight),
        shape = ExpressiveShapes.SquircleLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(modifier = Modifier.padding(
            when (widthSizeClass) {
                WindowWidthSizeClass.Compact -> 12.dp
                WindowWidthSizeClass.Medium -> 16.dp
                WindowWidthSizeClass.Expanded -> 20.dp
                else -> 12.dp
            }
        )) {
            Box {
                M3ImageUtils.AlbumArt(
                    imageUrl = album.artworkUri,
                    albumName = album.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                    shape = rememberExpressiveShapeFor(ExpressiveShapeTarget.ALBUM_ART)
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            when (widthSizeClass) {
                                WindowWidthSizeClass.Compact -> 12.dp
                                WindowWidthSizeClass.Medium -> 16.dp
                                WindowWidthSizeClass.Expanded -> 20.dp
                                else -> 12.dp
                            }
                        )
                ) {
                    ExpressiveFilledIconButton(
                        onClick = {
                            HapticUtils.performHapticFeedback(context, haptic, HapticType.HEAVY)
                            handlePlayClick(album)
                        },
                        modifier = Modifier.size(
                            when (widthSizeClass) {
                                WindowWidthSizeClass.Compact -> 40.dp
                                WindowWidthSizeClass.Medium -> 48.dp
                                WindowWidthSizeClass.Expanded -> 52.dp
                                else -> 40.dp
                            }
                        ),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Icon(
                            imageVector = RhythmIcons.Play,
                            contentDescription = context.getString(R.string.cd_play_album),
                            modifier = Modifier.size(
                                when (widthSizeClass) {
                                    WindowWidthSizeClass.Compact -> 20.dp
                                    WindowWidthSizeClass.Medium -> 24.dp
                                    WindowWidthSizeClass.Expanded -> 26.dp
                                    else -> 20.dp
                                }
                            )
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(
                        when (widthSizeClass) {
                            WindowWidthSizeClass.Compact -> 12.dp
                            WindowWidthSizeClass.Medium -> 16.dp
                            WindowWidthSizeClass.Expanded -> 20.dp
                            else -> 12.dp
                        }
                    ),
                verticalArrangement = Arrangement.spacedBy(
                    when (widthSizeClass) {
                        WindowWidthSizeClass.Compact -> 4.dp
                        WindowWidthSizeClass.Medium -> 6.dp
                        WindowWidthSizeClass.Expanded -> 8.dp
                        else -> 4.dp
                    }
                )
            ) {
                Text(
                    text = album.title,
                    style = when (widthSizeClass) {
                        WindowWidthSizeClass.Compact -> MaterialTheme.typography.titleSmall
                        WindowWidthSizeClass.Medium -> MaterialTheme.typography.titleMedium
                        WindowWidthSizeClass.Expanded -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = when (widthSizeClass) {
                        WindowWidthSizeClass.Compact -> 18.sp
                        WindowWidthSizeClass.Medium -> 22.sp
                        WindowWidthSizeClass.Expanded -> 24.sp
                        else -> 18.sp
                    }
                )

                Text(
                    text = album.artist,
                    style = when (widthSizeClass) {
                        WindowWidthSizeClass.Compact -> MaterialTheme.typography.bodySmall
                        WindowWidthSizeClass.Medium -> MaterialTheme.typography.bodyMedium
                        WindowWidthSizeClass.Expanded -> MaterialTheme.typography.bodyMedium
                        else -> MaterialTheme.typography.bodySmall
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ModernListeningStatsSection(
    onClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val viewModel = viewModel<chromahub.rhythm.app.viewmodel.MusicViewModel>()
    val songs by viewModel.songs.collectAsState()

    var statsSummary by remember { mutableStateOf<chromahub.rhythm.app.shared.data.repository.PlaybackStatsRepository.PlaybackStatsSummary?>(null) }

    LaunchedEffect(songs) {
        statsSummary = viewModel.loadPlaybackStats(chromahub.rhythm.app.shared.data.repository.StatsTimeRange.ALL_TIME)
    }

    val listeningTimeHours = remember(statsSummary) {
        val totalMillis = statsSummary?.totalDurationMs ?: 0L
        val hours = totalMillis / (1000 * 60 * 60)
        if (hours < 1) 0 else hours.toInt()
    }

    val songsPlayed = remember(statsSummary) {
        statsSummary?.totalPlayCount ?: 0
    }

    val uniqueArtistsCount = remember(statsSummary) {
        statsSummary?.uniqueArtists ?: 0
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = context.getString(R.string.home_listening_stats),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            IconButton(onClick = onClick) {
                Icon(
                    imageVector = MaterialSymbolIcon("arrow_forward", filled = true),
                    contentDescription = stringResource(R.string.homescreen_view_all_stats),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().clickable { onClick() },
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = RhythmIcons.Player.Timer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(28.dp).padding(bottom = 8.dp)
                )
                Text(
                    text = if (listeningTimeHours < 1) "< 1h" else "${listeningTimeHours}h",
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = stringResource(R.string.stats_total_listening_time),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                modifier = Modifier.weight(1f).clickable { onClick() },
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = RhythmIcons.Music.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(24.dp).padding(bottom = 4.dp)
                    )
                    Text(
                        text = "$songsPlayed",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = stringResource(R.string.homescreen_plays),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                    )
                }
            }

            Surface(
                modifier = Modifier.weight(1f).clickable { onClick() },
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = RhythmIcons.Artist,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(24.dp).padding(bottom = 4.dp)
                    )
                    Text(
                        text = "$uniqueArtistsCount",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = stringResource(R.string.settings_tab_artists),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModernRecommendedSection(
    recommendedSongs: List<Song>,
    artists: List<Artist>,
    onSongClick: (Song) -> Unit,
    onPlayClick: (List<Song>) -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val appSettings = remember { AppSettings.getInstance(context) }
    val artistSeparatorEnabled by appSettings.artistSeparatorEnabled.collectAsState()
    val artistSeparatorDelimiters by appSettings.artistSeparatorDelimiters.collectAsState()
    val effectiveDelimiters = artistSeparatorDelimiters.ifBlank { AppSettings.DEFAULT_ARTIST_SEPARATOR_DELIMITERS }

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        ModernSectionTitle(
            title = context.getString(R.string.home_recommended_title),
            subtitle = context.getString(R.string.home_recommended_subtitle)
        )

        Spacer(modifier = Modifier.height(20.dp))

        if (recommendedSongs.isNotEmpty()) {
            val firstSong = recommendedSongs.firstOrNull()
            val rawArtist = firstSong?.artist ?: "Unknown Artist"

            val splitNames = remember(rawArtist, effectiveDelimiters, artistSeparatorEnabled) {
                ArtistSeparator.splitArtistNames(
                    artistName = rawArtist,
                    delimiters = effectiveDelimiters,
                    enabled = artistSeparatorEnabled
                )
            }
            val primaryArtistName = splitNames.firstOrNull() ?: rawArtist

            val recommendedArtist = remember(splitNames, primaryArtistName, artists) {
                artists.find { artist ->
                    splitNames.any { splitName -> artist.name.equals(splitName, ignoreCase = true) }
                } ?: artists.find { it.name.equals(primaryArtistName, ignoreCase = true) }
            }

            val artistName = recommendedArtist?.name ?: primaryArtistName
            val artistArtworkUri = recommendedArtist?.artworkUri ?: firstSong?.artworkUri
            val cardBgColor = MaterialTheme.colorScheme.surfaceContainerHigh
            val onCardBgColor = MaterialTheme.colorScheme.onSurface

            val artistNameLength = artistName.length
            val artistNameStyle = when {
                artistNameLength > 20 -> MaterialTheme.typography.titleLarge
                artistNameLength > 12 -> MaterialTheme.typography.headlineMedium
                else -> MaterialTheme.typography.displaySmall
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(
                    containerColor = cardBgColor
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                ) {
                    RecommendedArtistHeadline(
                        artistName = artistName,
                        style = artistNameStyle,
                        color = onCardBgColor,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                    )

                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(top = 20.dp, bottom = 40.dp)
                            .fillMaxHeight(0.72f)
                            .aspectRatio(1f)
                    ) {
                        M3ImageUtils.ArtistImage(
                            imageUrl = artistArtworkUri,
                            artistName = artistName,
                            modifier = Modifier.fillMaxSize(),
                            applyExpressiveShape = true
                        )
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy((-12).dp)
                        ) {
                            val coverSongs = recommendedSongs.take(4)
                            coverSongs.forEach { song ->
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .border(
                                            width = 1.5.dp,
                                            color = cardBgColor,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clip(RoundedCornerShape(12.dp))
                                ) {
                                    M3ImageUtils.TrackImage(
                                        imageUrl = song.artworkUri,
                                        trackName = song.title,
                                        modifier = Modifier.fillMaxSize(),
                                        applyExpressiveShape = false
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                                onPlayClick(recommendedSongs)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 14.dp),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.cd_play),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }
                }
            }
        } else {
            ModernEmptyState(
                icon = MaterialSymbolIcon("tips_and_updates", filled = true),
                title = context.getString(R.string.home_no_recommendations),
                subtitle = context.getString(R.string.home_no_recommendations_desc),
                iconSize = 32.dp
            )
        }
    }
}

@Composable
private fun RecommendedArtistHeadline(
    artistName: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()

    BoxWithConstraints(modifier = modifier) {
        val fullWidthPx = with(LocalDensity.current) { maxWidth.roundToPx() }

        val firstLineEnd = remember(artistName, style, fullWidthPx) {
            if (artistName.isBlank() || fullWidthPx <= 0) {
                0
            } else {
                val layout = textMeasurer.measure(
                    text = AnnotatedString(artistName),
                    style = style.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    softWrap = true,
                    constraints = Constraints(maxWidth = fullWidthPx)
                )
                layout.getLineEnd(0, visibleEnd = true).coerceIn(0, artistName.length)
            }
        }

        val headlineFirstLine = remember(artistName, firstLineEnd) {
            artistName.take(firstLineEnd).trimEnd()
        }
        val headlineRemainder = remember(artistName, firstLineEnd) {
            artistName.drop(firstLineEnd).trimStart()
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = if (headlineFirstLine.isNotBlank()) headlineFirstLine else artistName,
                style = style,
                fontWeight = FontWeight.Bold,
                color = color,
                maxLines = 1
            )

            if (headlineRemainder.isNotBlank()) {
                Text(
                    text = headlineRemainder,
                    style = style,
                    fontWeight = FontWeight.Bold,
                    color = color,
                    modifier = Modifier.fillMaxWidth(0.48f),
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RecommendedSongItem(
    song: Song,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = {
                HapticUtils.performHapticFeedback(context, haptics, HapticType.LIGHT)
                onClick()
            })
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        M3ImageUtils.TrackImage(
            imageUrl = song.artworkUri,
            trackName = song.title,
            modifier = Modifier.size(52.dp),
            applyExpressiveShape = true
        )

        Spacer(modifier = Modifier.width(16.dp))

        Column(
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "${song.artist} • ${song.album}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        ExpressiveFilledIconButton(
            onClick = {
                HapticUtils.performHapticFeedback(context, haptics, HapticType.HEAVY)
                onClick()
            },
            modifier = Modifier.size(40.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary
            )
        ) {
            Icon(
                imageVector = RhythmIcons.Play,
                contentDescription = stringResource(R.string.cd_play),
                modifier = Modifier.size(25.dp)
            )
        }
    }
}

@Composable
private fun ModernEmptyState(
    icon: MaterialSymbolIcon,
    title: String,
    subtitle: String,
    iconSize: Dp = 32.dp
) {
    val cookieShape = rememberExpressiveShape(ExpressiveMaterialShape.COOKIE_12)
    ExpressiveCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = ExpressiveShapes.SquircleLarge
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = cookieShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(iconSize + 16.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(iconSize)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}


@Composable
private fun ModernStreamingSongCard(
    song: StreamingSong,
    onClick: () -> Unit,
    onPlayClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    widthSizeClass: WindowWidthSizeClass = WindowWidthSizeClass.Compact,
    heightSizeClass: WindowHeightSizeClass = WindowHeightSizeClass.Medium,
    isDownloaded: Boolean = false,
    downloadedFileSizeBytes: Long? = null,
    isDownloading: Boolean = false,
    downloadProgress: Float? = null,
    onToggleDownload: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val screenW = windowScreenWidthDp()
    val (cardWidth, cardHeight) = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> when (heightSizeClass) {
            WindowHeightSizeClass.Compact -> ((screenW - 56).coerceIn(210, 240)).dp to 74.dp
            else -> ((screenW - 56).coerceIn(220, 260)).dp to 80.dp
        }
        else -> 280.dp to 86.dp
    }

    ExpressiveCard(
        onClick = {
            HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
            onClick()
        },
        onLongClick = onLongClick,
        modifier = Modifier
            .width(cardWidth)
            .height(cardHeight),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        shape = ExpressiveShapes.Large
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            DownloadCardProgressFill(
                isDownloading = isDownloading,
                progress = downloadProgress,
                modifier = Modifier.matchParentSize(),
                fillColor = MaterialTheme.colorScheme.primaryContainer,
                accentColor = MaterialTheme.colorScheme.primary
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                M3ImageUtils.TrackImage(
                    imageUrl = song.artworkUri,
                    trackName = song.title,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    applyExpressiveShape = false
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    val pctPrefix = if (isDownloading) {
                        downloadProgress?.takeIf { it >= 0f }?.let { "${(it * 100).toInt()}% • " }.orEmpty()
                    } else ""
                    val cleanArtist = song.artist.takeIf {
                        chromahub.rhythm.app.features.streaming.data.provider.LosslessTrackMatcher.isMeaningfulArtist(it)
                    }.orEmpty()
                    val sizeLabel = if (isDownloaded && downloadedFileSizeBytes != null && downloadedFileSizeBytes > 0L) {
                        chromahub.rhythm.app.shared.presentation.components.common
                            .formatDownloadFileSize(downloadedFileSizeBytes)
                    } else ""
                    val subtitleText = when {
                        isDownloading && cleanArtist.isNotBlank() -> pctPrefix + cleanArtist
                        isDownloading -> pctPrefix.trimEnd(' ', '•')
                        cleanArtist.isNotBlank() && sizeLabel.isNotBlank() -> "$cleanArtist • $sizeLabel"
                        sizeLabel.isNotBlank() -> sizeLabel
                        else -> cleanArtist
                    }
                    if (subtitleText.isNotBlank()) {
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (isDownloading || isDownloaded) {
                    IconButton(
                        onClick = {
                            if (isDownloading) return@IconButton
                            if (isDownloaded) {
                                HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                                android.widget.Toast.makeText(
                                    context,
                                    "Downloaded — tap and hold song for options",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                                return@IconButton
                            }
                            if (onToggleDownload == null) return@IconButton
                            HapticUtils.performHapticFeedback(context, haptic, HapticType.HEAVY)
                            onToggleDownload()
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        CircularDownloadStatusIcon(
                            isDownloaded = isDownloaded,
                            isDownloading = isDownloading,
                            progress = downloadProgress,
                            tint = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color.White else Color(0xFF141414),
                            ringSize = 22.dp,
                            iconSize = 13.dp,
                            idleIconSize = 18.dp
                        )
                    }
                }

                IconButton(
                    onClick = {
                        HapticUtils.performHapticFeedback(context, haptic, HapticType.HEAVY)
                        if (onPlayClick != null) onPlayClick() else onClick()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = RhythmIcons.Play,
                        contentDescription = context.getString(R.string.cd_play),
                        tint = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color.White else Color(0xFF141414),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            DownloadCardBottomProgressBar(
                isDownloading = isDownloading,
                progress = downloadProgress,
                modifier = Modifier.align(Alignment.BottomCenter),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun ModernStreamingPlaylistCard(
    playlist: StreamingPlaylist,
    onClick: () -> Unit,
    customArtworkUri: String? = null,
    onPlayClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    widthSizeClass: WindowWidthSizeClass = WindowWidthSizeClass.Compact,
    heightSizeClass: WindowHeightSizeClass = WindowHeightSizeClass.Medium
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val (cardWidth, cardHeight) = when (widthSizeClass) {
        WindowWidthSizeClass.Compact -> 156.dp to 220.dp
        WindowWidthSizeClass.Medium -> 180.dp to 244.dp
        else -> 200.dp to 264.dp
    }

    ExpressiveCard(
        onClick = {
            HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
            onClick()
        },
        onLongClick = onLongClick,
        modifier = Modifier
            .width(cardWidth)
            .height(cardHeight),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        shape = ExpressiveShapes.Large
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {
            val effectivePlaylistArtwork = customArtworkUri?.takeIf { it.isNotBlank() }
                ?: playlist.artworkUri?.takeIf { it.isNotBlank() }
                ?: playlist.getTracks().firstNotNullOfOrNull { it.artworkUri?.takeIf(String::isNotBlank) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp))
            ) {
                M3ImageUtils.TrackImage(
                    imageUrl = effectivePlaylistArtwork,
                    trackName = playlist.name,
                    modifier = Modifier.fillMaxSize(),
                    applyExpressiveShape = false
                )
                if (onPlayClick != null) {
                    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (isDarkSurface) Color.White else Color(0xFF141414))
                            .clickable {
                                HapticUtils.performHapticFeedback(context, haptic, HapticType.HEAVY)
                                onPlayClick()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = RhythmIcons.Play,
                            contentDescription = "Play",
                            tint = if (isDarkSurface) Color(0xFF141414) else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = playlist.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )

            val resolvedCount = playlist.songCount.takeIf { it > 0 } ?: playlist.getTracks().size
            val countText = if (resolvedCount > 0) {
                if (resolvedCount == 1) "1 song" else "$resolvedCount songs"
            } else null
            val subtitle = listOfNotNull(
                countText,
                playlist.owner?.displayName?.takeIf { it.isNotBlank() }
                    ?: playlist.description?.takeIf { it.isNotBlank() }
            ).joinToString(" • ").ifBlank { "Playlist" }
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

@Composable
private fun ModernExploreSection(
    onCategoryClick: (String) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    Column(modifier = Modifier.fillMaxWidth()) {
        ModernSectionTitle(
            title = "Explore",
            subtitle = "New releases, charts, moods & podcasts"
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val categories = listOf(
                Triple("New Releases", RhythmIcons.AutoAwesome, MaterialTheme.colorScheme.primaryContainer),
                Triple("Charts", MaterialSymbolIcon("trending_up", filled = true), MaterialTheme.colorScheme.secondaryContainer),
                Triple("Moods & Genres", MaterialSymbolIcon("mood", filled = true), MaterialTheme.colorScheme.tertiaryContainer),
                Triple("Podcasts", MaterialSymbolIcon("podcasts", filled = true), MaterialTheme.colorScheme.surfaceContainerHighest)
            )

            categories.forEach { (name, icon, bg) ->
                Card(
                    onClick = {
                        HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                        onCategoryClick(name)
                    },
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = bg),
                    modifier = Modifier
                        .width(150.dp)
                        .height(88.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = name,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
