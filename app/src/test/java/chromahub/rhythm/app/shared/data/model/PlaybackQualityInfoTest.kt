/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.data.model

import chromahub.rhythm.app.R
import chromahub.rhythm.app.util.AudioQualityDetector
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackQualityInfoTest {

    @Test
    fun unknownQualityNeverMapsToPrematureBadge() {
        assertEquals(0, PlaybackQualityInfo().iconResId)
        assertEquals(
            0,
            PlaybackQualityInfo.resolveIconRes(AudioQualityDetector.QualityType.UNKNOWN)
        )
        assertEquals(
            0,
            PlaybackQualityInfo.resolveIconRes(
                qualityType = AudioQualityDetector.QualityType.UNKNOWN,
                qualityLabel = "SQ",
                bitrateKbps = 128
            )
        )
    }

    @Test
    fun resolvedTiersMapToExpectedDrawables() {
        assertEquals(
            R.drawable.ic_high_res,
            PlaybackQualityInfo.resolveIconRes(AudioQualityDetector.QualityType.HI_RES_LOSSLESS)
        )
        assertEquals(
            R.drawable.ic_hd,
            PlaybackQualityInfo.resolveIconRes(AudioQualityDetector.QualityType.CD_QUALITY_LOSSLESS)
        )
        assertEquals(
            R.drawable.ic_lq,
            PlaybackQualityInfo.resolveIconRes(
                AudioQualityDetector.QualityType.LOSSY_COMPRESSED,
                bitrateKbps = 96
            )
        )
        assertEquals(
            R.drawable.ic_sq,
            PlaybackQualityInfo.resolveIconRes(
                AudioQualityDetector.QualityType.LOSSY_COMPRESSED,
                bitrateKbps = 138
            )
        )
        assertEquals(
            R.drawable.ic_hq,
            PlaybackQualityInfo.resolveIconRes(
                AudioQualityDetector.QualityType.LOSSY_COMPRESSED,
                bitrateKbps = 320
            )
        )
    }
}
