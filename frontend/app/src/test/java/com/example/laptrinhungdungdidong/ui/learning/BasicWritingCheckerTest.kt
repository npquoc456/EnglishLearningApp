package com.example.laptrinhungdungdidong.ui.learning

import org.junit.Assert.*
import org.junit.Test

class BasicWritingCheckerTest {
    @Test fun correctsSpellingAndCommonGrammarWithVietnameseDetails() {
        val result = BasicWritingChecker.evaluate("She go to school with a apple and her freind.")
        assertEquals("She goes to school with an apple and her friend.", result.correctedText)
        assertTrue(result.grammarDetails.any { it.original == "She go" && it.correction == "She goes" })
        assertTrue(result.spellingDetails.any { it.original == "freind" && it.correction == "friend" })
        assertTrue((result.grammarDetails + result.spellingDetails).all { it.explanationVi.isNotBlank() })
        assertTrue(result.overallFeedbackVi.contains("không phải điểm AI"))
    }

    @Test fun inflectsStudyCorrectlyAndUsesPastTimeBeforePresentRules() {
        assertEquals("She studies English.", BasicWritingChecker.evaluate("She study english.").correctedText)
        assertEquals("She went to school yesterday.", BasicWritingChecker.evaluate("She go to school yesterday.").correctedText)
        assertEquals("Yesterday I went home.", BasicWritingChecker.evaluate("Yesterday I go home.").correctedText)
    }

    @Test fun preservesValidSubjunctiveAndDoesNotChangeLongerWords() {
        val text = "If she were here, I would receive an orange. Another friend plays beautifully."
        val result = BasicWritingChecker.evaluate(text)
        assertEquals(text, result.correctedText)
        assertTrue(result.grammarDetails.isEmpty())
        assertTrue(result.spellingDetails.isEmpty())
        assertTrue(result.overallFeedbackVi.contains("không xác nhận"))
    }

    @Test fun handlesContractionsAndWordCase() {
        assertEquals("She doesn't go there.", BasicWritingChecker.evaluate("She don't goes there.").correctedText)
        assertEquals("They have a book.", BasicWritingChecker.evaluate("They has an book.").correctedText)
        assertEquals("I am your FRIEND.", BasicWritingChecker.evaluate("i is your FREIND.").correctedText)
    }

    @Test fun preservesInputAndHandlesEmptyOrMissingPunctuation() {
        val result = BasicWritingChecker.evaluate("  i work  ")
        assertEquals("i work", result.userText)
        assertEquals("I work.", result.correctedText)
        assertTrue(result.grammarDetails.any { it.original == "(cuối câu)" })
        assertEquals(0, BasicWritingChecker.evaluate("   ").score)
        assertEquals("She said, \"Hello.\"", BasicWritingChecker.evaluate("She said, \"Hello.\"").correctedText)
    }
}
