/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.presentation.model

import androidx.annotation.StringRes
import chromahub.rhythm.app.R
import chromahub.rhythm.app.features.streaming.domain.model.StreamingServiceId

data class StreamingServiceOption(
    val id: String,
    @param:StringRes val nameRes: Int,
    @param:StringRes val descriptionRes: Int
)

object StreamingServiceOptions {
    const val SUBSONIC = StreamingServiceId.SUBSONIC
    const val JELLYFIN = StreamingServiceId.JELLYFIN
    const val YOUTUBE_MUSIC = StreamingServiceId.YOUTUBE_MUSIC
    const val JIOSAAVN = StreamingServiceId.JIOSAAVN
    val defaults: List<StreamingServiceOption> = listOf(
        StreamingServiceOption(
            id = YOUTUBE_MUSIC,
            nameRes = R.string.streaming_service_youtube_music,
            descriptionRes = R.string.streaming_service_youtube_music_desc
        ),
        StreamingServiceOption(
            id = JIOSAAVN,
            nameRes = R.string.streaming_service_jiosaavn,
            descriptionRes = R.string.streaming_service_jiosaavn_desc
        ),
        StreamingServiceOption(
            id = SUBSONIC,
            nameRes = R.string.streaming_service_subsonic,
            descriptionRes = R.string.streaming_service_subsonic_desc
        ),
        StreamingServiceOption(
            id = JELLYFIN,
            nameRes = R.string.streaming_service_jellyfin,
            descriptionRes = R.string.streaming_service_jellyfin_desc
        ),
    )
}
