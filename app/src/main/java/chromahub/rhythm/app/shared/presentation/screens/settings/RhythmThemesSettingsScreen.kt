/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package chromahub.rhythm.app.shared.presentation.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.presentation.components.Material3SettingsGroup
import chromahub.rhythm.app.shared.presentation.components.Material3SettingsItem
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.groupedBottomSheetItemShape
import chromahub.rhythm.app.shared.presentation.components.common.CollapsibleHeaderScreen
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveButtonGroup
import chromahub.rhythm.app.shared.presentation.components.common.ThemedVybeWordmark
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.shared.presentation.components.icons.RhythmIcons
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeBlendMode
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeEffectTrigger
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeRegistry
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeSelectionMode
import chromahub.rhythm.app.ui.LocalMiniPlayerPadding
import chromahub.rhythm.app.util.HapticType
import chromahub.rhythm.app.util.HapticUtils
import java.time.LocalDate

@Composable
fun RhythmThemesSettingsScreen(
    onBackClick: () -> Unit,
    onNavigateTo: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val appSettings = AppSettings.getInstance(context)
    val haptic = LocalHapticFeedback.current

    val rhythmThemesMode by appSettings.rhythmThemesMode.collectAsState()
    val rhythmThemesSelectedId by appSettings.rhythmThemesSelectedId.collectAsState()
    val rhythmThemesBlendMode by appSettings.rhythmThemesBlendMode.collectAsState()
    val rhythmThemesEffectsEnabled by appSettings.rhythmThemesEffectsEnabled.collectAsState()
    val rhythmThemesShowHomeBanner by appSettings.rhythmThemesShowHomeBanner.collectAsState()
    val rhythmThemesLauncherIconMode by appSettings.rhythmThemesLauncherIconMode.collectAsState()
    val rhythmThemesInAppLogoMode by appSettings.rhythmThemesInAppLogoMode.collectAsState()
    val batterySaverEnabled by appSettings.batterySaverEnabled.collectAsState()

    val today = remember { LocalDate.now() }
    val resolvedMode = RhythmThemeSelectionMode.fromStorage(rhythmThemesMode)
    val resolvedBlendMode = RhythmThemeBlendMode.fromStorage(rhythmThemesBlendMode)
    val isEnabled = resolvedMode != RhythmThemeSelectionMode.OFF

    val activePack = remember(resolvedMode, rhythmThemesSelectedId, today) {
        RhythmThemeRegistry.resolvePack(
            today = today,
            mode = resolvedMode,
            manualPackId = rhythmThemesSelectedId
        )
    }

    val canPreviewEffect = activePack != null && rhythmThemesEffectsEnabled && !batterySaverEnabled

    CollapsibleHeaderScreen(
        title = stringResource(R.string.exp_section_rhythm_themes),
        showBackButton = true,
        onBackClick = onBackClick,
        headerContent = {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (isEnabled) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    }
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
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Icon(
                        imageVector = MaterialSymbolIcon("auto_awesome", filled = isEnabled),
                        contentDescription = null,
                        tint = if (isEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(35.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = stringResource(
                            if (isEnabled) R.string.status_active else R.string.status_disabled
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    TunerAnimatedSwitch(
                        checked = isEnabled,
                        onCheckedChange = { enabled ->
                            appSettings.setRhythmThemesMode(
                                if (enabled) RhythmThemeSelectionMode.AUTO.name
                                else RhythmThemeSelectionMode.OFF.name
                            )
                        }
                    )
                }
            }
        }
    ) { modifier ->
        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp + LocalMiniPlayerPadding.current.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 24.dp)
        ) {
            if (isEnabled) {
                item(key = "rhythm_themes_configuration") {
                    val packs = remember { RhythmThemeRegistry.packs }
                    val settingItems = listOf(
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("event_repeat"),
                            title = { Text(stringResource(R.string.rhythm_themes_mode_title)) },
                            description = {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.rhythm_themes_mode_desc))
                                    Spacer(modifier = Modifier.height(10.dp))
                                    ExpressiveButtonGroup(
                                        items = listOf(
                                            stringResource(R.string.rhythm_themes_mode_auto_short),
                                            stringResource(R.string.rhythm_themes_mode_manual_short)
                                        ),
                                        selectedIndex = if (resolvedMode == RhythmThemeSelectionMode.MANUAL) 1 else 0,
                                        onItemClick = { index ->
                                            HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                                            appSettings.setRhythmThemesMode(
                                                if (index == 1) RhythmThemeSelectionMode.MANUAL.name
                                                else RhythmThemeSelectionMode.AUTO.name
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        ),
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("style"),
                            title = { Text(stringResource(R.string.exp_rhythm_themes_packs_header)) },
                            description = {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.rhythm_themes_packs_desc))
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        packs.forEachIndexed { index, pack ->
                                            val isManualSelected = resolvedMode == RhythmThemeSelectionMode.MANUAL &&
                                                RhythmThemeRegistry.findById(rhythmThemesSelectedId)?.id == pack.id
                                            val isAutoActive = resolvedMode == RhythmThemeSelectionMode.AUTO &&
                                                activePack?.id == pack.id
                                            Card(
                                                onClick = {
                                                    HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                                                    appSettings.setRhythmThemesSelectedId(pack.id)
                                                    appSettings.setRhythmThemesMode(RhythmThemeSelectionMode.MANUAL.name)
                                                    chromahub.rhythm.app.util.VybeLauncherIconManager.syncLauncherIcon(
                                                        context = context,
                                                        launcherIconMode = rhythmThemesLauncherIconMode,
                                                        activeThemePackId = pack.id
                                                    )
                                                },
                                                colors = CardDefaults.cardColors(
                                                    containerColor = if (isManualSelected) {
                                                        MaterialTheme.colorScheme.primaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                                    }
                                                ),
                                                shape = groupedBottomSheetItemShape(index, packs.size),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                                ) {
                                                    Column(
                                                        modifier = Modifier.weight(1f),
                                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            Text(
                                                                text = stringResource(pack.titleRes),
                                                                style = MaterialTheme.typography.titleMedium,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = if (isManualSelected) {
                                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                                } else {
                                                                    MaterialTheme.colorScheme.onSurface
                                                                },
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                        val packDesc = pack.descriptionRes?.let { stringResource(it) }
                                                        if (!packDesc.isNullOrBlank()) {
                                                            Text(
                                                                text = packDesc,
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = if (isManualSelected) {
                                                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                                                } else {
                                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                                },
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                        if (pack.scheduleLabel.isNotBlank()) {
                                                            Text(
                                                                text = pack.scheduleLabel,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = if (isManualSelected) {
                                                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                                                                } else {
                                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                                                                }
                                                            )
                                                        }
                                                    }
                                                    if (isManualSelected || isAutoActive) {
                                                        Icon(
                                                            imageVector = RhythmIcons.CheckCircle,
                                                            contentDescription = stringResource(R.string.cd_selected),
                                                            tint = if (isManualSelected) {
                                                                MaterialTheme.colorScheme.onPrimaryContainer
                                                            } else {
                                                                MaterialTheme.colorScheme.primary
                                                            },
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        ),
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("palette"),
                            title = { Text(stringResource(R.string.exp_rhythm_themes_blend_style)) },
                            description = {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.rhythm_themes_blend_desc))
                                    Spacer(modifier = Modifier.height(10.dp))
                                    ExpressiveButtonGroup(
                                        items = listOf(
                                            stringResource(R.string.rhythm_themes_blend_full_short),
                                            stringResource(R.string.rhythm_themes_blend_tint_short)
                                        ),
                                        selectedIndex = if (resolvedBlendMode == RhythmThemeBlendMode.TINT_EXISTING) 1 else 0,
                                        onItemClick = { index ->
                                            HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                                            appSettings.setRhythmThemesBlendMode(
                                                if (index == 1) RhythmThemeBlendMode.TINT_EXISTING.name
                                                else RhythmThemeBlendMode.FULL_PALETTE.name
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        ),
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("blur_on"),
                            title = { Text(stringResource(R.string.exp_rhythm_themes_effects)) },
                            description = {
                                Text(
                                    text = if (batterySaverEnabled) {
                                        stringResource(R.string.exp_rhythm_themes_effects_battery_saver)
                                    } else {
                                        stringResource(R.string.exp_rhythm_themes_effects_desc)
                                    }
                                )
                            },
                            trailingContent = {
                                TunerAnimatedSwitch(
                                    checked = rhythmThemesEffectsEnabled && !batterySaverEnabled,
                                    onCheckedChange = { enabled ->
                                        if (!batterySaverEnabled) {
                                            appSettings.setRhythmThemesEffectsEnabled(enabled)
                                        }
                                    },
                                    enabled = !batterySaverEnabled
                                )
                            },
                            onClick = {
                                if (!batterySaverEnabled) {
                                    HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                                    appSettings.setRhythmThemesEffectsEnabled(!rhythmThemesEffectsEnabled)
                                }
                            }
                        ),
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("view_agenda"),
                            title = { Text(stringResource(R.string.rhythm_themes_show_home_banner_title)) },
                            description = { Text(stringResource(R.string.rhythm_themes_show_home_banner_desc)) },
                            trailingContent = {
                                TunerAnimatedSwitch(
                                    checked = rhythmThemesShowHomeBanner,
                                    onCheckedChange = { show ->
                                        appSettings.setRhythmThemesShowHomeBanner(show)
                                    }
                                )
                            },
                            onClick = {
                                HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                                appSettings.setRhythmThemesShowHomeBanner(!rhythmThemesShowHomeBanner)
                            }
                        )
                    )
                    Material3SettingsGroup(
                        title = stringResource(R.string.rhythm_themes_configuration),
                        items = settingItems,
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                }

                item(key = "rhythm_themes_logo_section") {
                    val logoChoiceOptions = remember {
                        listOf(
                            chromahub.rhythm.app.util.VybeLauncherIconManager.MODE_AUTO to "Match Theme",
                            chromahub.rhythm.app.util.VybeLauncherIconManager.MODE_DEFAULT to "Default",
                            RhythmThemeRegistry.ID_DOOM to "Doom",
                            RhythmThemeRegistry.ID_GOTHAM to "Gotham",
                            RhythmThemeRegistry.ID_SPIDER_VERSE to "Spider-Verse",
                            RhythmThemeRegistry.ID_DUNE to "Dune",
                            RhythmThemeRegistry.ID_PANDORA to "Pandora",
                            RhythmThemeRegistry.ID_GALACTIC to "Galactic",
                            RhythmThemeRegistry.ID_WINTER to "Winter"
                        )
                    }

                    val logoSettingItems = listOf(
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("apps"),
                            title = { Text(stringResource(R.string.rhythm_themes_launcher_icon_title)) },
                            description = {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.rhythm_themes_launcher_icon_desc))
                                    Spacer(modifier = Modifier.height(10.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        items(logoChoiceOptions, key = { "launcher_${it.first}" }) { (choiceId, label) ->
                                            val isSelected = rhythmThemesLauncherIconMode.equals(choiceId, ignoreCase = true)
                                            val resolvedPackId = chromahub.rhythm.app.util.VybeLauncherIconManager.resolvePackIdForLogo(
                                                logoMode = choiceId,
                                                activeThemePackId = activePack?.id
                                            )
                                            val (bgBrush, fgRes) = remember(resolvedPackId) {
                                                launcherIconPreviewSpec(resolvedPackId)
                                            }
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier
                                                    .width(74.dp)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(
                                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                                        else MaterialTheme.colorScheme.surfaceContainerHigh
                                                    )
                                                    .border(
                                                        width = if (isSelected) 2.dp else 1.dp,
                                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                                        shape = RoundedCornerShape(16.dp)
                                                    )
                                                    .clickable {
                                                        HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                                                        appSettings.setRhythmThemesLauncherIconMode(choiceId)
                                                        chromahub.rhythm.app.util.VybeLauncherIconManager.syncLauncherIcon(
                                                            context = context,
                                                            launcherIconMode = choiceId,
                                                            activeThemePackId = activePack?.id
                                                        )
                                                    }
                                                    .padding(vertical = 8.dp, horizontal = 6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(44.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(bgBrush),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    AsyncImage(
                                                        model = remember(context, fgRes) {
                                                            ImageRequest.Builder(context)
                                                                .data(fgRes)
                                                                .size(128)
                                                                .crossfade(false)
                                                                .build()
                                                        },
                                                        contentDescription = label,
                                                        contentScale = ContentScale.Fit,
                                                        colorFilter = if (resolvedPackId == null) ColorFilter.tint(Color(0xFF141414)) else null,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                }
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        ),
                        Material3SettingsItem(
                            icon = MaterialSymbolIcon("branding_watermark"),
                            title = { Text(stringResource(R.string.rhythm_themes_inapp_logo_title)) },
                            description = {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.rhythm_themes_inapp_logo_desc))
                                    Spacer(modifier = Modifier.height(10.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        items(logoChoiceOptions, key = { "wordmark_${it.first}" }) { (choiceId, label) ->
                                            val isSelected = rhythmThemesInAppLogoMode.equals(choiceId, ignoreCase = true)
                                            val resolvedPackId = chromahub.rhythm.app.util.VybeLauncherIconManager.resolvePackIdForLogo(
                                                logoMode = choiceId,
                                                activeThemePackId = activePack?.id
                                            )
                                            val previewPack = RhythmThemeRegistry.findById(resolvedPackId)
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier
                                                    .width(82.dp)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(
                                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                                        else MaterialTheme.colorScheme.surfaceContainerHigh
                                                    )
                                                    .border(
                                                        width = if (isSelected) 2.dp else 1.dp,
                                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                                        shape = RoundedCornerShape(16.dp)
                                                    )
                                                    .clickable {
                                                        HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
                                                        appSettings.setRhythmThemesInAppLogoMode(choiceId)
                                                    }
                                                    .padding(vertical = 8.dp, horizontal = 6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(38.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(Color(0xFF0E1117)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    ThemedVybeWordmark(
                                                        drawableRes = R.drawable.vybe_wordmark,
                                                        contentDescription = label,
                                                        defaultTint = Color.White,
                                                        chromaticOffset = 1.dp,
                                                        logoPackOverride = previewPack,
                                                        modifier = Modifier
                                                            .width(56.dp)
                                                            .height(26.dp)
                                                    )
                                                }
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        )
                    )

                    Material3SettingsGroup(
                        title = stringResource(R.string.rhythm_themes_logo_section),
                        items = logoSettingItems,
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                }

                item(key = "rhythm_themes_test_button") {
                    FilledTonalButton(
                        onClick = {
                            HapticUtils.performHapticFeedback(context, haptic, HapticType.MEDIUM)
                            RhythmThemeEffectTrigger.triggerPreviewBurst()
                        },
                        enabled = canPreviewEffect,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Icon(
                            imageVector = MaterialSymbolIcon("play_arrow", filled = true),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (canPreviewEffect) {
                                stringResource(R.string.exp_rhythm_themes_test_effect)
                            } else {
                                stringResource(R.string.exp_rhythm_themes_test_effect_unavailable)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(100.dp))
            }
        }
    }
}

private fun launcherIconPreviewSpec(packId: String?): Pair<Brush, Int> = when (packId) {
    RhythmThemeRegistry.ID_DOOM -> Brush.linearGradient(
        listOf(Color(0xFF040A07), Color(0xFF091F14), Color(0xFF030806))
    ) to R.drawable.vybe_icon_fg_doom
    RhythmThemeRegistry.ID_WINTER -> Brush.linearGradient(
        listOf(Color(0xFF051224), Color(0xFF0B2D4F), Color(0xFF124A63))
    ) to R.drawable.vybe_icon_fg_winter
    RhythmThemeRegistry.ID_GOTHAM -> Brush.linearGradient(
        listOf(Color(0xFF0A0B0F), Color(0xFF1E293B))
    ) to R.drawable.vybe_icon_fg_gotham
    RhythmThemeRegistry.ID_SPIDER_VERSE -> Brush.linearGradient(
        listOf(Color(0xFF160A2A), Color(0xFF080C1C))
    ) to R.drawable.vybe_icon_fg_spiderverse
    RhythmThemeRegistry.ID_DUNE -> Brush.linearGradient(
        listOf(Color(0xFF1C1006), Color(0xFF2B190B))
    ) to R.drawable.vybe_icon_fg_dune
    RhythmThemeRegistry.ID_PANDORA -> Brush.linearGradient(
        listOf(Color(0xFF04101C), Color(0xFF072C3D))
    ) to R.drawable.vybe_icon_fg_pandora
    RhythmThemeRegistry.ID_GALACTIC -> Brush.linearGradient(
        listOf(Color(0xFF020408), Color(0xFF0D1629))
    ) to R.drawable.vybe_icon_fg_galactic
    else -> Brush.linearGradient(
        listOf(Color(0xFFF3F4F6), Color(0xFFE5E7EB))
    ) to R.drawable.vybe_logo_foreground
}
