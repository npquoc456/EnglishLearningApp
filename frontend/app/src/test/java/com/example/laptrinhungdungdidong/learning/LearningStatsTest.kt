package com.example.laptrinhungdungdidong.learning

import com.example.laptrinhungdungdidong.data.learning.LearningSearch
import com.example.laptrinhungdungdidong.data.learning.LearningStats
import org.junit.Assert.*
import org.junit.Test

class LearningStatsTest {
    @Test fun filtersIgnoreVietnameseAccentsAndCase() {
        assertTrue(LearningSearch.normalize("Luyện viết câu AI · Sửa ngữ pháp").contains("viet cau ai"))
        assertEquals("dien tu", LearningSearch.normalize("ĐIỀN TỪ"))
        assertEquals(LearningSearch.normalize("Viết"), LearningSearch.normalize("Vie\u0302\u0301t"))
    }
    @Test fun repeatedWordsAggregateRealMistakesAndDecisionTimes() {
        val words = LearningStats.words(listOf(
            LearningStats.Session(8, listOf(LearningStats.Review("Apple", false, 2000))),
            LearningStats.Session(2, listOf(LearningStats.Review("apple", true, 4000), LearningStats.Review("pear", true, 1000)))
        ))
        val apple = words.single { it.word == "Apple" }
        assertEquals(2, apple.attempts); assertEquals(1, apple.wrong)
        assertEquals(3000L, apple.averageMs); assertEquals(8L, apple.deckId)
        assertEquals(0, words.single { it.word == "pear" }.wrong)
    }
    @Test fun analyticsUsesOnlyTwentyNewestSessionsAndBoundsResponseTime() {
        val sessions = (1..21).map { index -> LearningStats.Session(index.toLong(),
            listOf(LearningStats.Review("word$index", index != 21, if (index == 1) 0 else 400_000))) }
        val words = LearningStats.words(sessions)
        assertEquals(20, words.size); assertFalse(words.any { it.word == "word21" })
        assertEquals(50L, words.first().averageMs); assertEquals(300_000L, words[1].averageMs)
    }
}
