/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.components.lyrics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.infrastructure.network.VybeAiEngine
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.GeminiRomanizationMode
import chromahub.rhythm.app.shared.data.model.LyricsData
import chromahub.rhythm.app.shared.presentation.components.common.ExpressiveButtonGroup
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.util.HapticType
import chromahub.rhythm.app.util.HapticUtils
import kotlinx.coroutines.launch

/**
 * Resolves the display lyrics for a player/lyrics view while keeping the underlying
 * [originalLyrics] completely untouched for editing, saving, and toggling back.
 * Also handles optional auto-conversion when the user enables it with their Gemini key.
 */
@Composable
fun rememberEffectiveGeminiLyrics(
    originalLyrics: LyricsData?,
    songTitle: String?,
    songArtist: String?
): LyricsData? {
    val context = LocalContext.current
    val appSettings = remember(context) { AppSettings.getInstance(context) }
    val geminiEnabled by appSettings.geminiLyricsEnabled.collectAsState()
    val geminiApiKey by appSettings.geminiLyricsApiKey.collectAsState()
    val geminiMode by appSettings.geminiLyricsMode.collectAsState()
    val geminiAutoConvert by appSettings.geminiLyricsAutoConvert.collectAsState()
    val geminiRomanizeEnabled by appSettings.geminiLyricsRomanizeEnabled.collectAsState()
    val convertedMap by VybeAiEngine.convertedByKey.collectAsState()
    val activeKeys by VybeAiEngine.activeKeys.collectAsState()

    val key = remember(originalLyrics, geminiMode) {
        VybeAiEngine.computeFingerprint(originalLyrics, geminiMode)
    }

    LaunchedEffect(key, geminiEnabled, geminiRomanizeEnabled, geminiAutoConvert, geminiApiKey, originalLyrics) {
        if (originalLyrics != null &&
            geminiEnabled &&
            geminiRomanizeEnabled &&
            geminiAutoConvert &&
            geminiApiKey.isNotBlank() &&
            VybeAiEngine.needsRomanization(originalLyrics) &&
            key.isNotEmpty() &&
            key !in convertedMap &&
            !VybeAiEngine.isConvertingFor(originalLyrics, geminiMode)
        ) {
            VybeAiEngine.toggleOrConvertLyrics(
                context = context,
                original = originalLyrics,
                songTitle = songTitle,
                artist = songArtist,
                forceActivate = true
            )
        }
    }

    return remember(originalLyrics, geminiMode, convertedMap, activeKeys) {
        VybeAiEngine.getCachedActiveLyrics(context, originalLyrics, geminiMode)
    }
}

/**
 * Compact sparkle toggle button placed inside player/fullscreen lyrics areas.
 * Tapping opens [VybeAiLyricsToolsSheet] with Hinglish/Latin conversion and Song Story (Music DNA).
 */
@Composable
fun GeminiLyricsFloatingButton(
    originalLyrics: LyricsData?,
    songTitle: String?,
    songArtist: String?,
    onNavigateToLyricsSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val appSettings = remember(context) { AppSettings.getInstance(context) }
    val geminiEnabled by appSettings.geminiLyricsEnabled.collectAsState()
    val romanizeEnabled by appSettings.geminiLyricsRomanizeEnabled.collectAsState()
    val musicDnaEnabled by appSettings.geminiMusicDnaEnabled.collectAsState()
    val geminiMode by appSettings.geminiLyricsMode.collectAsState()
    val activeKeys by VybeAiEngine.activeKeys.collectAsState()
    val convertingKeys by VybeAiEngine.convertingKeys.collectAsState()

    if (!geminiEnabled && !romanizeEnabled && !musicDnaEnabled) return

    var showToolsSheet by remember { mutableStateOf(false) }
    var showKeyDialog by remember { mutableStateOf(false) }

    val key = remember(originalLyrics, geminiMode) {
        VybeAiEngine.computeFingerprint(originalLyrics, geminiMode)
    }
    val isActive = key.isNotEmpty() && key in activeKeys
    val isConverting = key.isNotEmpty() && key in convertingKeys

    FilledTonalIconToggleButton(
        checked = isActive,
        onCheckedChange = {
            HapticUtils.performHapticFeedback(context, haptic, HapticType.LIGHT)
            showToolsSheet = true
        },
        modifier = modifier.size(44.dp)
    ) {
        if (isConverting) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = MaterialSymbolIcon("auto_awesome", filled = isActive),
                contentDescription = stringResource(R.string.vybe_ai_button_cd),
                modifier = Modifier.size(21.dp)
            )
        }
    }

    if (showToolsSheet) {
        VybeAiLyricsToolsSheet(
            originalLyrics = originalLyrics,
            songTitle = songTitle,
            songArtist = songArtist,
            onDismiss = { showToolsSheet = false },
            onOpenApiKeyDialog = {
                showToolsSheet = false
                showKeyDialog = true
            },
            onOpenLyricsSettings = if (onNavigateToLyricsSettings != null) {
                {
                    showToolsSheet = false
                    onNavigateToLyricsSettings()
                }
            } else null
        )
    }

    if (showKeyDialog) {
        GeminiApiKeySetupDialog(
            onDismiss = { showKeyDialog = false },
            onOpenFullSettings = onNavigateToLyricsSettings?.let { nav ->
                {
                    showKeyDialog = false
                    nav()
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VybeAiLyricsToolsSheet(
    originalLyrics: LyricsData?,
    songTitle: String?,
    songArtist: String?,
    onDismiss: () -> Unit,
    onOpenApiKeyDialog: () -> Unit,
    onOpenLyricsSettings: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appSettings = remember(context) { AppSettings.getInstance(context) }
    val apiKey by appSettings.geminiLyricsApiKey.collectAsState()
    val mode by appSettings.geminiLyricsMode.collectAsState()
    val romanizeEnabled by appSettings.geminiLyricsRomanizeEnabled.collectAsState()
    val musicDnaEnabled by appSettings.geminiMusicDnaEnabled.collectAsState()
    val activeKeys by VybeAiEngine.activeKeys.collectAsState()
    val convertingKeys by VybeAiEngine.convertingKeys.collectAsState()
    val lastError by VybeAiEngine.lastError.collectAsState()

    val hasKey = apiKey.isNotBlank()
    val key = remember(originalLyrics, mode) { VybeAiEngine.computeFingerprint(originalLyrics, mode) }
    val isActive = key.isNotEmpty() && key in activeKeys
    val isConverting = key.isNotEmpty() && key in convertingKeys
    val canConvert = VybeAiEngine.needsRomanization(originalLyrics)

    var dnaSummary by remember { mutableStateOf<String?>(null) }
    var dnaLoading by remember { mutableStateOf(false) }
    var dnaError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = MaterialSymbolIcon("auto_awesome", filled = true),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.vybe_ai_section_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = if (hasKey) {
                            stringResource(R.string.vybe_ai_key_configured_short, VybeAiEngine.maskApiKey(apiKey))
                        } else {
                            stringResource(R.string.vybe_ai_optional_hint)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (romanizeEnabled) Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.vybe_ai_romanize_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = stringResource(R.string.vybe_ai_romanize_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val modeEntries = GeminiRomanizationMode.entries
                    ExpressiveButtonGroup(
                        items = modeEntries.map { it.shortLabel },
                        selectedIndex = modeEntries.indexOf(mode).coerceAtLeast(0),
                        onItemClick = { idx ->
                            appSettings.setGeminiLyricsMode(modeEntries[idx])
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (!hasKey) {
                                onOpenApiKeyDialog()
                                return@Button
                            }
                            if (originalLyrics == null) return@Button
                            scope.launch {
                                val res = VybeAiEngine.toggleOrConvertLyrics(
                                    context = context,
                                    original = originalLyrics,
                                    songTitle = songTitle,
                                    artist = songArtist
                                )
                                res.onSuccess { active ->
                                    appSettings.setGeminiLyricsEnabled(true)
                                    val msg = if (active) {
                                        "Converted: ${mode.displayName}"
                                    } else {
                                        "Showing original script"
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        enabled = !isConverting && (originalLyrics != null && (canConvert || isActive || !hasKey)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isConverting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Converting script…")
                        } else {
                            Text(
                                when {
                                    !hasKey -> "Add Gemini API Key"
                                    isActive -> "Show Original Script"
                                    !canConvert -> "Already in Readable Latin"
                                    else -> "Apply ${mode.shortLabel}"
                                }
                            )
                        }
                    }
                    if (!lastError.isNullOrBlank()) {
                        Text(
                            text = lastError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Secondary action: Echo-inspired Song Story & Vibe ("Music DNA")
            if (musicDnaEnabled) Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.vybe_ai_music_dna_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = stringResource(R.string.vybe_ai_music_dna_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!dnaSummary.isNullOrBlank()) {
                        Text(
                            text = dnaSummary.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (!dnaError.isNullOrBlank()) {
                        Text(
                            text = dnaError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            if (!hasKey) {
                                onOpenApiKeyDialog()
                                return@FilledTonalButton
                            }
                            dnaLoading = true
                            dnaError = null
                            scope.launch {
                                val res = VybeAiEngine.fetchSongVibeSummary(
                                    context = context,
                                    songTitle = songTitle.orEmpty().ifBlank { "Unknown Track" },
                                    artist = songArtist.orEmpty().ifBlank { "Unknown Artist" },
                                    lyricsSnippet = originalLyrics?.plainLyrics ?: originalLyrics?.syncedLyrics,
                                    apiKey = apiKey,
                                    mode = mode
                                )
                                dnaLoading = false
                                res.onSuccess { dnaSummary = it }
                                    .onFailure { dnaError = it.message ?: "Could not load Song DNA." }
                            }
                        },
                        enabled = !dnaLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (dnaLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Analyzing song vibe…")
                        } else {
                            Text(if (!hasKey) "Add Gemini API Key" else if (dnaSummary == null) "Reveal Song Vibe & Story" else "Refresh Summary")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenApiKeyDialog,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (hasKey) "Manage API Key" else "Add API Key", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (onOpenLyricsSettings != null) {
                    TextButton(
                        onClick = onOpenLyricsSettings,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("AI Settings", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
fun GeminiApiKeySetupDialog(
    onDismiss: () -> Unit,
    onOpenFullSettings: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appSettings = remember(context) { AppSettings.getInstance(context) }
    val savedKey by appSettings.geminiLyricsApiKey.collectAsState()
    val savedMode by appSettings.geminiLyricsMode.collectAsState()

    var keyInput by remember(savedKey) { mutableStateOf(savedKey) }
    var showKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vybe_ai_api_key_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.vybe_ai_api_key_dialog_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = {
                        keyInput = it
                        testStatus = null
                    },
                    label = { Text("Google Gemini API Key") },
                    placeholder = { Text("AIza...") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = MaterialSymbolIcon(if (showKey) "visibility_off" else "visibility"),
                                contentDescription = if (showKey) "Hide key" else "Show key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                val modeEntries = GeminiRomanizationMode.entries
                ExpressiveButtonGroup(
                    items = modeEntries.map { it.shortLabel },
                    selectedIndex = modeEntries.indexOf(savedMode).coerceAtLeast(0),
                    onItemClick = { idx ->
                        appSettings.setGeminiLyricsMode(modeEntries[idx])
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            testing = true
                            testStatus = null
                            scope.launch {
                                val res = VybeAiEngine.testApiKey(keyInput)
                                testing = false
                                testStatus = res.fold(
                                    onSuccess = { true to it },
                                    onFailure = { false to (it.message ?: "Verification failed.") }
                                )
                            }
                        },
                        enabled = keyInput.isNotBlank() && !testing
                    ) {
                        if (testing) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Test Key")
                    }
                    if (keyInput.isNotBlank()) {
                        TextButton(onClick = {
                            keyInput = ""
                            testStatus = null
                            appSettings.setGeminiLyricsApiKey("")
                            appSettings.setGeminiLyricsEnabled(false)
                            appSettings.setGeminiLyricsAutoConvert(false)
                            VybeAiEngine.clearError()
                        }) {
                            Text("Clear")
                        }
                    }
                }
                testStatus?.let { (ok, msg) ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                if (onOpenFullSettings != null) {
                    TextButton(
                        onClick = onOpenFullSettings,
                        modifier = Modifier.align(Alignment.Start)
                    ) {
                        Text("Open Full AI Settings")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = keyInput.trim()
                    appSettings.setGeminiLyricsApiKey(trimmed)
                    if (trimmed.isNotEmpty()) {
                        appSettings.setGeminiLyricsEnabled(true)
                        Toast.makeText(context, "Gemini API key saved on device", Toast.LENGTH_SHORT).show()
                    } else {
                        appSettings.setGeminiLyricsEnabled(false)
                    }
                    VybeAiEngine.clearError()
                    onDismiss()
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun VybeAiMoodDjDialog(
    onDismiss: () -> Unit,
    onOpenApiKeyDialog: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appSettings = remember(context) { AppSettings.getInstance(context) }
    val apiKey by appSettings.geminiLyricsApiKey.collectAsState()

    var moodPrompt by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vybe_ai_mood_dj_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.vybe_ai_mood_dj_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = moodPrompt,
                    onValueChange = { moodPrompt = it },
                    label = { Text("Describe your vibe") },
                    placeholder = { Text("e.g., Late night Punjabi drive") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (apiKey.isBlank()) {
                            onOpenApiKeyDialog()
                            return@Button
                        }
                        loading = true
                        errorText = null
                        scope.launch {
                            val res = VybeAiEngine.suggestTracksForMood(moodPrompt, apiKey)
                            loading = false
                            res.onSuccess { suggestions = it }
                                .onFailure { errorText = it.message ?: "Failed to generate suggestions." }
                        }
                    },
                    enabled = !loading && moodPrompt.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Curating tracks…")
                    } else {
                        Text(if (apiKey.isBlank()) "Add Gemini API Key" else "Suggest Tracks")
                    }
                }
                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                suggestions.forEach { track ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("VYBE Track", track))
                                Toast.makeText(context, "Copied! Paste in VYBE Search", Toast.LENGTH_SHORT).show()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = track,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = MaterialSymbolIcon("content_copy"),
                                contentDescription = "Copy track name",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun VybeAiSmartEqDialog(
    onDismiss: () -> Unit,
    onOpenApiKeyDialog: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appSettings = remember(context) { AppSettings.getInstance(context) }
    val apiKey by appSettings.geminiLyricsApiKey.collectAsState()

    var setupInput by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var advice by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vybe_ai_smart_eq_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.vybe_ai_smart_eq_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = setupInput,
                    onValueChange = { setupInput = it },
                    label = { Text("Genre & headphones") },
                    placeholder = { Text("e.g., Punjabi bass on AirPods Pro") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (apiKey.isBlank()) {
                            onOpenApiKeyDialog()
                            return@Button
                        }
                        loading = true
                        errorText = null
                        scope.launch {
                            val res = VybeAiEngine.fetchSmartEqAdvice(setupInput, apiKey)
                            loading = false
                            res.onSuccess { advice = it }
                                .onFailure { errorText = it.message ?: "Failed to generate EQ advice." }
                        }
                    },
                    enabled = !loading && setupInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Calculating EQ curve…")
                    } else {
                        Text(if (apiKey.isBlank()) "Add Gemini API Key" else "Get 10-Band EQ Guide")
                    }
                }
                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (!advice.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = advice.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun VybeAiListeningRecapDialog(
    onDismiss: () -> Unit,
    onOpenApiKeyDialog: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appSettings = remember(context) { AppSettings.getInstance(context) }
    val apiKey by appSettings.geminiLyricsApiKey.collectAsState()
    val songsPlayed by appSettings.songsPlayed.collectAsState()
    val listeningMinutes = (appSettings.listeningTime.collectAsState().value / 60_000L).coerceAtLeast(0L)

    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var summary by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vybe_ai_listening_recap_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.vybe_ai_listening_recap_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "On-device totals: $songsPlayed plays • $listeningMinutes min",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Button(
                    onClick = {
                        if (apiKey.isBlank()) {
                            onOpenApiKeyDialog()
                            return@Button
                        }
                        loading = true
                        errorText = null
                        scope.launch {
                            val res = VybeAiEngine.fetchListeningInsight(
                                totalSongsPlayed = songsPlayed,
                                totalMinutes = listeningMinutes,
                                topArtists = emptyList(),
                                topTracks = emptyList(),
                                apiKey = apiKey
                            )
                            loading = false
                            res.onSuccess { summary = it }
                                .onFailure { errorText = it.message ?: "Failed to generate recap." }
                        }
                    },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Summarizing taste…")
                    } else {
                        Text(if (apiKey.isBlank()) "Add Gemini API Key" else "Generate Listening Insight")
                    }
                }
                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (!summary.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = summary.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
