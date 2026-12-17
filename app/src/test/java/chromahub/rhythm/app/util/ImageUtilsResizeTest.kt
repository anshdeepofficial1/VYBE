/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageUtilsResizeTest {

    @Test
    fun resize_preservesValidYouTubeThumbnailsWithoutForcingMaxRes404() {
        assertEquals(
            "https://i.ytimg.com/vi/abc123XYZ/hqdefault.jpg",
            "https://i.ytimg.com/vi/abc123XYZ/hqdefault.jpg".resize(600, 600)
        )
        assertEquals(
            "https://i.ytimg.com/vi_webp/abc123XYZ/sddefault.webp",
            "https://i.ytimg.com/vi_webp/abc123XYZ/sddefault.webp?sqp=1".resize(600, 600)
        )
        // Tiny default thumbnails still upgrade to guaranteed hqdefault
        assertEquals(
            "https://i.ytimg.com/vi/abc123XYZ/hqdefault.jpg",
            "https://i.ytimg.com/vi/abc123XYZ/default.jpg".resize(600, 600)
        )
    }

    @Test
    fun resize_normalizesGoogleUserContentAndJioSaavnArtwork() {
        assertEquals(
            "https://lh3.googleusercontent.com/cover123=w600-h600-p-l90-rj",
            "https://lh3.googleusercontent.com/cover123=w60-h60-l90-rj".resize()
        )
        assertEquals(
            "https://c.saavncdn.com/123/song-500x500.jpg",
            "https://c.saavncdn.com/123/song-150x150.jpg".resize()
        )
        assertNull((null as String?).resize())
    }
}
