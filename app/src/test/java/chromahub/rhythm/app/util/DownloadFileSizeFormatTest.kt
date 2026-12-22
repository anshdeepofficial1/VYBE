/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import chromahub.rhythm.app.shared.presentation.components.common.formatDownloadFileSize
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadFileSizeFormatTest {

    @Test
    fun formatDownloadFileSize_formatsBytesKilobytesMegabytesAndGigabytes() {
        assertEquals("", formatDownloadFileSize(0L))
        assertEquals("", formatDownloadFileSize(-128L))
        assertEquals("512 B", formatDownloadFileSize(512L))
        assertEquals("2 KB", formatDownloadFileSize(1536L))
        assertEquals("6.4 MB", formatDownloadFileSize(6_710_886L))
        assertEquals("1.50 GB", formatDownloadFileSize(1_610_612_736L))
    }
}
