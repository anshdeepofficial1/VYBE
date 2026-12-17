/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.domain.model

data class StreamingHomeSection(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val songs: List<StreamingSong> = emptyList(),
    val albums: List<StreamingAlbum> = emptyList(),
    val playlists: List<StreamingPlaylist> = emptyList(),
    val artists: List<StreamingArtist> = emptyList()
) {
    val isNotEmpty: Boolean
        get() = songs.isNotEmpty() || albums.isNotEmpty() || playlists.isNotEmpty() || artists.isNotEmpty()
}
