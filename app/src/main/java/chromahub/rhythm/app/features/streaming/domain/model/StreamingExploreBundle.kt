/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.domain.model

data class StreamingExploreBundle(
    val newReleases: List<StreamingAlbum> = emptyList(),
    val moodsAndGenres: List<String> = emptyList(),
    val charts: List<StreamingSong> = emptyList(),
    val podcasts: List<StreamingPlaylist> = emptyList()
)
