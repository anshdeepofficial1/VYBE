/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package chromahub.rhythm.app.shared.presentation.screens.settings



import chromahub.rhythm.app.ui.LocalMiniPlayerPadding
import androidx.compose.foundation.layout.PaddingValues
import chromahub.rhythm.app.shared.presentation.components.icons.RhythmIcons
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.shared.presentation.components.icons.Icon

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import chromahub.rhythm.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.*
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Slider
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import chromahub.rhythm.app.BuildConfig
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.Playlist
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.data.repository.PlaybackStatsRepository
import chromahub.rhythm.app.shared.data.repository.StatsTimeRange
import chromahub.rhythm.app.util.GsonUtils
import chromahub.rhythm.app.util.HapticUtils
import chromahub.rhythm.app.util.HapticType
import coil.compose.AsyncImage
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import kotlin.system.exitProcess
import chromahub.rhythm.app.shared.presentation.components.common.CollapsibleHeaderScreen
import chromahub.rhythm.app.shared.presentation.components.common.ButtonGroupStyle
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveScrollBar
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveButtonGroup
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveGroupButton
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.StandardBottomSheetHeader
import chromahub.rhythm.app.shared.presentation.components.common.StyledProgressBar
import chromahub.rhythm.app.shared.presentation.components.common.ProgressStyle
import chromahub.rhythm.app.shared.presentation.components.common.ThumbStyle
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.LicensesBottomSheet
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.UpdateBottomSheet
import chromahub.rhythm.app.ui.utils.LazyListStateSaver
import chromahub.rhythm.app.features.local.presentation.viewmodel.MusicViewModel
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveShapeProvider
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveShapes
import chromahub.rhythm.app.shared.presentation.components.common.buildSplashBackdropShapes
import chromahub.rhythm.app.shared.presentation.components.common.SplashBackgroundOrbs
import chromahub.rhythm.app.shared.presentation.viewmodel.AppUpdaterViewModel
import chromahub.rhythm.app.shared.presentation.viewmodel.AppVersion
import chromahub.rhythm.app.ui.theme.getFontPreviewStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.io.File
import chromahub.rhythm.app.utils.FontLoader
import chromahub.rhythm.app.ui.theme.parseCustomColorScheme
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.TextView
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.text.HtmlCompat
import chromahub.rhythm.app.shared.presentation.components.common.M3FourColorCircularLoader
import chromahub.rhythm.app.shared.presentation.components.player.PlayingEqIcon
import chromahub.rhythm.app.shared.presentation.components.dialogs.CreatePlaylistDialog
import chromahub.rhythm.app.shared.presentation.components.dialogs.BulkPlaylistExportDialog
import chromahub.rhythm.app.shared.presentation.components.dialogs.PlaylistImportDialog
import chromahub.rhythm.app.shared.presentation.components.common.rememberExpressiveShape
import chromahub.rhythm.app.shared.presentation.components.dialogs.PlaylistOperationProgressDialog
import chromahub.rhythm.app.shared.presentation.components.dialogs.PlaylistOperationResultDialog
import chromahub.rhythm.app.shared.presentation.components.dialogs.AppRestartDialog
import chromahub.rhythm.app.shared.presentation.components.player.PlayerChipOrderBottomSheet
import chromahub.rhythm.app.features.local.presentation.components.settings.HomeSectionOrderBottomSheet
import chromahub.rhythm.app.features.local.presentation.components.settings.LibraryTabOrderBottomSheet
import chromahub.rhythm.app.shared.presentation.components.Material3SettingsGroup
import chromahub.rhythm.app.shared.presentation.components.Material3SettingsItem

import chromahub.rhythm.app.shared.presentation.screens.settings.TunerSettingRow
import chromahub.rhythm.app.shared.presentation.screens.settings.TunerAnimatedSwitch
import chromahub.rhythm.app.shared.presentation.screens.settings.TunerSettingCard
import chromahub.rhythm.app.shared.presentation.screens.settings.SettingItem
import chromahub.rhythm.app.shared.presentation.screens.settings.SettingGroup


@Composable
fun ExperimentalFeaturesScreen(
    onBackClick: () -> Unit,
    onNavigateTo: (String) -> Unit = {},
    onNavigateToGoSettings: (() -> Unit)? = null
) {
    LabsSettingsScreen(
        onBackClick = onBackClick,
        onNavigateTo = onNavigateTo,
        onNavigateToGoSettings = onNavigateToGoSettings
    )
}

@Composable
fun LabsSettingsScreen(
    onBackClick: () -> Unit,
    onNavigateTo: (String) -> Unit = {},
    onNavigateToGoSettings: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val appSettings = AppSettings.getInstance(context)
    val appMode by appSettings.appMode.collectAsState()
    val hapticFeedbackEnabled by appSettings.hapticFeedbackEnabled.collectAsState()
    val enableAlbumEditing by appSettings.enableAlbumEditing.collectAsState()
    val haptic = LocalHapticFeedback.current
    
    val forcePlayerCompactMode by appSettings.forcePlayerCompactMode.collectAsState()
    
    val updaterViewModel: AppUpdaterViewModel = viewModel()
    val latestVersion by updaterViewModel.latestVersion.collectAsState()

    var showRestartDialog by remember { mutableStateOf(false) }
    var restartDialogMessage by remember { mutableStateOf("") }

    val audioRoutingMode by appSettings.audioRoutingMode.collectAsState()
    var showAudioRoutingDialog by remember { mutableStateOf(false) }

    val geminiEnabled by appSettings.geminiLyricsEnabled.collectAsState()
    val geminiApiKey by appSettings.geminiLyricsApiKey.collectAsState()
    val geminiMode by appSettings.geminiLyricsMode.collectAsState()
    val geminiAutoConvert by appSettings.geminiLyricsAutoConvert.collectAsState()
    val geminiRomanizeEnabled by appSettings.geminiLyricsRomanizeEnabled.collectAsState()
    val geminiMusicDnaEnabled by appSettings.geminiMusicDnaEnabled.collectAsState()
    val geminiMoodDjEnabled by appSettings.geminiMoodDjEnabled.collectAsState()
    val geminiListeningSummaryEnabled by appSettings.geminiListeningSummaryEnabled.collectAsState()
    val geminiSmartEqEnabled by appSettings.geminiSmartEqEnabled.collectAsState()
    val geminiFeedCuratorEnabled by appSettings.geminiFeedCuratorEnabled.collectAsState()
    val hasGeminiKey = geminiApiKey.isNotBlank()

    var showGeminiKeyDialog by remember { mutableStateOf(false) }
    var showGeminiModeDialog by remember { mutableStateOf(false) }
    var showGeminiMoodDjDialog by remember { mutableStateOf(false) }
    var showGeminiRecapDialog by remember { mutableStateOf(false) }
    var showGeminiSmartEqDialog by remember { mutableStateOf(false) }
    var aiCacheBytes by remember {
        mutableLongStateOf(chromahub.rhythm.app.infrastructure.network.VybeAiEngine.getCacheSizeBytes(context))
    }

    CollapsibleHeaderScreen(
        title = context.getString(R.string.settings_labs),
        showBackButton = true,
        onBackClick = onBackClick
    ) { modifier ->
        val settingGroups = buildList {
            // VYBE AI Lab (BYOK Google Gemini — 100% optional, works completely without a key)
            add(
                SettingGroup(
                    title = context.getString(R.string.vybe_ai_section_title),
                    items = listOf(
                        SettingItem(
                            icon = MaterialSymbolIcon("auto_awesome", filled = geminiEnabled && hasGeminiKey),
                            title = context.getString(R.string.vybe_ai_enable_title),
                            description = if (hasGeminiKey) {
                                context.getString(R.string.vybe_ai_enable_desc)
                            } else {
                                context.getString(R.string.vybe_ai_optional_hint)
                            },
                            toggleState = geminiEnabled,
                            onToggleChange = { enabled ->
                                appSettings.setGeminiLyricsEnabled(enabled)
                                if (enabled && !hasGeminiKey) {
                                    showGeminiKeyDialog = true
                                }
                            }
                        ),
                        SettingItem(
                            icon = MaterialSymbolIcon("key"),
                            title = context.getString(R.string.vybe_ai_api_key_title),
                            description = if (hasGeminiKey) {
                                context.getString(
                                    R.string.vybe_ai_key_configured_short,
                                    chromahub.rhythm.app.infrastructure.network.VybeAiEngine.maskApiKey(geminiApiKey)
                                )
                            } else {
                                "Not configured — tap to add your Google AI Studio key"
                            },
                            onClick = { showGeminiKeyDialog = true }
                        ),
                        SettingItem(
                            icon = MaterialSymbolIcon("spellcheck"),
                            title = context.getString(R.string.vybe_ai_mode_title),
                            description = geminiMode.displayName,
                            onClick = { showGeminiModeDialog = true }
                        ),
                        SettingItem(
                            icon = MaterialSymbolIcon("lyrics"),
                            title = context.getString(R.string.vybe_ai_romanize_switch_title),
                            description = context.getString(R.string.vybe_ai_romanize_switch_desc),
                            toggleState = geminiRomanizeEnabled,
                            onToggleChange = { appSettings.setGeminiLyricsRomanizeEnabled(it) }
                        ),
                        SettingItem(
                            icon = MaterialSymbolIcon("subtitles"),
                            title = context.getString(R.string.vybe_ai_auto_convert_title),
                            description = context.getString(R.string.vybe_ai_auto_convert_desc),
                            toggleState = geminiAutoConvert,
                            onToggleChange = { enabled ->
                                appSettings.setGeminiLyricsAutoConvert(enabled)
                                if (enabled && !hasGeminiKey) {
                                    showGeminiKeyDialog = true
                                } else if (enabled) {
                                    appSettings.setGeminiLyricsEnabled(true)
                                    appSettings.setGeminiLyricsRomanizeEnabled(true)
                                }
                            }
                        ),
                        SettingItem(
                            icon = MaterialSymbolIcon("psychology"),
                            title = context.getString(R.string.vybe_ai_music_dna_title),
                            description = context.getString(R.string.vybe_ai_music_dna_desc),
                            toggleState = geminiMusicDnaEnabled,
                            onToggleChange = { appSettings.setGeminiMusicDnaEnabled(it) }
                        ),
                        SettingItem(
                            icon = MaterialSymbolIcon("queue_music"),
                            title = context.getString(R.string.vybe_ai_mood_dj_title),
                            description = context.getString(R.string.vybe_ai_mood_dj_desc),
                            toggleState = geminiMoodDjEnabled,
                            onToggleChange = { appSettings.setGeminiMoodDjEnabled(it) },
                            onClick = {
                                if (geminiMoodDjEnabled) showGeminiMoodDjDialog = true
                            }
                        ),
                        SettingItem(
                            icon = MaterialSymbolIcon("insights"),
                            title = context.getString(R.string.vybe_ai_listening_recap_title),
                            description = context.getString(R.string.vybe_ai_listening_recap_desc),
                            toggleState = geminiListeningSummaryEnabled,
                            onToggleChange = { appSettings.setGeminiListeningSummaryEnabled(it) },
                            onClick = {
                                if (geminiListeningSummaryEnabled) showGeminiRecapDialog = true
                            }
                        ),
                        SettingItem(
                            icon = MaterialSymbolIcon("equalizer"),
                            title = context.getString(R.string.vybe_ai_smart_eq_title),
                            description = context.getString(R.string.vybe_ai_smart_eq_desc),
                            toggleState = geminiSmartEqEnabled,
                            onToggleChange = { appSettings.setGeminiSmartEqEnabled(it) },
                            onClick = {
                                if (geminiSmartEqEnabled) showGeminiSmartEqDialog = true
                            }
                        ),
                        SettingItem(
                            icon = MaterialSymbolIcon("recommend"),
                            title = context.getString(R.string.vybe_ai_feed_curator_title),
                            description = context.getString(R.string.vybe_ai_feed_curator_desc),
                            toggleState = geminiFeedCuratorEnabled,
                            onToggleChange = { enabled ->
                                appSettings.setGeminiFeedCuratorEnabled(enabled)
                                if (enabled && !hasGeminiKey) {
                                    showGeminiKeyDialog = true
                                }
                            }
                        ),
                        SettingItem(
                            icon = MaterialSymbolIcon("delete_sweep"),
                            title = context.getString(R.string.vybe_ai_clear_cache_title),
                            description = if (aiCacheBytes > 0L) {
                                context.getString(R.string.vybe_ai_clear_cache_size, aiCacheBytes / 1024L)
                            } else {
                                context.getString(R.string.vybe_ai_clear_cache_empty)
                            },
                            onClick = {
                                chromahub.rhythm.app.infrastructure.network.VybeAiEngine.clearCache(context)
                                aiCacheBytes = chromahub.rhythm.app.infrastructure.network.VybeAiEngine.getCacheSizeBytes(context)
                                Toast.makeText(context, "AI cache cleared", Toast.LENGTH_SHORT).show()
                            }
                        )
                    )
                )
            )

            add(
                SettingGroup(
                    title = context.getString(R.string.settings_metadata_editing),
                    items = listOf(
                        SettingItem(
                            MaterialSymbolIcon("edit"),
                            context.getString(R.string.settings_enable_album_editing),
                            context.getString(R.string.settings_enable_album_editing_desc),
                            toggleState = enableAlbumEditing,
                            onToggleChange = { appSettings.setEnableAlbumEditing(it) }
                        )
                    )
                )
            )
            
            // Developer/Debugging features group
            add(
                SettingGroup(
                    title = context.getString(R.string.exp_developer_debugging),
                    items = listOf(
                        SettingItem(
                            icon = RhythmIcons.Devices.Usb,
                            title = context.getString(R.string.settings_audio_routing_mode),
                            description = when (audioRoutingMode) {
                                "app" -> context.getString(R.string.audio_routing_app)
                                "system" -> context.getString(R.string.audio_routing_system)
                                else -> context.getString(R.string.audio_routing_default)
                            },
                            onClick = { showAudioRoutingDialog = true }
                        ),
                        SettingItem(
                            MaterialSymbolIcon("running_with_errors"),
                            context.getString(R.string.exp_track_error_checker),
                            context.getString(R.string.exp_track_error_checker_desc),
                            toggleState = appSettings.trackErrorCheckerEnabled.collectAsState().value,
                            onToggleChange = { appSettings.setTrackErrorCheckerEnabled(it) }
                        ),
                        SettingItem(
                            RhythmIcons.Code,
                            context.getString(R.string.exp_codec_monitoring),
                            context.getString(R.string.exp_codec_monitoring_desc),
                            toggleState = appSettings.codecMonitoringEnabled.collectAsState().value,
                            onToggleChange = { appSettings.setCodecMonitoringEnabled(it) }
                        ),
                        SettingItem(
                            RhythmIcons.Headphones,
                            context.getString(R.string.exp_audio_device_logging),
                            context.getString(R.string.exp_audio_device_logging_desc),
                            toggleState = appSettings.audioDeviceLoggingEnabled.collectAsState().value,
                            onToggleChange = { appSettings.setAudioDeviceLoggingEnabled(it) }
                        ),
                        SettingItem(
                            RhythmIcons.BugReport,
                            context.getString(R.string.exp_test_crash),
                            context.getString(R.string.exp_test_crash_desc),
                            onClick = { chromahub.rhythm.app.util.CrashReporter.testCrash() }
                        ),
                        SettingItem(
                            MaterialSymbolIcon("smartphone"),
                            context.getString(R.string.exp_force_player_compact_mode),
                            context.getString(R.string.exp_force_player_compact_mode_desc),
                            toggleState = forcePlayerCompactMode,
                            onToggleChange = { appSettings.setForcePlayerCompactMode(it) }
                        ),
                        SettingItem(
                            MaterialSymbolIcon("cloud_queue"),
                            context.getString(R.string.exp_go_mode),
                            context.getString(R.string.exp_go_mode_desc),
                            toggleState = appMode == "STREAMING",
                            onToggleChange = { enabled ->
                                appSettings.setAppMode(if (enabled) "STREAMING" else "LOCAL")
                            },
                            onClick = { onNavigateToGoSettings?.invoke() }
                        )
                    )
                )
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp + LocalMiniPlayerPadding.current.calculateBottomPadding()),
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 24.dp)
        ) {
            items(settingGroups, key = { "setting_${it.title}_${settingGroups.indexOf(it)}" }) { group ->
                Spacer(modifier = Modifier.height(24.dp))

                val materialItems = group.items.map { item ->
                    toMaterial3SettingsItem(context = context, item = item)
                }

                Material3SettingsGroup(
                    title = group.title,
                    items = materialItems,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            }




            
            item {
                Spacer(modifier = Modifier.height(16.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = MaterialSymbolIcon("lightbulb", filled = true),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = context.getString(R.string.updates_experimental_coming),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(40.dp)) }
        }
    }

    if (showRestartDialog) {
        AppRestartDialog(
            onDismiss = { showRestartDialog = false },
            onRestart = {
                showRestartDialog = false
                chromahub.rhythm.app.util.AppRestarter.restartApp(context)
            },
            onContinue = {
                showRestartDialog = false
            },
            message = restartDialogMessage
        )
    }

    if (showAudioRoutingDialog) {
        AudioRoutingDialog(
            onDismiss = { showAudioRoutingDialog = false },
            appSettings = appSettings,
            context = context,
            haptic = haptic
        )
    }

    if (showGeminiKeyDialog) {
        chromahub.rhythm.app.shared.presentation.components.lyrics.GeminiApiKeySetupDialog(
            onDismiss = { showGeminiKeyDialog = false }
        )
    }

    if (showGeminiModeDialog) {
        AlertDialog(
            onDismissRequest = { showGeminiModeDialog = false },
            title = { Text(context.getString(R.string.vybe_ai_mode_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    chromahub.rhythm.app.shared.data.model.GeminiRomanizationMode.entries.forEach { option ->
                        val selected = option == geminiMode
                        val helper = when (option) {
                            chromahub.rhythm.app.shared.data.model.GeminiRomanizationMode.HINGLISH ->
                                "Converts Punjabi/Hindi/regional script into natural Hinglish letters (no translation)"
                            chromahub.rhythm.app.shared.data.model.GeminiRomanizationMode.PHONETIC_ENGLISH ->
                                "Spells out any foreign script phonetically in English letters (no translation)"
                            chromahub.rhythm.app.shared.data.model.GeminiRomanizationMode.DUAL_BILINGUAL ->
                                "Shows the original script alongside the Hinglish/Latin line together"
                            chromahub.rhythm.app.shared.data.model.GeminiRomanizationMode.MEANING_TRANSLATION ->
                                "Translates the meaning of foreign lyrics into natural English"
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    appSettings.setGeminiLyricsMode(option)
                                    showGeminiModeDialog = false
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = option.displayName,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = helper,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGeminiModeDialog = false }) { Text("Close") }
            }
        )
    }

    if (showGeminiMoodDjDialog) {
        chromahub.rhythm.app.shared.presentation.components.lyrics.VybeAiMoodDjDialog(
            onDismiss = { showGeminiMoodDjDialog = false },
            onOpenApiKeyDialog = {
                showGeminiMoodDjDialog = false
                showGeminiKeyDialog = true
            }
        )
    }

    if (showGeminiRecapDialog) {
        chromahub.rhythm.app.shared.presentation.components.lyrics.VybeAiListeningRecapDialog(
            onDismiss = { showGeminiRecapDialog = false },
            onOpenApiKeyDialog = {
                showGeminiRecapDialog = false
                showGeminiKeyDialog = true
            }
        )
    }

    if (showGeminiSmartEqDialog) {
        chromahub.rhythm.app.shared.presentation.components.lyrics.VybeAiSmartEqDialog(
            onDismiss = { showGeminiSmartEqDialog = false },
            onOpenApiKeyDialog = {
                showGeminiSmartEqDialog = false
                showGeminiKeyDialog = true
            }
        )
    }
}



fun getUpdateSourceLabel(context: Context, source: String): String {
    return when (source.lowercase()) {
        "github" -> context.getString(R.string.updates_source_github_label)
        "fdroid" -> context.getString(R.string.updates_source_fdroid_label)
        else -> context.getString(R.string.updates_source_installed_label)
    }
}



/**
 * Toggle card for individual decoration elements
 */
@Composable
fun DecorationToggleCard(
    title: String,
    description: String,
    icon: MaterialSymbolIcon,
    isEnabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isEnabled)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            else
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Icon with background
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isEnabled)
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                else
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.1f),
                modifier = Modifier.size(36.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isEnabled)
                            MaterialTheme.colorScheme.primary
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Text content
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (isEnabled)
                        MaterialTheme.colorScheme.onSurface
                    else
                        MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }

            // Toggle switch
            TunerAnimatedSwitch(
                checked = isEnabled,
                onCheckedChange = {
                    onToggle(it)
                }
            )
        }
    }
}



fun getFestivalDisplayName(festivalType: String): String {
    return when (festivalType) {
        "CHRISTMAS" -> "Christmas"
        "NEW_YEAR" -> "New Year"
        "NONE" -> "None"
        "CUSTOM" -> "Custom"
        else -> "Not selected"
    }
}