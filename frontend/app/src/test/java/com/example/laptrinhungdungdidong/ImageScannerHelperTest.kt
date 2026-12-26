package com.example.laptrinhungdungdidong

import com.example.laptrinhungdungdidong.utils.ImageScannerHelper
import com.example.laptrinhungdungdidong.utils.OcrLineBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageScannerHelperTest {

    @Test
    fun parseOcrLines_handlesTwoColumnTable() {
        val lines = listOf(
            OcrLineBox("1. apple", 20, 100, 150, 130),
            OcrLineBox("quả táo", 250, 104, 420, 132),
            OcrLineBox("2. resilient", 20, 160, 170, 190),
            OcrLineBox("kiên cường", 250, 162, 430, 192)
        )

        val result = ImageScannerHelper.parseOcrLines(lines)
        assertEquals(2, result.size)
        assertEquals("apple", result[0].term)
        assertEquals("quả táo", result[0].definition)
        assertEquals("resilient", result[1].term)
        assertEquals("kiên cường", result[1].definition)
    }

    @Test
    fun parseOcrLines_handlesSeparatorsAndSingleEnglishWords() {
        val lines = listOf(
            OcrLineBox("1. home: ngôi nhà", 10, 50, 200, 80),
            OcrLineBox("2) pencil - bút chì", 10, 100, 200, 130),
            OcrLineBox("ubiquitous", 10, 150, 160, 180),
            OcrLineBox("12345", 10, 200, 90, 230)
        )

        val result = ImageScannerHelper.parseOcrLines(lines)
        assertEquals(3, result.size)
        assertEquals("home", result[0].term)
        assertEquals("ngôi nhà", result[0].definition)
        assertEquals("pencil", result[1].term)
        assertEquals("bút chì", result[1].definition)
        assertEquals("ubiquitous", result[2].term)
        assertEquals("", result[2].definition)
    }

    @Test
    fun normalizeObjectLabel_handlesImageNetCommaAndUnderscore() {
        assertEquals("ballpen", ImageScannerHelper.normalizeObjectLabel("ballpoint, ballpoint_pen, ballpen"))
        assertEquals("coffee mug", ImageScannerHelper.normalizeObjectLabel("coffee_mug"))
        assertEquals("", ImageScannerHelper.normalizeObjectLabel("Home good"))
    }

    @Test
    fun filterObjectLabels_filtersGenericDeduplicatesAndSorts() {
        val raw = listOf(
            "Product" to 0.95f,
            "Home good" to 0.92f,
            "Fashion good" to 0.90f,
            "Photography" to 0.90f,
            "Laptop" to 0.72f,
            "laptop" to 0.88f,
            "Keyboard" to 0.81f,
            "coffee_mug" to 0.32f,
            "LowConf" to 0.15f
        )

        val filtered = ImageScannerHelper.filterObjectLabels(raw, minConfidence = 0.25f)
        assertEquals(3, filtered.size)
        assertEquals("laptop", filtered[0].first)
        assertEquals(0.88f, filtered[0].second)
        assertEquals("keyboard", filtered[1].first)
        assertEquals("coffee mug", filtered[2].first)
        assertTrue(filtered.none { it.first in setOf("product", "home good", "fashion good") })
    }
}
