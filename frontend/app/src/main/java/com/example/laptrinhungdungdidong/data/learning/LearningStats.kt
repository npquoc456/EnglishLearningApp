package com.example.laptrinhungdungdidong.data.learning

import java.text.Normalizer
import java.util.Locale

object LearningSearch {
    fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace('đ', 'd')
}

/** Pure aggregation of the last 20 real sessions, newest first. */
object LearningStats {
    data class Review(val word: String, val correct: Boolean, val decisionMs: Long)
    data class Session(val deckId: Long, val reviews: List<Review>)
    data class Word(val word: String, val wrong: Int, val attempts: Int, val averageMs: Long, val deckId: Long)
    fun words(sessions: List<Session>): List<Word> {
        data class Acc(val word: String, var wrong: Int, var attempts: Int, var ms: Long, val deckId: Long)
        val stats = linkedMapOf<String, Acc>()
        sessions.take(20).forEach { session ->
            session.reviews.filter { it.word.isNotBlank() }.forEach { review ->
                val key = review.word.trim().lowercase(Locale.ROOT)
                val value = stats.getOrPut(key) { Acc(review.word.trim(), 0, 0, 0, session.deckId) }
                value.attempts++
                if (!review.correct) value.wrong++
                value.ms += review.decisionMs.coerceIn(50L, 300_000L)
            }
        }
        return stats.values.map { Word(it.word, it.wrong, it.attempts, it.ms / it.attempts, it.deckId) }
    }
}
