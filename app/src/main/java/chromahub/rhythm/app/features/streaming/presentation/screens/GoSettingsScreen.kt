/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.presentation.screens

import chromahub.rhythm.app.shared.presentation.components.bottomsheets.AdaptiveSheetScrollContainer
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.RhythmAdaptiveModalSheet
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.SheetAdaptiveType
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.StandardBottomSheetHeader
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.groupedBottomSheetItemShape

import chromahub.rhythm.app.shared.presentation.components.icons.RhythmIcons
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.shared.presentation.components.icons.Icon

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.features.streaming.presentation.viewmodel.StreamingMusicViewModel
import chromahub.rhythm.app.features.streaming.data.provider.YouTubeMusicAccountMode
import chromahub.rhythm.app.shared.presentation.components.common.CollapsibleHeaderScreen
import chromahub.rhythm.app.shared.presentation.components.Material3SettingsGroup
import chromahub.rhythm.app.shared.presentation.components.Material3SettingsItem
import chromahub.rhythm.app.shared.presentation.screens.settings.TunerAnimatedSwitch
import chromahub.rhythm.app.util.HapticUtils
import chromahub.rhythm.app.util.HapticType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.SheetValue
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import chromahub.rhythm.app.features.streaming.presentation.model.StreamingServiceOptions
import chromahub.rhythm.app.core.utils.NetworkUtils
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.StandardBottomSheetHeader
import androidx.compose.ui.text.style.TextOverflow
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import chromahub.rhythm.app.R
import chromahub.rhythm.app.BuildConfig
import chromahub.rhythm.app.ui.LocalMiniPlayerPadding

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoSettingsScreen(
    onBackClick: () -> Unit,
    onConfigureCurrentProvider: (String) -> Unit = {},
    viewModel: StreamingMusicViewModel = viewModel()
) {
    val managedHiFiAvailable = BuildConfig.VYBE_HIGH_QUALITY_AUDIO_SERVICE_URL.isNotBlank() ||
        BuildConfig.VYBE_LOSSLESS_AUDIO_SERVICE_URL.isNotBlank()
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val appSettings = remember { AppSettings.getInstance(context) }
    val scope = rememberCoroutineScope()

    // Collect streaming settings
    val selectedService by appSettings.streamingService.collectAsState()
    val wifiStreamingQuality by appSettings.wifiStreamingQuality.collectAsState()
    val mobileStreamingQuality by appSettings.mobileStreamingQuality.collectAsState()
    val preferAudioExtensions by appSettings.preferAudioExtensions.collectAsState()
    val autoHiFiLossless by appSettings.autoHiFiLossless.collectAsState()
    val customEchoHighUrl by appSettings.customEchoHighUrl.collectAsState()
    val customEchoLosslessUrl by appSettings.customEchoLosslessUrl.collectAsState()
    val customHiFiApiUrls by appSettings.customHiFiApiUrls.collectAsState()
    val allowCellularStreaming by appSettings.allowCellularStreaming.collectAsState()
    val dataSaverEnabled by appSettings.dataSaverEnabled.collectAsState()
    val appMode by appSettings.appMode.collectAsState()

    // Entrance animation
    var showContent by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        showContent = true
    }

    val contentAlpha by animateFloatAsState(
        targetValue = if (showContent) 1f else 0f,
        animationSpec = tween(durationMillis = 350)
    )

    val contentOffset by animateFloatAsState(
        targetValue = if (showContent) 0f else 20f,
        animationSpec = tween(durationMillis = 380)
    )

    // Derived streaming state. YouTube Music has an explicit account choice, so its
    // connected state comes from that choice instead of a stored server session.
    val sessions by viewModel.serviceSessions.collectAsState()
    val youtubeAccount by viewModel.youtubeAccount.collectAsState()
    val selectedSession = sessions[selectedService]
    val isYouTubeSelected = selectedService == StreamingServiceOptions.YOUTUBE_MUSIC
    val selectedServiceConnected = if (isYouTubeSelected) {
        youtubeAccount.isConnected
    } else {
        selectedSession?.isConnected == true
    }

    // Reload sessions when appMode changes to show current streaming state
    LaunchedEffect(appMode, selectedService) {
        // Trigger refresh if we switched to streaming mode and session might be stale
        if (appMode == "STREAMING" && !selectedServiceConnected && !isYouTubeSelected) {
            viewModel.refreshCurrentSession()
        }
    }

    var qualityTarget by remember { mutableStateOf<QualityTarget?>(null) }
    var showHiFiSourcesSheet by remember { mutableStateOf(false) }
    val customExtensionConfigured = remember(customEchoHighUrl, customEchoLosslessUrl) {
        customEchoHighUrl.isNotBlank() ||
            customEchoLosslessUrl.isNotBlank() ||
            BuildConfig.VYBE_HIGH_QUALITY_AUDIO_SERVICE_URL.isNotBlank() ||
            BuildConfig.VYBE_LOSSLESS_AUDIO_SERVICE_URL.isNotBlank()
    }
    val customHiFiPoolConfigured = remember(customHiFiApiUrls) {
        customHiFiApiUrls.isNotBlank()
    }

    CollapsibleHeaderScreen(
        title = "Hi-Fi & Audio Quality",
        showBackButton = true,
        onBackClick = {
            showContent = false
            scope.launch {
                delay(380)
                onBackClick()
            }
        },
        headerContent = {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (appMode == "STREAMING")
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                    else
                        MaterialTheme.colorScheme.surfaceContainer
                ),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = MaterialSymbolIcon("cloud_queue"),
                        contentDescription = null,
                        tint = if (appMode == "STREAMING") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(35.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (appMode == "STREAMING") stringResource(R.string.status_active) else stringResource(R.string.status_disabled),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    TunerAnimatedSwitch(
                        checked = appMode == "STREAMING",
                        onCheckedChange = { enabled ->
                            if (enabled) appSettings.setAppMode("STREAMING") else appSettings.setAppMode("LOCAL")
                        }
                    )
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
                Material3SettingsGroup(
                    title = "Audio Quality & Lossless",
                    items = listOf(
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("high_quality"),
                            title = { Text(text = stringResource(R.string.hifi_sources_title)) },
                            description = {
                                Text(
                                    text = stringResource(
                                        when {
                                            autoHiFiLossless -> R.string.hifi_sources_auto_ready
                                            customExtensionConfigured || customHiFiPoolConfigured -> R.string.hifi_sources_custom_ready
                                            else -> R.string.hifi_sources_disabled
                                        }
                                    )
                                )
                            },
                            onClick = { showHiFiSourcesSheet = true }
                        ),
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("wifi"),
                            title = { Text(text = "Wi-Fi audio quality") },
                            description = {
                                Text(text = "${streamingQualityLabel(wifiStreamingQuality, context)} • ${estimatedDataUse(wifiStreamingQuality)}")
                            },
                            onClick = { qualityTarget = QualityTarget.WIFI }
                        ),
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("network_cell"),
                            title = { Text(text = "Mobile data audio quality") },
                            description = {
                                Text(text = "${streamingQualityLabel(mobileStreamingQuality, context)} • ${estimatedDataUse(mobileStreamingQuality)}")
                            },
                            onClick = { qualityTarget = QualityTarget.MOBILE }
                        ),
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("refresh"),
                            title = { Text(text = stringResource(R.string.streaming_force_refresh_title)) },
                            description = { Text(text = stringResource(R.string.streaming_force_refresh_desc)) },
                            onClick = {
                                HapticUtils.performHapticFeedback(context, haptics, HapticType.LIGHT)
                                viewModel.forceRefreshCurrentAudioSource()
                                android.widget.Toast.makeText(
                                    context,
                                    context.getString(R.string.streaming_force_refresh_started),
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        ),
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("extension"),
                            title = { Text(text = stringResource(R.string.vybe_hifi_title)) },
                            description = {
                                Text(
                                    text = if (managedHiFiAvailable || customExtensionConfigured)
                                        stringResource(R.string.vybe_hifi_ready)
                                    else
                                        "Lossless: up to 24-bit FLAC | High: 320 kbps | Standard: 160 kbps | Low: data-saver"
                                )
                            },
                            trailingContent = if (managedHiFiAvailable || customExtensionConfigured) {{
                                TunerAnimatedSwitch(
                                    checked = preferAudioExtensions,
                                    onCheckedChange = appSettings::setPreferAudioExtensions,
                                    enabled = true
                                )
                            }} else null
                        )
                    )
                )
            }

            item {
                Material3SettingsGroup(
                    title = stringResource(R.string.gosettingsscreen_network),
                    items = listOf(
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("mobile_friendly"),
                            title = { Text(text = stringResource(R.string.exp_cellular_streaming)) },
                            description = { Text(text = stringResource(R.string.gosettingsscreen_enable_streaming_over_mobile)) },
                            trailingContent = {
                                TunerAnimatedSwitch(
                                    checked = allowCellularStreaming,
                                    onCheckedChange = { appSettings.setAllowCellularStreaming(it) }
                                )
                            }
                        ),
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("data_saver_on", filled = true),
                            title = { Text(text = "Data Saver") },
                            description = { Text(text = "Stream at lower bitrates and disable pre-buffering to conserve data") },
                            trailingContent = {
                                TunerAnimatedSwitch(
                                    checked = dataSaverEnabled,
                                    onCheckedChange = viewModel::setDataSaverEnabled
                                )
                            }
                        )
                    )
                )
            }

            item { Spacer(modifier = Modifier.height(18.dp)) }
        }
    }

    // Render sheets when requested
    qualityTarget?.let { target ->
        QualitySelectionBottomSheet(
            selectedQuality = when (target) {
                QualityTarget.WIFI -> wifiStreamingQuality
                QualityTarget.MOBILE -> mobileStreamingQuality
            }.uppercase(),
            onDismiss = { qualityTarget = null },
            onSelect = { quality ->
                HapticUtils.performHapticFeedback(context, haptics, HapticType.LIGHT)
                when (target) {
                    QualityTarget.WIFI -> appSettings.setWifiStreamingQuality(quality)
                    QualityTarget.MOBILE -> appSettings.setMobileStreamingQuality(quality)
                }
                viewModel.forceRefreshCurrentAudioSource()
                qualityTarget = null
            }
        )
    }

    if (showHiFiSourcesSheet) {
        HiFiSourcesBottomSheet(
            initialAutoHiFi = autoHiFiLossless,
            initialEchoHighUrl = customEchoHighUrl,
            initialEchoLosslessUrl = customEchoLosslessUrl,
            initialHiFiPoolUrls = customHiFiApiUrls,
            onDismiss = { showHiFiSourcesSheet = false },
            onSave = { autoHiFi, echoHigh, echoLossless, poolUrls ->
                appSettings.setAutoHiFiLossless(autoHiFi)
                appSettings.setCustomEchoHighUrl(echoHigh)
                appSettings.setCustomEchoLosslessUrl(echoLossless)
                appSettings.setCustomHiFiApiUrls(poolUrls)
                viewModel.forceRefreshCurrentAudioSource()
                showHiFiSourcesSheet = false
            }
        )
    }

}

private enum class QualityTarget { WIFI, MOBILE }

private fun estimatedDataUse(quality: String): String = when (quality.uppercase()) {
    "LOW" -> "about 43 MB/hour"
    "NORMAL" -> "about 72 MB/hour"
    "HIGH" -> "up to 144 MB/hour"
    "LOSSLESS" -> "roughly 300 MB-1.5 GB/hour"
    else -> "usage varies"
}

@Composable
private fun HiFiSourcesBottomSheet(
    initialAutoHiFi: Boolean,
    initialEchoHighUrl: String,
    initialEchoLosslessUrl: String,
    initialHiFiPoolUrls: String,
    onDismiss: () -> Unit,
    onSave: (Boolean, String, String, String) -> Unit
) {
    var autoHiFi by remember(initialAutoHiFi) { mutableStateOf(initialAutoHiFi) }
    var echoHighUrl by remember(initialEchoHighUrl) { mutableStateOf(initialEchoHighUrl) }
    var echoLosslessUrl by remember(initialEchoLosslessUrl) { mutableStateOf(initialEchoLosslessUrl) }
    var hifiPoolUrls by remember(initialHiFiPoolUrls) { mutableStateOf(initialHiFiPoolUrls) }
    var showAdvancedServers by remember(initialEchoHighUrl, initialEchoLosslessUrl, initialHiFiPoolUrls) {
        mutableStateOf(
            initialEchoHighUrl.isNotBlank() ||
                initialEchoLosslessUrl.isNotBlank() ||
                initialHiFiPoolUrls.isNotBlank()
        )
    }
    val scrollState = rememberScrollState()

    val invalidUrl = listOf(echoHighUrl, echoLosslessUrl)
        .filter { it.isNotBlank() }
        .any { !it.trim().startsWith("https://", ignoreCase = true) } ||
        hifiPoolUrls.split(',', '\n', ';', ' ')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .any { !it.startsWith("https://", ignoreCase = true) }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )

    RhythmAdaptiveModalSheet(
        adaptiveType = SheetAdaptiveType.COMPACT_DIALOG,
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.primary) },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()
    ) {
        StandardBottomSheetHeader(
            title = stringResource(R.string.hifi_sources_sheet_title),
            subtitle = stringResource(R.string.hifi_sources_sheet_subtitle),
            visible = true
        )
        AdaptiveSheetScrollContainer(
            scrollState = scrollState,
            modifier = Modifier.fillMaxWidth()
        ) { endPadding ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(start = 24.dp, end = 24.dp + endPadding, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.hifi_sources_auto_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.hifi_sources_auto_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TunerAnimatedSwitch(
                            checked = autoHiFi,
                            onCheckedChange = { autoHiFi = it }
                        )
                    }
                }

                OutlinedButton(
                    onClick = { showAdvancedServers = !showAdvancedServers },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (showAdvancedServers) "Hide custom endpoint URLs" else "Optional: Custom lossless endpoints"
                    )
                }

                if (showAdvancedServers) {
                    OutlinedTextField(
                        value = echoLosslessUrl,
                        onValueChange = { echoLosslessUrl = it.trim() },
                        label = { Text(stringResource(R.string.hifi_sources_echo_lossless_label)) },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = echoHighUrl,
                        onValueChange = { echoHighUrl = it.trim() },
                        label = { Text(stringResource(R.string.hifi_sources_echo_high_label)) },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = hifiPoolUrls,
                        onValueChange = { hifiPoolUrls = it },
                        label = { Text(stringResource(R.string.hifi_sources_pool_urls_label)) },
                        placeholder = { Text("https://...") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (invalidUrl) {
                        Text(
                            text = stringResource(R.string.audio_extensions_https_required),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            onSave(
                                autoHiFi,
                                echoHighUrl.trim(),
                                echoLosslessUrl.trim(),
                                hifiPoolUrls.trim()
                            )
                        },
                        enabled = !invalidUrl
                    ) {
                        Text(stringResource(R.string.qobuz_connection_save))
                    }
                }
            }
        }
    }
}

@Composable
private fun QualitySelectionBottomSheet(
    selectedQuality: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))

    RhythmAdaptiveModalSheet(
        adaptiveType = SheetAdaptiveType.COMPACT_DIALOG,
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.primary) },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()
    ) {
        StandardBottomSheetHeader(
            title = stringResource(R.string.streaming_settings_quality),
            subtitle = stringResource(R.string.streaming_settings_quality_sheet_desc),
            visible = true
        )

        val scrollState = rememberScrollState()

        AdaptiveSheetScrollContainer(
            scrollState = scrollState,
            modifier = Modifier.fillMaxWidth()
        ) { endPadding ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(start = 24.dp, end = 24.dp + endPadding, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                streamingQualityOptions.forEachIndexed { index, option ->
                    val isSelected = selectedQuality == option.value

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = groupedBottomSheetItemShape(index, streamingQualityOptions.size),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        ),
                        onClick = { onSelect(option.value) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StreamingQualityTierBadge(option.badgeText, isSelected)

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(id = option.titleRes),
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                Text(
                                    text = stringResource(id = option.descriptionRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }

                            if (isSelected) {
                                Icon(
                                    imageVector = RhythmIcons.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
