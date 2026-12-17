/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.components.dialogs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix as ComposeColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private enum class CoverStudioTab(val title: String) {
    PHOTO("Photo"),
    ICONS("VYBE Icons"),
    SUGGESTIONS("Suggestions")
}

private enum class PhotoCoverEffect(val label: String) {
    ORIGINAL("Original"),
    WARM_GLOW("Warm"),
    NOIR("Noir"),
    CYBER_CYAN("Cyber"),
    EMERALD("Emerald"),
    SUNSET("Sunset"),
    VIGNETTE("Vignette");

    fun colorMatrixValues(): FloatArray? = when (this) {
        ORIGINAL, VIGNETTE -> null
        WARM_GLOW -> floatArrayOf(
            1.16f, 0.04f, 0f, 0f, 10f,
            0f, 1.05f, 0f, 0f, 4f,
            0f, 0f, 0.88f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f
        )
        NOIR -> floatArrayOf(
            0.33f, 0.59f, 0.11f, 0f, -10f,
            0.33f, 0.59f, 0.11f, 0f, -10f,
            0.33f, 0.59f, 0.11f, 0f, -10f,
            0f, 0f, 0f, 1f, 0f
        )
        CYBER_CYAN -> floatArrayOf(
            0.74f, 0.10f, 0.16f, 0f, -10f,
            0.05f, 1.12f, 0.18f, 0f, 12f,
            0.12f, 0.18f, 1.24f, 0f, 22f,
            0f, 0f, 0f, 1f, 0f
        )
        EMERALD -> floatArrayOf(
            0.72f, 0.12f, 0.05f, 0f, -12f,
            0.10f, 1.22f, 0.12f, 0f, 14f,
            0.06f, 0.12f, 0.85f, 0f, -4f,
            0f, 0f, 0f, 1f, 0f
        )
        SUNSET -> floatArrayOf(
            1.25f, 0.12f, 0f, 0f, 18f,
            0.06f, 0.94f, 0f, 0f, 4f,
            0.18f, 0f, 1.05f, 0f, 16f,
            0f, 0f, 0f, 1f, 0f
        )
    }
}

private data class VybePlaylistIconItem(
    val id: String,
    val label: String,
    @DrawableRes val drawableRes: Int
)

private data class CoverPalettePreset(
    val id: String,
    val name: String,
    val startColor: Color,
    val endColor: Color,
    val iconTint: Color
)

private data class CoverSuggestionItem(
    val id: String,
    val title: String,
    val subtitle: String,
    @DrawableRes val iconRes: Int,
    val palette: CoverPalettePreset,
    val isMosaic: Boolean = false
)

private val VYBE_PLAYLIST_ICONS = listOf(
    VybePlaylistIconItem("genre_default", "Mix", R.drawable.vybe_pl_genre_default),
    VybePlaylistIconItem("acoustic", "Acoustic", R.drawable.vybe_pl_acoustic_guitar),
    VybePlaylistIconItem("metal", "Metal", R.drawable.vybe_pl_metal_guitar),
    VybePlaylistIconItem("rock", "Rock", R.drawable.vybe_pl_rock),
    VybePlaylistIconItem("pop_mic", "Vocals", R.drawable.vybe_pl_pop_mic),
    VybePlaylistIconItem("rapper", "Hip-Hop", R.drawable.vybe_pl_rapper),
    VybePlaylistIconItem("electronic", "Synth", R.drawable.vybe_pl_electronic_sound),
    VybePlaylistIconItem("piano", "Piano", R.drawable.vybe_pl_clasic_piano),
    VybePlaylistIconItem("drum", "Drums", R.drawable.vybe_pl_drum),
    VybePlaylistIconItem("punk", "Punk", R.drawable.vybe_pl_punk),
    VybePlaylistIconItem("bongos", "Percussion", R.drawable.vybe_pl_bongos),
    VybePlaylistIconItem("conga", "Conga", R.drawable.vybe_pl_conga),
    VybePlaylistIconItem("banjo", "Folk", R.drawable.vybe_pl_banjo),
    VybePlaylistIconItem("harmonica", "Blues", R.drawable.vybe_pl_harmonica),
    VybePlaylistIconItem("accordion", "Accordion", R.drawable.vybe_pl_accordion),
    VybePlaylistIconItem("maracas", "Latin", R.drawable.vybe_pl_maracas)
)

private val COVER_PALETTES = listOf(
    CoverPalettePreset("indigo", "Midnight", Color(0xFF1F2A56), Color(0xFF0C1024), Color(0xFFE0E7FF)),
    CoverPalettePreset("crimson", "Velvet", Color(0xFF6B142C), Color(0xFF1E0812), Color(0xFFFFD6DF)),
    CoverPalettePreset("emerald", "Doom Green", Color(0xFF115E3C), Color(0xFF071F16), Color(0xFFC8FFE0)),
    CoverPalettePreset("amber", "Sunset", Color(0xFF9C4212), Color(0xFF280F06), Color(0xFFFFE4BA)),
    CoverPalettePreset("violet", "Royal", Color(0xFF4C1D95), Color(0xFF160B33), Color(0xFFEDE9FE)),
    CoverPalettePreset("teal", "Pandora", Color(0xFF0D6B78), Color(0xFF051C29), Color(0xFFB5FAFF)),
    CoverPalettePreset("rose", "Rosewood", Color(0xFF88294F), Color(0xFF220D1A), Color(0xFFFFDCEB)),
    CoverPalettePreset("obsidian", "Graphite", Color(0xFF333945), Color(0xFF101318), Color(0xFFF3F4F6)),
    CoverPalettePreset("cobalt", "Cobalt", Color(0xFF1A4FB3), Color(0xFF09183B), Color(0xFFDCEBFF)),
    CoverPalettePreset("gold", "Brass", Color(0xFF856213), Color(0xFF211704), Color(0xFFFFF1C2))
)

@Composable
fun CustomizePlaylistImageDialog(
    playlistName: String,
    currentArtworkUri: String? = null,
    songArtworkUris: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onSelectImage: () -> Unit,
    onResetImage: () -> Unit,
    onSaveGeneratedCoverUri: ((Uri) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember {
        mutableStateOf(
            if (!currentArtworkUri.isNullOrBlank()) CoverStudioTab.PHOTO else CoverStudioTab.ICONS
        )
    }

    var selectedPhotoUri by remember(currentArtworkUri) { mutableStateOf(currentArtworkUri) }
    var photoZoom by remember { mutableFloatStateOf(1f) }
    var photoPanXFraction by remember { mutableFloatStateOf(0f) }
    var photoPanYFraction by remember { mutableFloatStateOf(0f) }
    var photoOpacity by remember { mutableFloatStateOf(1f) }
    var photoEffect by remember { mutableStateOf(PhotoCoverEffect.ORIGINAL) }
    var photoBackdropPalette by remember { mutableStateOf(COVER_PALETTES[7]) }
    var previewBoxSize by remember { mutableStateOf(IntSize.Zero) }

    var selectedIconIndex by remember { mutableIntStateOf(0) }
    var selectedPaletteIndex by remember { mutableIntStateOf(0) }
    var iconZoom by remember { mutableFloatStateOf(0.54f) }
    var iconOpacity by remember { mutableFloatStateOf(0.95f) }

    var isSaving by remember { mutableStateOf(false) }

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedPhotoUri = uri.toString()
            photoZoom = 1f
            photoPanXFraction = 0f
            photoPanYFraction = 0f
            photoOpacity = 1f
            selectedTab = CoverStudioTab.PHOTO
        }
    }

    val smartSuggestions = remember(playlistName, songArtworkUris) {
        buildSmartSuggestions(playlistName, hasMosaicSources = songArtworkUris.distinct().size >= 2)
    }

    fun applyCoverUri(generated: Uri?) {
        if (generated == null) return
        if (onSaveGeneratedCoverUri != null) {
            onSaveGeneratedCoverUri(generated)
        } else {
            onSelectImage()
        }
        onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .heightIn(max = 700.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.customizeplaylistimage_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = playlistName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        enabled = !isSaving,
                        onClick = {
                            onResetImage()
                            onDismiss()
                        }
                    ) {
                        Icon(
                            imageVector = MaterialSymbolIcon("refresh"),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reset")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                PrimaryTabRow(
                    selectedTabIndex = selectedTab.ordinal,
                    containerColor = Color.Transparent
                ) {
                    CoverStudioTab.entries.forEach { tab ->
                        Tab(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            text = {
                                Text(
                                    text = tab.title,
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (selectedTab) {
                        CoverStudioTab.PHOTO -> {
                            val colorMatrixValues = photoEffect.colorMatrixValues()
                            val composeColorFilter = colorMatrixValues?.let {
                                ColorFilter.colorMatrix(ComposeColorMatrix(it))
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                photoBackdropPalette.startColor,
                                                photoBackdropPalette.endColor
                                            )
                                        )
                                    )
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                        RoundedCornerShape(24.dp)
                                    )
                                    .onSizeChanged { previewBoxSize = it }
                                    .pointerInput(selectedPhotoUri) {
                                        if (selectedPhotoUri != null) {
                                            detectTransformGestures { _, pan, zoom, _ ->
                                                val newZoom = (photoZoom * zoom).coerceIn(0.5f, 3.0f)
                                                photoZoom = newZoom
                                                val w = previewBoxSize.width.coerceAtLeast(1).toFloat()
                                                val h = previewBoxSize.height.coerceAtLeast(1).toFloat()
                                                photoPanXFraction = (photoPanXFraction + pan.x / w).coerceIn(-0.9f, 0.9f)
                                                photoPanYFraction = (photoPanYFraction + pan.y / h).coerceIn(-0.9f, 0.9f)
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (!selectedPhotoUri.isNullOrBlank()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(selectedPhotoUri)
                                            .allowHardware(false)
                                            .build(),
                                        contentDescription = playlistName,
                                        contentScale = ContentScale.Crop,
                                        colorFilter = composeColorFilter,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .alpha(photoOpacity)
                                            .graphicsLayer {
                                                scaleX = photoZoom
                                                scaleY = photoZoom
                                                translationX = photoPanXFraction * size.width
                                                translationY = photoPanYFraction * size.height
                                            }
                                    )
                                    if (photoEffect == PhotoCoverEffect.VIGNETTE) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    Brush.radialGradient(
                                                        colors = listOf(
                                                            Color.Transparent,
                                                            Color.Black.copy(alpha = 0.65f)
                                                        )
                                                    )
                                                )
                                        )
                                    }
                                } else {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier
                                            .clickable {
                                                if (onSaveGeneratedCoverUri != null) {
                                                    pickPhotoLauncher.launch(
                                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                    )
                                                } else {
                                                    onSelectImage()
                                                    onDismiss()
                                                }
                                            }
                                            .padding(16.dp)
                                    ) {
                                        Icon(
                                            imageVector = MaterialSymbolIcon("photo_library"),
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.85f),
                                            modifier = Modifier.size(44.dp)
                                        )
                                        Text(
                                            text = "Tap to choose a cover photo",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White.copy(alpha = 0.9f),
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "Pinch, zoom, fade & add effects",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.65f)
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        if (onSaveGeneratedCoverUri != null) {
                                            pickPhotoLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        } else {
                                            onSelectImage()
                                            onDismiss()
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = MaterialSymbolIcon("photo_library"),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (selectedPhotoUri == null) "Choose Photo" else "Change Photo")
                                }

                                if (selectedPhotoUri != null) {
                                    FilledTonalIconButton(
                                        onClick = {
                                            photoZoom = 1f
                                            photoPanXFraction = 0f
                                            photoPanYFraction = 0f
                                            photoOpacity = 1f
                                            photoEffect = PhotoCoverEffect.ORIGINAL
                                        }
                                    ) {
                                        Icon(
                                            imageVector = MaterialSymbolIcon("center_focus_strong"),
                                            contentDescription = "Center Photo"
                                        )
                                    }
                                }
                            }

                            if (!selectedPhotoUri.isNullOrBlank()) {
                                Column {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = MaterialSymbolIcon("zoom_in"),
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Zoom", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                        }
                                        Text("${(photoZoom * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = MaterialSymbolIcon("zoom_out"),
                                            contentDescription = "Zoom out",
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clickable { photoZoom = (photoZoom - 0.15f).coerceIn(0.5f, 3.0f) }
                                        )
                                        Slider(
                                            value = photoZoom,
                                            onValueChange = { photoZoom = it },
                                            valueRange = 0.5f..3.0f,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(horizontal = 6.dp)
                                        )
                                        Icon(
                                            imageVector = MaterialSymbolIcon("zoom_in"),
                                            contentDescription = "Zoom in",
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clickable { photoZoom = (photoZoom + 0.15f).coerceIn(0.5f, 3.0f) }
                                        )
                                    }
                                }

                                Column {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = MaterialSymbolIcon("opacity"),
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Transparency / Blend", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                        }
                                        Text("${(photoOpacity * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Slider(
                                        value = photoOpacity,
                                        onValueChange = { photoOpacity = it },
                                        valueRange = 0.25f..1.0f
                                    )
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = MaterialSymbolIcon("tune"),
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Effects & Filter", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    }
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(PhotoCoverEffect.entries) { effect ->
                                            FilterChip(
                                                selected = photoEffect == effect,
                                                onClick = { photoEffect = effect },
                                                label = { Text(effect.label) }
                                            )
                                        }
                                    }
                                }

                                if (photoOpacity < 0.99f || photoZoom < 1f) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("Backdrop Color", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(COVER_PALETTES) { palette ->
                                                val selected = photoBackdropPalette.id == palette.id
                                                Box(
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .clip(CircleShape)
                                                        .background(Brush.linearGradient(listOf(palette.startColor, palette.endColor)))
                                                        .border(
                                                            width = if (selected) 2.5.dp else 1.dp,
                                                            color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.35f),
                                                            shape = CircleShape
                                                        )
                                                        .clickable { photoBackdropPalette = palette }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        CoverStudioTab.ICONS -> {
                            val chosenIcon = VYBE_PLAYLIST_ICONS[selectedIconIndex]
                            val chosenPalette = COVER_PALETTES[selectedPaletteIndex]

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 36.dp)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(chosenPalette.startColor, chosenPalette.endColor)
                                        )
                                    )
                                    .border(
                                        1.dp,
                                        chosenPalette.iconTint.copy(alpha = 0.25f),
                                        RoundedCornerShape(24.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize(0.72f)
                                        .clip(CircleShape)
                                        .background(chosenPalette.iconTint.copy(alpha = 0.08f))
                                )
                                Image(
                                    painter = painterResource(id = chosenIcon.drawableRes),
                                    contentDescription = chosenIcon.label,
                                    colorFilter = ColorFilter.tint(chosenPalette.iconTint),
                                    modifier = Modifier
                                        .fillMaxSize(iconZoom.coerceIn(0.35f, 0.85f))
                                        .alpha(iconOpacity)
                                )
                            }

                            Text(
                                text = "Background Theme",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(COVER_PALETTES.indices.toList()) { idx ->
                                    val palette = COVER_PALETTES[idx]
                                    val isSelected = idx == selectedPaletteIndex
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Brush.linearGradient(listOf(palette.startColor, palette.endColor)))
                                            .border(
                                                width = if (isSelected) 3.dp else 1.dp,
                                                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.35f),
                                                shape = CircleShape
                                            )
                                            .clickable { selectedPaletteIndex = idx },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSelected) {
                                            Icon(
                                                imageVector = MaterialSymbolIcon("check"),
                                                contentDescription = null,
                                                tint = palette.iconTint,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Text(
                                text = "VYBE Icons",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(4),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(178.dp)
                            ) {
                                items(VYBE_PLAYLIST_ICONS.indices.toList()) { idx ->
                                    val item = VYBE_PLAYLIST_ICONS[idx]
                                    val isSelected = idx == selectedIconIndex
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        },
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .border(
                                                width = if (isSelected) 2.dp else 0.dp,
                                                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                            .clickable { selectedIconIndex = idx }
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                                        ) {
                                            Image(
                                                painter = painterResource(id = item.drawableRes),
                                                contentDescription = item.label,
                                                colorFilter = ColorFilter.tint(
                                                    if (isSelected) {
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    }
                                                ),
                                                modifier = Modifier.size(26.dp)
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = item.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Icon Size", style = MaterialTheme.typography.labelMedium)
                                    Slider(
                                        value = iconZoom,
                                        onValueChange = { iconZoom = it },
                                        valueRange = 0.35f..0.78f
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Icon Opacity", style = MaterialTheme.typography.labelMedium)
                                    Slider(
                                        value = iconOpacity,
                                        onValueChange = { iconOpacity = it },
                                        valueRange = 0.35f..1.0f
                                    )
                                }
                            }
                        }

                        CoverStudioTab.SUGGESTIONS -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = MaterialSymbolIcon("auto_awesome", filled = true),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Custom Cover Ideas for \"$playlistName\"",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(340.dp)
                            ) {
                                items(smartSuggestions, key = { it.id }) { suggestion ->
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(18.dp))
                                            .clickable(enabled = !isSaving && onSaveGeneratedCoverUri != null) {
                                                isSaving = true
                                                scope.launch {
                                                    val uri = if (suggestion.isMosaic) {
                                                        renderMosaicPlaylistCover(context, songArtworkUris)
                                                    } else {
                                                        renderVybeIconPlaylistCover(
                                                            context = context,
                                                            drawableRes = suggestion.iconRes,
                                                            palette = suggestion.palette,
                                                            iconScale = 0.56f,
                                                            iconOpacity = 0.95f
                                                        )
                                                    }
                                                    isSaving = false
                                                    applyCoverUri(uri)
                                                }
                                            }
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1.1f)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(
                                                        Brush.linearGradient(
                                                            listOf(
                                                                suggestion.palette.startColor,
                                                                suggestion.palette.endColor
                                                            )
                                                        )
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (suggestion.isMosaic) {
                                                    Column(
                                                        modifier = Modifier.fillMaxSize().padding(6.dp),
                                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        val mosaicList = songArtworkUris.distinct().take(4)
                                                        for (row in 0..1) {
                                                            Row(
                                                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                            ) {
                                                                for (col in 0..1) {
                                                                    val artUrl = mosaicList.getOrNull(row * 2 + col)
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .weight(1f)
                                                                            .fillMaxSize()
                                                                            .clip(RoundedCornerShape(8.dp))
                                                                            .background(Color.White.copy(alpha = 0.14f))
                                                                    ) {
                                                                        if (artUrl != null) {
                                                                            AsyncImage(
                                                                                model = artUrl,
                                                                                contentDescription = null,
                                                                                contentScale = ContentScale.Crop,
                                                                                modifier = Modifier.fillMaxSize()
                                                                            )
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                } else {
                                                    Image(
                                                        painter = painterResource(id = suggestion.iconRes),
                                                        contentDescription = suggestion.title,
                                                        colorFilter = ColorFilter.tint(suggestion.palette.iconTint),
                                                        modifier = Modifier.fillMaxSize(0.55f)
                                                    )
                                                }
                                            }
                                            Column {
                                                Text(
                                                    text = suggestion.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = suggestion.subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSaving,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text(stringResource(R.string.dialog_cancel))
                    }

                    if (selectedTab != CoverStudioTab.SUGGESTIONS) {
                        val canApply = when (selectedTab) {
                            CoverStudioTab.PHOTO -> !selectedPhotoUri.isNullOrBlank() && onSaveGeneratedCoverUri != null
                            CoverStudioTab.ICONS -> onSaveGeneratedCoverUri != null
                            CoverStudioTab.SUGGESTIONS -> false
                        }
                        Button(
                            enabled = canApply && !isSaving,
                            onClick = {
                                isSaving = true
                                scope.launch {
                                    val resultUri = when (selectedTab) {
                                        CoverStudioTab.PHOTO -> {
                                            selectedPhotoUri?.let { uriStr ->
                                                renderPhotoPlaylistCover(
                                                    context = context,
                                                    sourceUri = uriStr,
                                                    zoom = photoZoom,
                                                    panXFraction = photoPanXFraction,
                                                    panYFraction = photoPanYFraction,
                                                    opacity = photoOpacity,
                                                    effect = photoEffect,
                                                    backdropPalette = photoBackdropPalette
                                                )
                                            }
                                        }
                                        CoverStudioTab.ICONS -> {
                                            val chosenIcon = VYBE_PLAYLIST_ICONS[selectedIconIndex]
                                            val chosenPalette = COVER_PALETTES[selectedPaletteIndex]
                                            renderVybeIconPlaylistCover(
                                                context = context,
                                                drawableRes = chosenIcon.drawableRes,
                                                palette = chosenPalette,
                                                iconScale = iconZoom,
                                                iconOpacity = iconOpacity
                                            )
                                        }
                                        CoverStudioTab.SUGGESTIONS -> null
                                    }
                                    isSaving = false
                                    applyCoverUri(resultUri)
                                }
                            },
                            modifier = Modifier
                                .weight(1.4f)
                                .height(48.dp)
                        ) {
                            if (isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("Apply Cover")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildSmartSuggestions(
    playlistName: String,
    hasMosaicSources: Boolean
): List<CoverSuggestionItem> {
    val q = playlistName.lowercase()
    val prioritized = mutableListOf<CoverSuggestionItem>()

    if (hasMosaicSources) {
        prioritized += CoverSuggestionItem(
            id = "mosaic",
            title = "Track Mosaic",
            subtitle = "4-tile album collage",
            iconRes = R.drawable.vybe_pl_genre_default,
            palette = COVER_PALETTES[7],
            isMosaic = true
        )
    }

    val matchedTheme = when {
        listOf("rock", "metal", "guitar", "punk").any { it in q } -> CoverSuggestionItem(
            "matched_rock", "Rock Anthem", "Matched by name", R.drawable.vybe_pl_metal_guitar, COVER_PALETTES[1]
        )
        listOf("chill", "lofi", "lo-fi", "sleep", "acoustic", "calm").any { it in q } -> CoverSuggestionItem(
            "matched_chill", "Acoustic Haze", "Matched by name", R.drawable.vybe_pl_acoustic_guitar, COVER_PALETTES[5]
        )
        listOf("rap", "hip", "punjabi", "phonk", "drill", "trap", "gym", "workout").any { it in q } -> CoverSuggestionItem(
            "matched_hiphop", "Heavy Beats", "Matched by name", R.drawable.vybe_pl_rapper, COVER_PALETTES[9]
        )
        listOf("party", "dance", "edm", "club", "dj", "synth").any { it in q } -> CoverSuggestionItem(
            "matched_edm", "Neon Pulse", "Matched by name", R.drawable.vybe_pl_electronic_sound, COVER_PALETTES[4]
        )
        listOf("piano", "classic", "focus", "study", "sad").any { it in q } -> CoverSuggestionItem(
            "matched_piano", "Midnight Keys", "Matched by name", R.drawable.vybe_pl_clasic_piano, COVER_PALETTES[0]
        )
        else -> null
    }
    if (matchedTheme != null) prioritized += matchedTheme

    val basePresets = listOf(
        CoverSuggestionItem("s_mix", "VYBE Signature", "Emerald Mix", R.drawable.vybe_pl_genre_default, COVER_PALETTES[2]),
        CoverSuggestionItem("s_mic", "Vocals & Pop", "Velvet Rose", R.drawable.vybe_pl_pop_mic, COVER_PALETTES[6]),
        CoverSuggestionItem("s_drum", "Rhythm Section", "Sunset Gold", R.drawable.vybe_pl_drum, COVER_PALETTES[3]),
        CoverSuggestionItem("s_synth", "Electronic Drift", "Pandora Teal", R.drawable.vybe_pl_electronic_sound, COVER_PALETTES[5]),
        CoverSuggestionItem("s_rock", "Electric Stage", "Royal Purple", R.drawable.vybe_pl_rock, COVER_PALETTES[4]),
        CoverSuggestionItem("s_punk", "Rebel Mode", "Obsidian Mono", R.drawable.vybe_pl_punk, COVER_PALETTES[7]),
        CoverSuggestionItem("s_conga", "Afro & Percussion", "Cobalt Deep", R.drawable.vybe_pl_conga, COVER_PALETTES[8])
    )
    prioritized += basePresets
    return prioritized.distinctBy { it.id }.take(8)
}

private const val COVER_OUT_SIZE = 600

private suspend fun loadSoftwareBitmap(context: Context, model: String): Bitmap? = withContext(Dispatchers.IO) {
    try {
        val loader = Coil.imageLoader(context)
        val request = ImageRequest.Builder(context)
            .data(model)
            .size(COVER_OUT_SIZE)
            .allowHardware(false)
            .build()
        val result = loader.execute(request)
        if (result is SuccessResult) {
            (result.drawable as? BitmapDrawable)?.bitmap
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }
}

private suspend fun renderPhotoPlaylistCover(
    context: Context,
    sourceUri: String,
    zoom: Float,
    panXFraction: Float,
    panYFraction: Float,
    opacity: Float,
    effect: PhotoCoverEffect,
    backdropPalette: CoverPalettePreset
): Uri? = withContext(Dispatchers.IO) {
    try {
        val srcBitmap = loadSoftwareBitmap(context, sourceUri) ?: return@withContext null
        val out = Bitmap.createBitmap(COVER_OUT_SIZE, COVER_OUT_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val size = COVER_OUT_SIZE.toFloat()

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size, size,
                backdropPalette.startColor.toArgb(),
                backdropPalette.endColor.toArgb(),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, size, size, bgPaint)

        val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (opacity.coerceIn(0.1f, 1f) * 255f).toInt()
            effect.colorMatrixValues()?.let {
                colorFilter = ColorMatrixColorFilter(ColorMatrix(it))
            }
        }
        canvas.save()
        canvas.translate(size / 2f + panXFraction * size, size / 2f + panYFraction * size)
        canvas.scale(zoom, zoom)
        val cropScale = maxOf(size / srcBitmap.width.coerceAtLeast(1), size / srcBitmap.height.coerceAtLeast(1))
        val drawW = srcBitmap.width * cropScale
        val drawH = srcBitmap.height * cropScale
        canvas.drawBitmap(srcBitmap, null, RectF(-drawW / 2f, -drawH / 2f, drawW / 2f, drawH / 2f), photoPaint)
        canvas.restore()

        if (effect == PhotoCoverEffect.VIGNETTE) {
            val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    size / 2f, size / 2f, size * 0.72f,
                    intArrayOf(android.graphics.Color.TRANSPARENT, android.graphics.Color.argb(175, 0, 0, 0)),
                    floatArrayOf(0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, size, size, vignettePaint)
        }

        saveBitmapToCachePng(context, out)
    } catch (_: Exception) {
        null
    }
}

private suspend fun renderVybeIconPlaylistCover(
    context: Context,
    @DrawableRes drawableRes: Int,
    palette: CoverPalettePreset,
    iconScale: Float,
    iconOpacity: Float
): Uri? = withContext(Dispatchers.IO) {
    try {
        val out = Bitmap.createBitmap(COVER_OUT_SIZE, COVER_OUT_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val size = COVER_OUT_SIZE.toFloat()

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size, size,
                palette.startColor.toArgb(),
                palette.endColor.toArgb(),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, size, size, bgPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.iconTint.copy(alpha = 0.08f).toArgb()
        }
        canvas.drawCircle(size / 2f, size / 2f, size * 0.36f, ringPaint)

        val drawable = ContextCompat.getDrawable(context, drawableRes)?.mutate()
        if (drawable != null) {
            val wrapped = DrawableCompat.wrap(drawable)
            DrawableCompat.setTint(wrapped, palette.iconTint.copy(alpha = iconOpacity).toArgb())
            val iconPx = (size * iconScale.coerceIn(0.35f, 0.85f)).toInt()
            val left = (COVER_OUT_SIZE - iconPx) / 2
            wrapped.setBounds(left, left, left + iconPx, left + iconPx)
            wrapped.draw(canvas)
        }

        saveBitmapToCachePng(context, out)
    } catch (_: Exception) {
        null
    }
}

private suspend fun renderMosaicPlaylistCover(
    context: Context,
    artworkUris: List<String>
): Uri? = withContext(Dispatchers.IO) {
    try {
        val urls = artworkUris.distinct().take(4)
        val bitmaps = urls.mapNotNull { loadSoftwareBitmap(context, it) }
        if (bitmaps.isEmpty()) return@withContext null

        val out = Bitmap.createBitmap(COVER_OUT_SIZE, COVER_OUT_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(android.graphics.Color.rgb(18, 20, 26))

        val half = COVER_OUT_SIZE / 2f
        val gap = 8f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        for (slot in 0 until 4) {
            val bmp = bitmaps[slot % bitmaps.size]
            val col = slot % 2
            val row = slot / 2
            val left = col * half + gap / 2f
            val top = row * half + gap / 2f
            val tileSize = half - gap
            val dst = RectF(left, top, left + tileSize, top + tileSize)
            canvas.save()
            val path = android.graphics.Path().apply { addRoundRect(dst, 24f, 24f, android.graphics.Path.Direction.CW) }
            canvas.clipPath(path)
            val s = maxOf(tileSize / bmp.width.coerceAtLeast(1), tileSize / bmp.height.coerceAtLeast(1))
            val w = bmp.width * s
            val h = bmp.height * s
            val cx = dst.centerX()
            val cy = dst.centerY()
            canvas.drawBitmap(bmp, null, RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f), paint)
            canvas.restore()
        }

        saveBitmapToCachePng(context, out)
    } catch (_: Exception) {
        null
    }
}

private fun saveBitmapToCachePng(context: Context, bitmap: Bitmap): Uri {
    val file = File(context.cacheDir, "vybe_pl_cover_${System.currentTimeMillis()}.png")
    FileOutputStream(file).use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 96, out)
    }
    return Uri.fromFile(file)
}
