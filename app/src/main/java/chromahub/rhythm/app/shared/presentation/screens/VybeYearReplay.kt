/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import chromahub.rhythm.app.shared.data.model.Artist
import chromahub.rhythm.app.shared.data.repository.PlaybackStatsRepository
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.shared.presentation.components.icons.RhythmIcons
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.util.M3ImageUtils
import coil.compose.AsyncImage

private const val YEAR_REPLAY_PAGE_COUNT = 9

@Composable
internal fun VybeYearReplayDialog(
    stats: PlaybackStatsRepository.PlaybackStatsSummary,
    artists: List<Artist>,
    onDismiss: () -> Unit,
    onShare: (Int) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { YEAR_REPLAY_PAGE_COUNT })
    val artworkByArtist = remember(artists) {
        artists.associateBy(
            keySelector = { normalizeReplayName(it.name) },
            valueTransform = { it.artworkUri }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 20.dp, bottom = 20.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    repeat(YEAR_REPLAY_PAGE_COUNT) { index ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    if (index <= pagerState.currentPage) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                )
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Surface(
                            modifier = Modifier.size(32.dp),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            Icon(
                                imageVector = RhythmIcons.MusicNote,
                                contentDescription = null,
                                modifier = Modifier.padding(7.dp)
                            )
                        }
                        Text("VYBE ${java.time.Year.now().value}", fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = { onShare(pagerState.currentPage) }) {
                        Icon(MaterialSymbolIcon("share", filled = true), contentDescription = "Share this card")
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(RhythmIcons.Close, contentDescription = "Close")
                    }
                }

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) { page ->
                    ReplayPage(
                        page = page,
                        stats = stats,
                        artworkByArtist = artworkByArtist,
                        onShare = { onShare(page) },
                        onDismiss = onDismiss
                    )
                }
            }
        }
    }
}

@Composable
private fun ReplayPage(
    page: Int,
    stats: PlaybackStatsRepository.PlaybackStatsSummary,
    artworkByArtist: Map<String, android.net.Uri?>,
    onShare: () -> Unit,
    onDismiss: () -> Unit
) {
    val topSong = stats.topSongs.firstOrNull()
    val topArtist = stats.topArtists.firstOrNull()
    val minutes = stats.totalDurationMs / 60_000L
    val topArtistArtwork = topArtist?.artist?.let { artworkByArtist[normalizeReplayName(it)] }
    val accent = MaterialTheme.colorScheme.primary

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        when (page) {
            0 -> ReplayIntroPage(stats, topSong?.albumArtUri)
            1 -> ReplayMinutesPage(minutes, stats)
            2 -> ReplayDiscoveryPage(stats)
            3 -> ReplayTopTrackPage(topSong)
            4 -> ReplayTopSongsPage(stats)
            5 -> ReplayTopArtistPage(topArtist, topArtistArtwork)
            6 -> ReplayTopArtistsPage(stats, artworkByArtist)
            7 -> ReplayPersonaPage(stats)
            else -> ReplaySummaryPage(stats, topArtistArtwork, onShare, onDismiss)
        }
    }
}

@Composable
private fun ReplayIntroPage(
    stats: PlaybackStatsRepository.PlaybackStatsSummary,
    artwork: String?
) {
    ReplayColumn(
        eyebrow = "Your year in sound",
        title = "The music that stayed with you"
    ) {
        ArtworkMoment(artwork, "Your top track")
        Text(
            text = "${stats.totalPlayCount} plays across ${stats.uniqueSongs} songs and ${stats.uniqueArtists} artists",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ReplayMinutesPage(
    minutes: Long,
    stats: PlaybackStatsRepository.PlaybackStatsSummary
) {
    ReplayColumn(
        eyebrow = "Listening time",
        title = "${minutes.coerceAtLeast(0)} minutes"
    ) {
        Text(
            text = "That is ${"%.1f".format(minutes / 60f)} hours of music in ${stats.totalSessions} listening sessions",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        StatPair("${stats.activeDays}", "active days", "${stats.longestStreakDays}", "day streak")
    }
}

@Composable
private fun ReplayDiscoveryPage(stats: PlaybackStatsRepository.PlaybackStatsSummary) {
    ReplayColumn(
        eyebrow = "Horizons explored",
        title = "Your library had no borders"
    ) {
        StatPanel(stats.uniqueSongs.toString(), "Different songs played")
        StatPanel(stats.uniqueArtists.toString(), "Distinct artists discovered")
    }
}

@Composable
private fun ReplayTopTrackPage(topSong: PlaybackStatsRepository.SongPlaybackSummary?) {
    ReplayColumn(
        eyebrow = "Top track",
        title = topSong?.title ?: "Your favourite is still taking shape"
    ) {
        ArtworkMoment(topSong?.albumArtUri, topSong?.title ?: "Top track")
        Text(
            text = listOfNotNull(topSong?.artist, topSong?.playCount?.let { "$it plays" }).joinToString("  •  "),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ReplayTopSongsPage(stats: PlaybackStatsRepository.PlaybackStatsSummary) {
    ReplayColumn(eyebrow = "Heavy rotation", title = "Your top songs") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            stats.topSongs.take(5).forEachIndexed { index, song ->
                ReplayRankedSong(index + 1, song)
            }
        }
    }
}

@Composable
private fun ReplayTopArtistPage(
    topArtist: PlaybackStatsRepository.ArtistPlaybackSummary?,
    artwork: android.net.Uri?
) {
    ReplayColumn(
        eyebrow = "Top artist",
        title = topArtist?.artist ?: "Still discovering"
    ) {
        M3ImageUtils.ArtistImage(
            imageUrl = artwork,
            artistName = topArtist?.artist.orEmpty(),
            modifier = Modifier
                .fillMaxWidth(0.72f)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(24.dp)),
            applyExpressiveShape = false
        )
        Text(
            text = topArtist?.let { "${it.playCount} plays  •  ${it.uniqueSongs} songs" }.orEmpty(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ReplayTopArtistsPage(
    stats: PlaybackStatsRepository.PlaybackStatsSummary,
    artworkByArtist: Map<String, android.net.Uri?>
) {
    ReplayColumn(eyebrow = "Creator circle", title = "Your top artists") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            stats.topArtists.take(5).forEachIndexed { index, artist ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("${index + 1}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    M3ImageUtils.ArtistImage(
                        imageUrl = artworkByArtist[normalizeReplayName(artist.artist)],
                        artistName = artist.artist,
                        modifier = Modifier.size(44.dp),
                        applyExpressiveShape = false
                    )
                    Column(Modifier.weight(1f)) {
                        Text(artist.artist, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${artist.uniqueSongs} songs in rotation", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplayPersonaPage(stats: PlaybackStatsRepository.PlaybackStatsSummary) {
    val exploration = (stats.uniqueSongs * 4).coerceIn(18, 96)
    val diversity = (stats.uniqueArtists * 6).coerceIn(14, 94)
    val loyalty = ((stats.topSongs.firstOrNull()?.playCount ?: 1) * 9).coerceIn(20, 92)
    val persona = when {
        loyalty >= 70 -> "Devoted superfan"
        exploration >= 70 -> "Curious explorer"
        diversity >= 70 -> "Genre traveller"
        else -> "Mood listener"
    }
    ReplayColumn(eyebrow = "Listening persona", title = persona) {
        Text(
            "A listening fingerprint built from the songs you returned to and the artists you explored",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        PersonaMeter("Exploration", exploration)
        PersonaMeter("Diversity", diversity)
        PersonaMeter("Loyalty", loyalty)
    }
}

@Composable
private fun ReplaySummaryPage(
    stats: PlaybackStatsRepository.PlaybackStatsSummary,
    artistArtwork: android.net.Uri?,
    onShare: () -> Unit,
    onDismiss: () -> Unit
) {
    ReplayColumn(eyebrow = "Your year in sound", title = "Keep the songs that made it yours") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtworkMoment(stats.topSongs.firstOrNull()?.albumArtUri, "Top track", Modifier.weight(1f))
            M3ImageUtils.ArtistImage(
                imageUrl = artistArtwork,
                artistName = stats.topArtists.firstOrNull()?.artist.orEmpty(),
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(1f),
                applyExpressiveShape = false
            )
        }
        Button(
            onClick = onShare,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            Icon(MaterialSymbolIcon("share", filled = true), contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Share your story")
        }
        Button(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        ) {
            Text("Back to VYBE")
        }
    }
}

@Composable
private fun ReplayColumn(
    eyebrow: String,
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(
                eyebrow,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium
            )
            Text(
                title,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        content()
    }
}

@Composable
private fun ArtworkMoment(
    artwork: String?,
    description: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 420.dp)
            .aspectRatio(1.25f),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        AsyncImage(
            model = artwork,
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun ReplayRankedSong(rank: Int, song: PlaybackStatsRepository.SongPlaybackSummary) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(rank.toString(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        M3ImageUtils.TrackImage(
            imageUrl = song.albumArtUri,
            trackName = song.title,
            modifier = Modifier.size(46.dp),
            shape = RoundedCornerShape(10.dp),
            applyExpressiveShape = false
        )
        Column(Modifier.weight(1f)) {
            Text(song.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("${song.playCount}×", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StatPanel(value: String, label: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, fontSize = 42.sp, lineHeight = 46.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StatPair(first: String, firstLabel: String, second: String, secondLabel: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f)) { StatPanel(first, firstLabel) }
        Box(Modifier.weight(1f)) { StatPanel(second, secondLabel) }
    }
}

@Composable
private fun PersonaMeter(label: String, value: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text("$value%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(value / 100f)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}

private fun normalizeReplayName(value: String): String = value
    .lowercase()
    .replace("&", "and")
    .replace(Regex("[^a-z0-9]+"), " ")
    .trim()
