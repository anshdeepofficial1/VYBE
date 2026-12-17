/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.streaming.domain.model

object StreamingServiceId {
    const val SUBSONIC = "SUBSONIC"
    const val JELLYFIN = "JELLYFIN"
    const val YOUTUBE_MUSIC = "YOUTUBE_MUSIC"

    /** Public JioSaavn catalogue: no account, no server, 320 kbps where the song supports it. */
    const val JIOSAAVN = "JIOSAAVN"

    val all = listOf(
        SUBSONIC,
        JELLYFIN,
        YOUTUBE_MUSIC,
        JIOSAAVN
    )

    /** Services that work with no self-hosted server and no sign-in. */
    val publicCatalogues = listOf(YOUTUBE_MUSIC, JIOSAAVN)
}

object StreamingServiceRules {
    fun requiresServerUrl(serviceId: String): Boolean {
        return serviceId == StreamingServiceId.SUBSONIC || serviceId == StreamingServiceId.JELLYFIN
    }

    /**
     * YouTube Music uses its own Google WebView sign-in flow instead of server credentials.
     * JioSaavn needs neither a server nor an account.
     */
    fun requiresCredentials(serviceId: String): Boolean {
        return serviceId != StreamingServiceId.YOUTUBE_MUSIC &&
            serviceId != StreamingServiceId.JIOSAAVN
    }
}
