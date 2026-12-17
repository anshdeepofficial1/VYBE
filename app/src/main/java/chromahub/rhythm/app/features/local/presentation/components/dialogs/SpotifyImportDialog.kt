/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.local.presentation.components.dialogs

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import chromahub.rhythm.app.features.local.presentation.viewmodel.MusicViewModel
import chromahub.rhythm.app.features.streaming.data.provider.YouTubeMusicClient
import chromahub.rhythm.app.features.streaming.presentation.viewmodel.StreamingMusicViewModel
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.shared.presentation.components.icons.RhythmIcons
import chromahub.rhythm.app.util.SpotifyPlaylistImporter
import kotlinx.coroutines.launch

@Composable
fun SpotifyImportDialog(
    onDismiss: () -> Unit,
    musicViewModel: MusicViewModel,
    streamingViewModel: StreamingMusicViewModel? = null,
    isStreamingMode: Boolean = false,
    onSuccess: (playlistName: String, trackCount: Int) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appSettings = remember { AppSettings.getInstance(context) }

    var urlInput by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var playlistDetails by remember { mutableStateOf<SpotifyPlaylistImporter.SpotifyPlaylistDetails?>(null) }

    var editableName by remember { mutableStateOf("") }
    var editableOwner by remember { mutableStateOf("") }
    var customCoverUri by remember { mutableStateOf<Uri?>(null) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            customCoverUri = uri
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = MaterialSymbolIcon("music_note", filled = true),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Import Spotify Playlist",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Paste a public Spotify playlist link or URI to import tracks into VYBE and customize its name, creator username, or cover art.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        playlistDetails = null
                        statusMessage = null
                    },
                    label = { Text("Spotify Playlist URL or URI") },
                    placeholder = { Text("https://open.spotify.com/playlist/...") },
                    singleLine = true,
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                if (isLoading) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = statusMessage ?: "Fetching Spotify tracks…",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                playlistDetails?.let { details ->
                    val effectiveArtModel: Any? = customCoverUri ?: details.artworkUrl
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable(enabled = !isLoading) {
                                        imagePickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (effectiveArtModel != null) {
                                    AsyncImage(
                                        model = effectiveArtModel,
                                        contentDescription = "Playlist cover",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(
                                        imageVector = RhythmIcons.Playlist,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .size(22.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = RhythmIcons.Edit,
                                            contentDescription = "Change cover image",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = editableName.ifBlank { details.name },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append("${details.tracks.size} tracks")
                                        val ownerDisplay = editableOwner.trim()
                                        if (ownerDisplay.isNotBlank()) {
                                            append(" • by $ownerDisplay")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TextButton(
                                    onClick = {
                                        if (customCoverUri != null) {
                                            customCoverUri = null
                                        } else {
                                            imagePickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        }
                                    },
                                    enabled = !isLoading
                                ) {
                                    Text(
                                        text = if (customCoverUri != null) "Reset image" else "Change image",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = editableName,
                        onValueChange = { editableName = it },
                        label = { Text("Playlist Name") },
                        singleLine = true,
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    OutlinedTextField(
                        value = editableOwner,
                        onValueChange = { editableOwner = it },
                        label = { Text("Creator / Username") },
                        placeholder = { Text("Optional username or credit") },
                        singleLine = true,
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }
        },
        confirmButton = {
            if (playlistDetails == null) {
                Button(
                    onClick = {
                        isLoading = true
                        statusMessage = "Connecting to Spotify…"
                        scope.launch {
                            val playlistId = SpotifyPlaylistImporter.resolvePlaylistIdFromInput(urlInput)
                            if (playlistId.isNullOrBlank()) {
                                isLoading = false
                                Toast.makeText(context, "Please enter a valid Spotify playlist link", Toast.LENGTH_SHORT).show()
                                return@launch
                            }

                            val result = SpotifyPlaylistImporter.fetchPlaylist(playlistId)
                            isLoading = false
                            result.onSuccess { details ->
                                if (details.tracks.isEmpty()) {
                                    Toast.makeText(context, "No tracks found in playlist", Toast.LENGTH_SHORT).show()
                                } else {
                                    playlistDetails = details
                                    editableName = details.name
                                    editableOwner = details.ownerName
                                    customCoverUri = null
                                }
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    "Failed to load Spotify playlist: ${err.message}",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isLoading && urlInput.isNotBlank()
                ) {
                    Text("Load Playlist")
                }
            } else {
                Button(
                    onClick = {
                        val details = playlistDetails ?: return@Button
                        val finalName = editableName.trim().ifBlank { details.name }
                        val finalOwner = editableOwner.trim()
                        val finalArtwork = customCoverUri?.toString() ?: details.artworkUrl
                        isLoading = true
                        statusMessage = "Matching and importing tracks…"
                        scope.launch {
                            val ytmClient = YouTubeMusicClient(context)
                            val resolved = SpotifyPlaylistImporter.resolveTracks(
                                spotifyTracks = details.tracks,
                                ytmClient = ytmClient,
                                onProgress = { cur, tot ->
                                    statusMessage = "Matching track $cur / $tot…"
                                }
                            )

                            if (isStreamingMode && streamingViewModel != null) {
                                streamingViewModel.importCustomPlaylist(
                                    name = finalName,
                                    ownerName = finalOwner,
                                    artworkUri = finalArtwork,
                                    tracks = resolved.streamingSongs
                                ) { created ->
                                    if (created != null) {
                                        finalArtwork?.let { appSettings.setCustomPlaylistArtwork(created.id, it) }
                                        if (finalOwner.isNotBlank()) {
                                            appSettings.setPlaylistOwner(created.id, finalOwner)
                                        }
                                    }
                                    isLoading = false
                                    Toast.makeText(
                                        context,
                                        "Successfully imported \"$finalName\" (${resolved.streamingSongs.size} tracks)",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    onSuccess(finalName, resolved.streamingSongs.size)
                                    onDismiss()
                                }
                            } else {
                                musicViewModel.createPlaylist(
                                    name = finalName,
                                    songs = resolved.songs,
                                    onCreated = { playlist ->
                                        finalArtwork?.let { appSettings.setCustomPlaylistArtwork(playlist.id, it) }
                                        if (finalOwner.isNotBlank()) {
                                            appSettings.setPlaylistOwner(playlist.id, finalOwner)
                                        }
                                    }
                                )
                                isLoading = false
                                Toast.makeText(
                                    context,
                                    "Successfully imported \"$finalName\" (${resolved.songs.size} tracks)",
                                    Toast.LENGTH_LONG
                                ).show()
                                onSuccess(finalName, resolved.songs.size)
                                onDismiss()
                            }
                        }
                    },
                    enabled = !isLoading
                ) {
                    Text("Import to Library")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isLoading
            ) {
                Text("Cancel")
            }
        }
    )
}
