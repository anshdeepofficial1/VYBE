/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import chromahub.rhythm.app.infrastructure.network.VybeAiEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VybeAiEngineTest {

    @Test
    fun isNonLatinText_detectsForeignScriptsAndSkipsLatin() {
        assertTrue(VybeAiEngine.isNonLatinText("ਤੂੰ ਮੇਰੀ ਜ਼ਿੰਦਗੀ"))
        assertTrue(VybeAiEngine.isNonLatinText("तुम ही हो"))
        assertTrue(VybeAiEngine.isNonLatinText("君の声が聞こえる"))
        assertTrue(VybeAiEngine.isNonLatinText("사랑해요"))
        assertFalse(VybeAiEngine.isNonLatinText("Tu meri zindagi 123!"))
        assertFalse(VybeAiEngine.isNonLatinText("Hello world (feat. Artist)"))
    }

    @Test
    fun extractTextFromInteractionsResponse_supportsOutputsAndStepsFallback() {
        val outputsJson = """
            {
              "outputs": [
                {"index": 0, "text": "[\"Tu meri zindagi\"]"}
              ]
            }
        """.trimIndent()
        assertEquals("[\"Tu meri zindagi\"]", VybeAiEngine.extractTextFromInteractionsResponse(outputsJson))

        val stepsJson = """
            {
              "steps": [
                {"type": "thinking", "content": [{"type": "text", "text": "internal"}]},
                {"type": "model_output", "content": [{"type": "text", "text": "[\"Tum hi ho\"]"}]}
              ]
            }
        """.trimIndent()
        assertEquals("[\"Tum hi ho\"]", VybeAiEngine.extractTextFromInteractionsResponse(stepsJson))
        assertNull(VybeAiEngine.extractTextFromInteractionsResponse("{}"))
    }

    @Test
    fun parseJsonStringArray_stripsMarkdownFences() {
        val fenced = """
            ```json
            ["Tu meri zindagi", "Tum hi ho"]
            ```
        """.trimIndent()
        val parsed = VybeAiEngine.parseJsonStringArray(fenced)
        assertNotNull(parsed)
        assertEquals(listOf("Tu meri zindagi", "Tum hi ho"), parsed)
    }

    @Test
    fun applyLineMappingToLrc_preservesTimestampsMetadataAndLatinLines() {
        val lrc = """
            [ar:Test Artist]
            [offset:+500]
            [00:05.20]ਤੂੰ ਮੇਰੀ ਜ਼ਿੰਦਗੀ
            [00:10.00][00:40.00]तुम ही हो
            [00:15.00]English chorus stays exact
        """.trimIndent()
        val mapped = VybeAiEngine.applyLineMappingToLrc(
            lrc,
            mapOf(
                "ਤੂੰ ਮੇਰੀ ਜ਼ਿੰਦਗੀ" to "Tu meri zindagi",
                "तुम ही हो" to "Tum hi ho"
            )
        )
        assertTrue(mapped.contains("[ar:Test Artist]"))
        assertTrue(mapped.contains("[offset:+500]"))
        assertTrue(mapped.contains("[00:05.20]Tu meri zindagi"))
        assertTrue(mapped.contains("[00:10.00][00:40.00]Tum hi ho"))
        assertTrue(mapped.contains("[00:15.00]English chorus stays exact"))

        val dual = VybeAiEngine.applyLineMappingToLrc(
            "[00:05.20]ਤੂੰ ਮੇਰੀ ਜ਼ਿੰਦਗੀ",
            mapOf("ਤੂੰ ਮੇਰੀ ਜ਼ਿੰਦਗੀ" to "Tu meri zindagi"),
            dualLine = true
        )
        assertEquals("[00:05.20]ਤੂੰ ਮੇਰੀ ਜ਼ਿੰਦਗੀ\nTu meri zindagi", dual)
    }

    @Test
    fun applyLineMappingToWordByWordJson_keepsLineBoundsAndProducesLatinTokens() {
        val json = """
            [
              {
                "text": [
                  {"text": "ਤੂੰ", "part": false, "timestamp": 1000, "endtime": 1500},
                  {"text": "ਮੇਰੀ", "part": false, "timestamp": 1500, "endtime": 2200}
                ],
                "timestamp": 1000,
                "endtime": 2200
              }
            ]
        """.trimIndent()
        val updated = VybeAiEngine.applyLineMappingToWordByWordJson(
            json,
            mapOf("ਤੂੰ ਮੇਰੀ" to "Tu meri")
        )
        assertTrue(updated.contains("\"Tu\""))
        assertTrue(updated.contains("\"meri\""))
        assertTrue(updated.contains("\"timestamp\":1000"))
        assertTrue(updated.contains("\"endtime\":2200"))
    }

    @Test
    fun parseCuratedFeedPlan_parsesValidAndFencedJsonAndRejectsInvalid() {
        val valid = """
            ```json
            {
              "headline": "Late-Night Punjabi & Chill",
              "reason": "Matched to your top Punjabi and melodic listens.",
              "queries": ["punjabi chill late night", "karan aujla acoustic", "soft hindi indie"],
              "sectionOrder": ["Quick picks", "Albums for you"]
            }
            ```
        """.trimIndent()
        val parsed = VybeAiEngine.parseCuratedFeedPlan(valid, nowMs = 12345L)
        assertNotNull(parsed)
        assertEquals("Late-Night Punjabi & Chill", parsed?.headline)
        assertEquals(3, parsed?.queries?.size)
        assertEquals(listOf("Quick picks", "Albums for you"), parsed?.sectionOrder)
        assertEquals(12345L, parsed?.generatedAtMs)

        assertNull(VybeAiEngine.parseCuratedFeedPlan("{\"headline\":\"Empty Queries\",\"queries\":[]}"))
        assertNull(VybeAiEngine.parseCuratedFeedPlan("not json at all"))
    }
}
