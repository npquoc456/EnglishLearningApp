package com.example.laptrinhungdungdidong.ui.learning

import com.example.laptrinhungdungdidong.data.models.CardResponse
import org.junit.Assert.*
import org.junit.Test

class PracticeContentTest {
    private val cards = listOf(
        CardResponse(1, 7, "apple", "quả táo"),
        CardResponse(2, 7, "banana", "quả chuối"),
        CardResponse(3, 7, "orange", "quả cam")
    )

    @Test fun quizUsesActualDeckMeaningsAndIncludesOneCorrectAnswer() {
        val questions = PracticeContent.questions("quiz", cards)
        assertTrue(PracticeContent.usesDeckQuestions("quiz", cards))
        assertEquals(cards.size, questions.size)
        questions.forEachIndexed { i, question ->
            assertTrue(question.prompt.contains(cards[i].term))
            assertEquals(cards[i].definition, question.answer)
            assertEquals(1, question.choices.count { it == question.answer })
            assertTrue(question.choices.all { choice -> cards.any { it.definition == choice } })
        }
    }

    @Test fun listeningUsesWordsFromDeckAndWritingNeedsOnlyOneWord() {
        val listening = PracticeContent.questions("listening", cards)
        assertEquals("apple", listening.first().spokenText)
        assertEquals("apple", listening.first().answer)
        assertTrue(listening.first().choices.containsAll(listOf("apple", "banana", "orange")))
        val writing = PracticeContent.questions("writing", cards.take(1))
        assertTrue(PracticeContent.usesDeckQuestions("writing", cards.take(1)))
        assertEquals("quả táo", writing.single().prompt)
        assertEquals("apple", writing.single().answer)
    }

    @Test fun duplicateOrBlankAlternativesDoNotProduceBrokenDeckQuestions() {
        val duplicates = listOf(
            CardResponse(1, 7, " Apple ", " fruit "),
            CardResponse(2, 7, "apple", "duplicate"),
            CardResponse(3, 7, "pear", "FRUIT"),
            CardResponse(4, 7, "", "blank")
        )
        assertFalse(PracticeContent.usesDeckQuestions("quiz", duplicates))
        assertTrue(PracticeContent.usesDeckQuestions("listening", duplicates))
        assertEquals(2, PracticeContent.questions("listening", duplicates).size)
    }

    @Test fun writtenWordsIgnoreCaseAndWhitespaceButKeepDistinctForms() {
        assertTrue(PracticeContent.matches("New York", " new   YORK "))
        assertFalse(PracticeContent.matches("fluent", "fluently"))
        assertFalse(PracticeContent.matches("apple", "apple!"))
        assertFalse(PracticeContent.matches("café", "cafe"))
    }

    @Test fun speakingCoverageMatchesSourceAndHandlesEmptyInput() {
        assertEquals(100, PracticeContent.speakingAccuracy("I speak English.", "english, i SPEAK!"))
        assertEquals(67, PracticeContent.speakingAccuracy("I speak English.", "I speak"))
        assertEquals(0, PracticeContent.speakingAccuracy("I speak English.", ""))
        assertEquals(0, PracticeContent.speakingAccuracy("...", "hello"))
    }

    @Test fun sourceFillBankRetainsFiveQuestionsAndChoices() {
        val fill = PracticeContent.questions("fill_blank", cards)
        assertEquals(5, fill.size)
        assertFalse(PracticeContent.usesDeckQuestions("fill_blank", cards))
        assertEquals("vocabulary", fill.first().answer)
        assertTrue(fill.all { it.prompt.contains("___") && it.choices.contains(it.answer) })
    }
}
