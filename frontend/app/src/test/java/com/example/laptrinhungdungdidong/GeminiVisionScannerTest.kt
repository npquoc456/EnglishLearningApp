package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.utils.GeminiVisionScanner
import com.example.laptrinhungdungdidong.utils.ScanMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiVisionScannerTest {

    @Test
    fun parseGeminiJson_parsesMarkdownWrappedArray() {
        val raw = """
            ```json
            [
              {
                "term": "coffee mug",
                "definition": "cốc cà phê",
                "phonetic": "/ˈkɒf.i mʌɡ/",
                "wordType": "noun"
              },
              {
                "term": "laptop",
                "definition": "máy tính xách tay",
                "phonetic": "/ˈlæp.tɒp/",
                "wordType": "noun"
              }
            ]
            ```
        """.trimIndent()

        val result = GeminiVisionScanner.parseGeminiJson(raw, ScanMode.OBJECT)
        assertEquals(2, result.size)
        assertEquals("coffee mug", result[0].term)
        assertEquals("cốc cà phê", result[0].definition)
        assertEquals("/ˈkɒf.i mʌɡ/", result[0].phonetic)
        assertEquals("noun", result[0].wordType)
        assertEquals("GEMINI", result[0].source)
    }

    @Test
    fun parseGeminiJson_parsesWrappedObjectAndSurroundingProse() {
        val raw = """
            {
              "items": [
                {"term": "Resilient", "definition": "kiên cường", "phonetic": "/rɪˈzɪl.i.ənt/", "wordType": "adj"},
                {"term": "resilient", "definition": "bền bỉ", "phonetic": "", "wordType": "adj"},
                {"term": "a", "definition": "quá ngắn"}
              ]
            }
        """.trimIndent()

        val result = GeminiVisionScanner.parseGeminiJson(raw, ScanMode.OCR)
        assertEquals(1, result.size)
        assertEquals("Resilient", result[0].term)
        assertEquals("kiên cường", result[0].definition)

        val proseWrapped = """
            Here are the objects:
            [{"term": "keyboard", "definition": "bàn phím", "phonetic": "/ˈkiː.bɔːd/", "wordType": "noun"}]
            Hope this helps!
        """.trimIndent()
        val proseResult = GeminiVisionScanner.parseGeminiJson(proseWrapped, ScanMode.OBJECT)
        assertEquals(1, proseResult.size)
        assertEquals("keyboard", proseResult[0].term)
        assertTrue(GeminiVisionScanner.parseGeminiJson("not-json", ScanMode.AUTO).isEmpty())
    }

    @Test
    fun extractInteractionText_supportsStepsAndLegacyOutputs() {
        val stepsJson = """
            {
              "id": "v1_123",
              "status": "completed",
              "steps": [
                {
                  "type": "model_output",
                  "content": [
                    {"type": "text", "text": "[{\"term\":\"pen\",\"definition\":\"bút\"}]"}
                  ]
                }
              ]
            }
        """.trimIndent()
        assertEquals("[{\"term\":\"pen\",\"definition\":\"bút\"}]", GeminiVisionScanner.extractInteractionText(stepsJson))

        val outputsJson = """
            {
              "outputs": [
                {"type": "text", "text": "[{\"term\":\"cup\",\"definition\":\"cốc\"}]"}
              ]
            }
        """.trimIndent()
        assertEquals("[{\"term\":\"cup\",\"definition\":\"cốc\"}]", GeminiVisionScanner.extractInteractionText(outputsJson))
    }

    @Test
    fun openRouterHelpers_detectKeyAndExtractContent() {
        assertTrue(GeminiVisionScanner.isOpenRouterKey("sk-or-v1-abc123"))
        assertFalse(GeminiVisionScanner.isOpenRouterKey("AQ.Ab8RN6Test"))

        val stringContentJson = """
            {
              "choices": [
                {
                  "message": {
                    "role": "assistant",
                    "content": "[{\"term\":\"laptop\",\"definition\":\"máy tính xách tay\"}]"
                  }
                }
              ]
            }
        """.trimIndent()
        assertEquals(
            "[{\"term\":\"laptop\",\"definition\":\"máy tính xách tay\"}]",
            GeminiVisionScanner.extractOpenRouterText(stringContentJson)
        )

        val arrayContentJson = """
            {
              "choices": [
                {
                  "message": {
                    "role": "assistant",
                    "content": [
                      {"type": "text", "text": "[{\"term\":\"mug\",\"definition\":\"cốc\"}]"}
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        assertEquals(
            "[{\"term\":\"mug\",\"definition\":\"cốc\"}]",
            GeminiVisionScanner.extractOpenRouterText(arrayContentJson)
        )
    }

    @Test
    fun buildChatCompletionsUrl_normalizesNineRouterUrls() {
        assertEquals(
            "http://192.168.1.5:20128/v1/chat/completions",
            GeminiVisionScanner.buildChatCompletionsUrl("http://192.168.1.5:20128")
        )
        assertEquals(
            "http://192.168.1.5:20128/v1/chat/completions",
            GeminiVisionScanner.buildChatCompletionsUrl("http://192.168.1.5:20128/v1/")
        )
        assertEquals(
            "http://192.168.1.5:20128/v1/chat/completions",
            GeminiVisionScanner.buildChatCompletionsUrl("http://192.168.1.5:20128/v1/chat/completions")
        )
    }
}
