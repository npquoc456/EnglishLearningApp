package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.utils.TtsHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TtsHelperTest {

    @Test
    fun pickBestAudioUrl_prefersRequestedAccentAndNormalizesProtocol() {
        val urls = listOf(
            "//api.dictionaryapi.dev/media/pronunciations/en/schedule-uk.mp3",
            "//api.dictionaryapi.dev/media/pronunciations/en/schedule-us.mp3"
        )

        assertEquals(
            "https://api.dictionaryapi.dev/media/pronunciations/en/schedule-us.mp3",
            TtsHelper.pickBestAudioUrl(urls, TtsHelper.ACCENT_US)
        )
        assertEquals(
            "https://api.dictionaryapi.dev/media/pronunciations/en/schedule-uk.mp3",
            TtsHelper.pickBestAudioUrl(urls, TtsHelper.ACCENT_UK)
        )
    }

    @Test
    fun pickBestAudioUrl_fallsBackWhenPreferredAccentMissingOrEmpty() {
        val onlyGeneric = listOf("https://example.com/audio/hello.mp3")
        assertEquals(
            "https://example.com/audio/hello.mp3",
            TtsHelper.pickBestAudioUrl(onlyGeneric, TtsHelper.ACCENT_UK)
        )
        assertNull(TtsHelper.pickBestAudioUrl(listOf("", "   "), TtsHelper.ACCENT_US))
    }

    @Test
    fun buildCacheFileName_sanitizesTextAndIncludesAccent() {
        assertEquals("us_resilient.mp3", TtsHelper.buildCacheFileName("Resilient!", TtsHelper.ACCENT_US))
        assertEquals("uk_coffee_mug.mp3", TtsHelper.buildCacheFileName("  Coffee   Mug ", TtsHelper.ACCENT_UK))
    }
}
