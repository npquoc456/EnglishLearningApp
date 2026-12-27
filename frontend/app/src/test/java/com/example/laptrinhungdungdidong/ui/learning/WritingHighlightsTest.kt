package com.example.laptrinhungdungdidong.ui.learning

import org.junit.Assert.assertEquals
import org.junit.Test

class WritingHighlightsTest {
    @Test fun matchesWholeTermsWithoutChangingLongerWords() {
        val text = "She go to school. Good goal. GO!"
        assertEquals(listOf("go", "GO"), WritingHighlights.ranges(text, listOf("go")).map { text.substring(it.start, it.end) })
    }
    @Test fun longestCorrectionOwnsOverlappingTerms() {
        val text = "I has a apple and a pear."
        assertEquals(listOf("has", "a apple", "a"), WritingHighlights.ranges(text, listOf("a", "has", "a apple")).map { text.substring(it.start, it.end) })
    }
    @Test fun treatsMetacharactersLiterallyAndIgnoresEmptyTerms() {
        val text = "A+B is literal."
        assertEquals(listOf(WritingHighlights.Range(0, 3)), WritingHighlights.ranges(text, listOf("", "A+B", "A+B")))
    }
}
