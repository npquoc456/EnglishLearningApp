package com.example.laptrinhungdungdidong.ui.learning

import com.example.laptrinhungdungdidong.data.models.CardResponse
import java.util.Locale
import kotlin.math.roundToInt

data class PracticeQuestion(
    val prompt: String,
    val answer: String,
    val choices: List<String> = emptyList(),
    val hint: String = "",
    val spokenText: String = "",
    val explanationVi: String = ""
)

/** Question banks ported from the Java exercises; deck practice uses the signed-in user's cards. */
object PracticeContent {
    fun usesDeckQuestions(mode: String, cards: List<CardResponse>): Boolean {
        val available = usableCards(cards)
        return when (mode) {
            "quiz" -> available.map { normalized(it.definition) }.distinct().size >= 2
            "listening" -> available.map { normalized(it.term) }.distinct().size >= 2
            "writing" -> available.isNotEmpty()
            else -> false
        }
    }

    fun questions(mode: String, cards: List<CardResponse> = emptyList()): List<PracticeQuestion> {
        if (usesDeckQuestions(mode, cards)) return deckQuestions(mode, usableCards(cards))
        return when (mode) {
            "quiz" -> quizBank
            "fill_blank" -> fillBank
            "listening" -> listeningBank
            "writing" -> writingBank
            "speaking" -> speakingBank
            else -> quizBank
        }
    }

    private fun usableCards(cards: List<CardResponse>) = cards
        .filter { it.term.isNotBlank() && it.definition.isNotBlank() }
        .map { it.copy(term = it.term.trim(), definition = it.definition.trim()) }
        .distinctBy { normalized(it.term) }

    private fun deckQuestions(mode: String, cards: List<CardResponse>): List<PracticeQuestion> {
        val items = if (mode == "quiz") cards.distinctBy { normalized(it.definition) } else cards
        return items.take(5).mapIndexed { index, card ->
            when (mode) {
                "quiz" -> PracticeQuestion(
                    prompt = "Chọn nghĩa của từ “${card.term}”",
                    answer = card.definition,
                    choices = alternatives(card.definition, items.map { it.definition }, index),
                    spokenText = card.term
                )
                "listening" -> PracticeQuestion(
                    prompt = "Nghe phát âm và chọn từ tiếng Anh đúng.",
                    answer = card.term,
                    choices = alternatives(card.term, items.map { it.term }, index),
                    hint = "Nhấn Nghe mẫu để phát lại.",
                    spokenText = card.term
                )
                else -> PracticeQuestion(
                    prompt = card.definition,
                    answer = card.term,
                    hint = card.wordType?.takeIf { it.isNotBlank() } ?: "Nhập từ tiếng Anh tương ứng."
                )
            }
        }
    }

    private fun alternatives(answer: String, available: List<String>, index: Int): List<String> {
        val wrong = available.filterNot { matches(it, answer) }.distinctBy(::normalized).take(3)
        val choices = wrong.toMutableList()
        choices.add(index % (wrong.size + 1), answer)
        return choices
    }

    fun matches(expected: String, actual: String): Boolean = normalized(expected) == normalized(actual)

    private fun normalized(value: String): String = value.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    /** Word coverage, matching the source app. This is not an assessment of accent or phonetics. */
    fun speakingAccuracy(target: String, spoken: String): Int {
        val expected = tokens(target)
        if (expected.isEmpty()) return 0
        val actual = tokens(spoken).toSet()
        return (expected.count { it in actual } * 100.0 / expected.size).roundToInt()
    }

    private fun tokens(text: String): List<String> = text.lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9\\s]"), " ").trim()
        .split(Regex("\\s+")).filter { it.isNotEmpty() }

    private val quizBank = listOf(
        PracticeQuestion("What is the meaning of the word 'vocabulary'?", "Từ vựng", listOf("Từ vựng", "Quyển sách", "Bảng đen", "Cái bàn")),
        PracticeQuestion("Choose the correct meaning of 'fluent':", "Thành thạo, trôi chảy", listOf("Lỏng lẻo", "Thành thạo, trôi chảy", "Khó hiểu", "Im lặng")),
        PracticeQuestion("What does 'pronunciation' mean?", "Phát âm", listOf("Ngữ pháp", "Giao tiếp", "Phát âm", "Chính tả")),
        PracticeQuestion("The word 'comprehension' means:", "Hiểu biết, sự lĩnh hội", listOf("Nghe", "Nói", "Viết", "Hiểu biết, sự lĩnh hội")),
        PracticeQuestion("What is the meaning of 'bilingual'?", "Nói được hai ngôn ngữ", listOf("Nói được hai ngôn ngữ", "Học rất chăm", "Người mới học", "Dịch thuật"))
    )

    private val fillBank = listOf(
        PracticeQuestion("She has a large ___ of English words.", "vocabulary", listOf("vocabulary", "grammar", "fluency", "reading", "listening", "speaking"), "Vốn từ vựng (danh từ)"),
        PracticeQuestion("He speaks English ___ after studying for 2 years.", "fluently", listOf("slowly", "fluently", "loudly", "quickly", "quietly", "carefully"), "Trôi chảy, thành thạo (trạng từ)"),
        PracticeQuestion("Correct ___ is important when learning a language.", "pronunciation", listOf("writing", "grammar", "pronunciation", "reading", "listening", "spelling"), "Phát âm (danh từ)"),
        PracticeQuestion("The IELTS test measures your ___ in English.", "proficiency", listOf("fluency", "accent", "proficiency", "vocabulary", "grammar", "tone"), "Năng lực, sự thành thạo (danh từ)"),
        PracticeQuestion("You need to ___ new words every day to improve.", "memorize", listOf("forget", "skip", "memorize", "ignore", "avoid", "delete"), "Ghi nhớ, học thuộc (động từ)")
    )

    private val listeningBank = listOf(
        PracticeQuestion("Nghe và chọn từ đúng.", "vocabulary", listOf("vocabulary", "documentary", "dictionary", "laboratory"), "She has a large vocabulary.", "vocabulary"),
        PracticeQuestion("Nghe và chọn từ đúng.", "pronunciation", listOf("preparation", "pronunciation", "publication", "presentation"), "Good pronunciation is key.", "pronunciation"),
        PracticeQuestion("Nghe và chọn từ đúng.", "fluent", listOf("frequent", "relevant", "fluent", "pleasant"), "He speaks fluent English.", "fluent"),
        PracticeQuestion("Nghe và chọn từ đúng.", "comprehension", listOf("competition", "composition", "comprehension", "compensation"), "Reading comprehension is important.", "comprehension"),
        PracticeQuestion("Nghe và chọn từ đúng.", "bilingual", listOf("binocular", "bilateral", "biological", "bilingual"), "She is bilingual in English and French.", "bilingual")
    )

    private val writingBank = listOf(
        PracticeQuestion("Từ vựng", "vocabulary", hint = "Danh từ · She has a large ___ of English words."),
        PracticeQuestion("Thành thạo", "fluent", hint = "Tính từ · He speaks ___ English after 2 years."),
        PracticeQuestion("Phát âm", "pronunciation", hint = "Danh từ · Good ___ helps communication greatly."),
        PracticeQuestion("Ngữ pháp", "grammar", hint = "Danh từ · English ___ can be tricky for beginners."),
        PracticeQuestion("Sự lĩnh hội", "comprehension", hint = "Danh từ · Reading ___ is a key IELTS skill.")
    )

    private val speakingBank = listOf(
        PracticeQuestion("I practice speaking English every day.", "I practice speaking English every day.", hint = "Tôi luyện nói tiếng Anh mỗi ngày.", spokenText = "I practice speaking English every day."),
        PracticeQuestion("Could you speak a little more slowly?", "Could you speak a little more slowly?", hint = "Bạn có thể nói chậm hơn một chút không?", spokenText = "Could you speak a little more slowly?"),
        PracticeQuestion("Reading books helps me expand my vocabulary.", "Reading books helps me expand my vocabulary.", hint = "Đọc sách giúp tôi mở rộng vốn từ vựng.", spokenText = "Reading books helps me expand my vocabulary."),
        PracticeQuestion("I have a reservation for two tonight.", "I have a reservation for two tonight.", hint = "Tôi có đặt bàn cho hai người tối nay.", spokenText = "I have a reservation for two tonight."),
        PracticeQuestion("Consistent effort leads to great success.", "Consistent effort leads to great success.", hint = "Nỗ lực bền bỉ dẫn đến thành công lớn.", spokenText = "Consistent effort leads to great success.")
    )
}
