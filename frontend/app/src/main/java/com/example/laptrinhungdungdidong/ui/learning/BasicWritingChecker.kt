package com.example.laptrinhungdungdidong.ui.learning

import java.util.Locale

/** A small deterministic checker adapted from source/main; it does not call an AI model. */
object BasicWritingChecker {
    data class Detail(val original: String, val correction: String, val explanationVi: String)
    data class Result(
        val userText: String,
        val correctedText: String,
        val score: Int,
        val grammarDetails: List<Detail>,
        val spellingDetails: List<Detail>,
        val overallFeedbackVi: String
    )

    private val spelling = linkedMapOf(
        "teh" to "the", "recieve" to "receive", "becuase" to "because", "beacuse" to "because",
        "beautifull" to "beautiful", "freind" to "friend", "studing" to "studying",
        "definately" to "definitely", "occured" to "occurred", "untill" to "until",
        "tommorow" to "tomorrow", "tomorow" to "tomorrow", "grammer" to "grammar",
        "vocaulary" to "vocabulary", "vocabullary" to "vocabulary",
        "pronounciation" to "pronunciation", "langauge" to "language", "importent" to "important",
        "diffrent" to "different", "intresting" to "interesting", "alway" to "always",
        "everday" to "everyday", "english" to "English"
    )

    fun evaluate(rawText: String): Result {
        val original = rawText.trim()
        if (original.isEmpty()) return Result("", "", 0, emptyList(), emptyList(),
            "Hãy nhập một câu tiếng Anh để kiểm tra cơ bản theo quy tắc.")
        var corrected = original
        val grammar = mutableListOf<Detail>()
        val spellingDetails = mutableListOf<Detail>()

        for ((wrong, right) in spelling) {
            val regex = Regex("\\b${Regex.escape(wrong)}\\b", RegexOption.IGNORE_CASE)
            corrected = regex.replace(corrected) { match ->
                val replacement = if (right == "English") right else matchCase(match.value, right)
                if (replacement != match.value) spellingDetails.add(Detail(match.value, replacement,
                    if (right == "English") "Tên ngôn ngữ English cần viết hoa."
                    else "Cách viết đúng của từ này là '$right'."))
                replacement
            }
        }

        fun rule(pattern: String, explanation: String, replace: (MatchResult) -> String) {
            corrected = Regex(pattern, RegexOption.IGNORE_CASE).replace(corrected) { match ->
                val replacement = replace(match)
                if (replacement != match.value) grammar.add(Detail(match.value, replacement, explanation))
                replacement
            }
        }
        fun pronounRule(pattern: String, verb: String, explanation: String) =
            rule(pattern, explanation) { "${it.groupValues[1]} $verb" }

        // Handle explicit past-time cues before applying simple present rules.
        rule("\\b(yesterday|last night|last week|last year|last month)\\s+(I|we|they|he|she)\\s+go\\b",
            "Dấu hiệu thời gian quá khứ cần động từ went.") {
            "${it.groupValues[1]} ${it.groupValues[2]} went"
        }
        for ((base, past) in listOf("go" to "went", "buy" to "bought", "eat" to "ate", "see" to "saw")) {
            rule("\\b(I|we|they|he|she)\\s+$base\\s+([^.!?\\n]+?)\\s+yesterday\\b",
                "Có yesterday nên dùng dạng quá khứ '$past'.") {
                "${it.groupValues[1]} $past ${it.groupValues[2]} yesterday"
            }
        }

        pronounRule("\\b(I)\\s+(is|are)\\b", "am", "Chủ ngữ I đi với am.")
        pronounRule("\\b(I)\\s+goes\\b", "go", "Chủ ngữ I dùng động từ go, không thêm -es.")
        pronounRule("\\b(He|She|It)\\s+don't\\b", "doesn't", "He, she, it dùng doesn't ở hiện tại đơn.")
        pronounRule("\\b(He|She|It)\\s+are\\b", "is", "He, she, it đi với is ở hiện tại đơn.")
        // 'If she were...' is valid subjunctive, so do not change every occurrence of were.
        pronounRule("\\b(They|We|You)\\s+is\\b", "are", "They, we, you đi với are.")
        pronounRule("\\b(They|We|You)\\s+was\\b", "were", "They, we, you đi với were ở quá khứ.")
        pronounRule("\\b(They|We|You|I)\\s+has\\b", "have", "Chủ ngữ này dùng have, không dùng has.")
        for ((base, inflected) in listOf("go" to "goes", "have" to "has", "do" to "does",
            "play" to "plays", "like" to "likes", "want" to "wants", "need" to "needs",
            "study" to "studies", "work" to "works", "live" to "lives")) {
            // The negative rule above consumes don't first; avoid matching the do in does/don't.
            pronounRule("\\b(He|She|It)\\s+$base\\b(?!['’])", inflected,
                "Ngôi thứ ba số ít ở hiện tại đơn dùng '$inflected'.")
        }
        for ((wrong, right) in listOf("goes" to "go", "went" to "go", "has" to "have")) {
            rule("\\b(doesn't|didn't|don't)\\s+$wrong\\b",
                "Sau trợ động từ do/does/did, dùng động từ nguyên mẫu '$right'.") {
                "${it.groupValues[1]} $right"
            }
        }
        rule("\\b(a)\\s+(apple|orange|umbrella|egg|hour|idea|example|interesting|important|honest|English)\\b",
            "Dùng an trước các từ này vì chúng bắt đầu bằng âm nguyên âm.") {
            "${matchCase(it.groupValues[1], "an")} ${it.groupValues[2]}"
        }
        rule("\\b(an)\\s+(book|car|dog|cat|student|teacher|house|friend|trip|day|university|job)\\b",
            "Dùng a trước các từ này vì chúng bắt đầu bằng âm phụ âm.") {
            "${matchCase(it.groupValues[1], "a")} ${it.groupValues[2]}"
        }
        rule("\\bi\\b", "Đại từ I luôn viết hoa.") { "I" }

        if (corrected.first().isLowerCase()) {
            val before = corrected.takeWhile { !it.isWhitespace() }
            val after = before.replaceFirstChar { it.uppercaseChar() }
            corrected = corrected.replaceFirstChar { it.uppercaseChar() }
            grammar.add(Detail(before, after, "Chữ cái đầu đoạn văn cần viết hoa."))
        }
        if (corrected.trimEnd('"', '\'', '”', '’', ')', ']').lastOrNull() !in listOf('.', '!', '?')) {
            corrected += "."
            grammar.add(Detail("(cuối câu)", ".", "Câu cần có dấu câu kết thúc."))
        }
        val grammarDetails = grammar.distinct()
        val spellingErrors = spellingDetails.distinct()
        val score = (100 - grammarDetails.size * 12 - spellingErrors.size * 8).coerceIn(25, 100)
        val found = grammarDetails.size + spellingErrors.size
        val feedback = if (found == 0)
            "Chưa phát hiện lỗi trong các quy tắc cơ bản đã có. Điều này không xác nhận toàn bộ câu đúng ngữ pháp."
        else "Phát hiện $found dạng lỗi cơ bản. Hãy xem gợi ý và giải thích; bộ quy tắc có thể bỏ sót lỗi hoặc hiểu sai ngữ cảnh."
        return Result(original, corrected, score, grammarDetails, spellingErrors,
            "$feedback Điểm chỉ là ước tính từ số lỗi theo quy tắc, không phải điểm AI hay đánh giá trình độ.")
    }

    private fun matchCase(original: String, replacement: String): String = when {
        original.length > 1 && original.all { it.isUpperCase() } -> replacement.uppercase(Locale.ROOT)
        original.firstOrNull()?.isUpperCase() == true -> replacement.replaceFirstChar { it.uppercaseChar() }
        else -> replacement
    }
}
