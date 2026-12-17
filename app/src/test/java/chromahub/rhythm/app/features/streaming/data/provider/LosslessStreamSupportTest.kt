package chromahub.rhythm.app.features.streaming.data.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LosslessStreamSupportTest {

    @Test
    fun `parses genuine 24-bit 96kHz FLAC STREAMINFO header and duration`() {
        val header = buildFlacHeader(
            sampleRateHz = 96_000,
            channels = 2,
            bitsPerSample = 24,
            totalSamples = 96_000L * 200L
        )

        val info = FlacStreamInfo.parse(header)

        assertNotNull(info)
        assertEquals(96_000, info!!.sampleRateHz)
        assertEquals(2, info.channels)
        assertEquals(24, info.bitsPerSample)
        assertEquals(200.0, info.durationSeconds, 0.01)
        assertTrue(info.matchesDuration(200_000L))
        assertFalse(info.matchesDuration(60_000L))

        val bitrate = info.estimateBitrateBps(contentLengthBytes = 75_000_000L)
        assertEquals(3_000_000, bitrate)
    }

    @Test
    fun `detectContainer rejects HTML payloads and non-lossless when requireLossless is true`() {
        val html = "<!doctype html><html>Redirecting</html>".toByteArray(Charsets.UTF_8)
        assertNull(LosslessMediaProbe.detectContainer(html, "audio/flac", requireLossless = true))

        val aacHeader = byteArrayOf(0x00, 0x00, 0x00, 0x20) + "ftypM4A ".toByteArray(Charsets.US_ASCII)
        assertNull(LosslessMediaProbe.detectContainer(aacHeader, "audio/mp4", requireLossless = true))
        val lossy = LosslessMediaProbe.detectContainer(aacHeader, "audio/mp4", requireLossless = false)
        assertNotNull(lossy)
        assertFalse(lossy!!.isLossless)
        assertEquals("AAC", lossy.codec)
    }

    @Test
    fun `circuit breaker opens after repeated failures and recovers after cooldown`() {
        var now = 1_000_000L
        val breaker = ProviderCircuitBreaker(clock = { now })

        assertFalse(breaker.isOpen("host-a"))
        breaker.recordFailure("host-a")
        assertFalse(breaker.isOpen("host-a"))

        breaker.recordFailure("host-a")
        assertTrue(breaker.isOpen("host-a"))

        now += 95_000L
        assertFalse(breaker.isOpen("host-a"))
    }

    @Test
    fun `track matcher prefers original version over slowed remix and supports unicode`() {
        val original = LosslessTrackMatcher.Candidate("Kesariya", "Pritam, Arijit Singh", 268)
        val slowed = LosslessTrackMatcher.Candidate("Kesariya (Slowed + Reverb)", "Pritam", 290)

        val originalScore = LosslessTrackMatcher.score(original, "Kesariya", "Arijit Singh", 268_000L)
        val slowedScore = LosslessTrackMatcher.score(slowed, "Kesariya", "Arijit Singh", 268_000L)

        assertTrue(originalScore >= LosslessTrackMatcher.MIN_ACCEPT_SCORE)
        assertTrue(originalScore > slowedScore + 40)
    }

    @Test
    fun `track matcher rejects unrelated artist even when title and duration match identically`() {
        val wrongArtist = LosslessTrackMatcher.Candidate("Love Again", "Brandy & Daniel Caesar", 258)
        val coverVersion = LosslessTrackMatcher.Candidate("Love Again (Cover)", "Dua Lipa", 258)
        val rightArtist = LosslessTrackMatcher.Candidate("Love Again", "Dua Lipa", 258)

        val wrongScore = LosslessTrackMatcher.score(wrongArtist, "Love Again", "Dua Lipa", 258_000L)
        val coverScore = LosslessTrackMatcher.score(coverVersion, "Love Again", "Dua Lipa", 258_000L)
        val rightScore = LosslessTrackMatcher.score(rightArtist, "Love Again", "Dua Lipa", 258_000L)

        assertTrue(wrongScore < LosslessTrackMatcher.MIN_ACCEPT_SCORE)
        assertTrue(coverScore < LosslessTrackMatcher.MIN_ACCEPT_SCORE)
        assertTrue(rightScore >= LosslessTrackMatcher.MIN_ACCEPT_SCORE)
    }

    @Test
    fun `track matcher ignores Song type label and refuses blind cross-provider substitution`() {
        assertFalse(LosslessTrackMatcher.isMeaningfulArtist("Song"))
        assertFalse(LosslessTrackMatcher.isMeaningfulArtist("Video"))
        assertTrue(LosslessTrackMatcher.isMeaningfulArtist("Dua Lipa"))

        assertEquals("Love Again", LosslessTrackMatcher.buildQuery("Love Again", "Song"))

        val wrongArtistNoDuration = LosslessTrackMatcher.Candidate("Love Again", "Some Other Singer", 284)
        val blindScore = LosslessTrackMatcher.score(wrongArtistNoDuration, "Love Again", "Song", 0L)
        assertEquals(Int.MIN_VALUE, blindScore)

        val matchedWithRealArtist = LosslessTrackMatcher.Candidate("Love Again", "Dua Lipa", 258)
        val goodScore = LosslessTrackMatcher.score(matchedWithRealArtist, "Love Again", "Dua Lipa", 258_000L)
        assertTrue(goodScore >= LosslessTrackMatcher.MIN_ACCEPT_SCORE)
    }

    companion object {
        fun buildFlacHeader(
            sampleRateHz: Int,
            channels: Int,
            bitsPerSample: Int,
            totalSamples: Long
        ): ByteArray {
            val out = ByteArray(64)
            "fLaC".toByteArray(Charsets.US_ASCII).copyInto(out, 0)
            // STREAMINFO metadata header: last=1, type=0, length=34
            out[4] = 0x80.toByte()
            out[5] = 0x00
            out[6] = 0x00
            out[7] = 34
            val chBits = (channels - 1) and 0x07
            val bpsBits = (bitsPerSample - 1) and 0x1F
            out[18] = ((sampleRateHz ushr 12) and 0xFF).toByte()
            out[19] = ((sampleRateHz ushr 4) and 0xFF).toByte()
            out[20] = (((sampleRateHz and 0x0F) shl 4) or (chBits shl 1) or ((bpsBits ushr 4) and 0x01)).toByte()
            out[21] = (((bpsBits and 0x0F) shl 4) or ((totalSamples ushr 32).toInt() and 0x0F)).toByte()
            out[22] = ((totalSamples ushr 24) and 0xFF).toByte()
            out[23] = ((totalSamples ushr 16) and 0xFF).toByte()
            out[24] = ((totalSamples ushr 8) and 0xFF).toByte()
            out[25] = (totalSamples and 0xFF).toByte()
            return out
        }
    }
}
