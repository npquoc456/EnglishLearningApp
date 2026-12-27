package com.example.laptrinhungdungdidong.ui.learning

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.junit.Assert.*
import org.junit.Test

class AiExerciseContentTest {
    @Test fun keepsGeneratedMetadataQuestionsAndVietnameseExplanations() {
        val source = fixture()
        source.getAsJsonArray("questions")[0].asJsonObject.addProperty("answer", " WORD 0 ")
        val parsed = AiExerciseContent.parse(source.toString())
        assertEquals("generated-set-1", parsed.id)
        assertEquals("easy", parsed.difficulty)
        assertEquals("Du lịch", parsed.topic)
        assertEquals(3, parsed.questionCount)
        assertEquals("word 0", parsed.questions.first().answer)
        assertEquals("Giải thích câu 0 bằng tiếng Việt.", parsed.questions.first().explanationVi)
        assertEquals("Dễ · A1–A2", AiExerciseContent.difficultyLabel(parsed.difficulty))
        assertEquals("Trắc nghiệm", AiExerciseContent.modeLabel(parsed.mode))
    }

    @Test fun acceptsAllFiveModesAndThreeDifficultyLevels() {
        for (mode in listOf("quiz", "fill_blank", "listening", "writing", "speaking")) {
            for (difficulty in listOf("easy", "medium", "hard")) {
                val raw = fixture(mode).apply { addProperty("difficulty", difficulty) }.toString()
                val parsed = AiExerciseContent.parse(raw)
                assertEquals(mode, parsed.mode)
                assertEquals(difficulty, parsed.difficulty)
                assertEquals(3, parsed.questions.size)
            }
        }
    }

    @Test fun rejectsUnknownSettingsAndUntrustedSourceLabels() {
        for ((key, value) in listOf("mode" to "essay", "difficulty" to "expert", "source" to "sample")) {
            rejects(fixture().apply { addProperty(key, value) }.toString())
        }
        rejects(fixture().apply { remove("id") }.toString())
        rejects(fixture().apply { addProperty("id", "not/a/safe/id") }.toString())
    }

    @Test fun rejectsMalformedJsonTrailingDataAndDuplicateKeysWithoutLeakingInput() {
        for (raw in listOf("not-json PRIVATE_PAYLOAD", "[]", "{} {}", "{unquoted:true}",
            "{\"source\":\"ai\",\"source\":\"ai\"}", fixture().toString() + "garbage")) {
            val error = assertThrows(IllegalArgumentException::class.java) { AiExerciseContent.parse(raw) }
            assertTrue(error.message.orEmpty().contains("Bài tập AI chưa hợp lệ"))
            assertFalse(error.message.orEmpty().contains("PRIVATE_PAYLOAD"))
        }
    }

    @Test fun countMustBeIntegralBoundedAndMatchEveryQuestion() {
        for (count in listOf(2, 4, 11)) rejects(fixture().apply { addProperty("questionCount", count) }.toString())
        rejects(fixture().apply { addProperty("questionCount", "3") }.toString())
        rejects(fixture().apply { addProperty("questionCount", 3.0) }.toString())
        rejects(fixture().apply { remove("questionCount") }.toString())
    }

    @Test fun rejectsBrokenMultipleChoiceOptionsAndMissingExplanation() {
        rejectsQuestion { add("choices", JsonArray().apply {
            add("word 0"); add(" WORD   0 "); add("third"); add("fourth")
        }) }
        rejectsQuestion { addProperty("answer", "not an option") }
        rejectsQuestion { getAsJsonArray("choices").remove(3) }
        rejectsQuestion { remove("explanationVi") }
        rejectsQuestion { addProperty("explanationVi", " ") }
        rejectsQuestion { addProperty("hint", 42) }
    }

    @Test fun validatesDistinctQuestionsAndModeSpecificAudioAndBlanks() {
        rejects(fixture().apply {
            getAsJsonArray("questions")[1].asJsonObject.addProperty("prompt", " question   0 ")
        }.toString())
        rejectsQuestion("fill_blank") { addProperty("prompt", "A question without a gap") }
        // Identical generic listening instructions are fine; duplicate audio targets are not.
        assertEquals(3, AiExerciseContent.parse(fixture("listening").toString()).questions.size)
        rejects(fixture("listening").apply {
            getAsJsonArray("questions")[1].asJsonObject.apply {
                addProperty("answer", "word 0"); addProperty("spokenText", "word 0")
                getAsJsonArray("choices").set(0, com.google.gson.JsonPrimitive("word 0"))
            }
        }.toString())
        rejectsQuestion("listening") { addProperty("spokenText", "a different answer") }
        rejectsQuestion("speaking") { addProperty("prompt", "a different sentence") }
        rejectsQuestion("speaking") { addProperty("spokenText", " ") }
        rejectsQuestion("writing") { add("choices", JsonArray().apply { add("unexpected") }) }
    }

    @Test fun boundsPayloadAndVisibleFieldsBeforeTheyReachTheActivity() {
        rejects(" ".repeat(100_001))
        rejects(fixture().apply { addProperty("title", "x".repeat(121)) }.toString())
        rejects(fixture().apply { addProperty("topic", "x".repeat(201)) }.toString())
        rejectsQuestion { addProperty("prompt", "x".repeat(601)) }
        rejectsQuestion { addProperty("explanationVi", "x".repeat(1001)) }
        rejectsQuestion("writing") { addProperty("answer", "x".repeat(81)) }
    }

    private fun rejects(raw: String) {
        assertThrows(IllegalArgumentException::class.java) { AiExerciseContent.parse(raw) }
    }

    private fun rejectsQuestion(mode: String = "quiz", change: JsonObject.() -> Unit) {
        val value = fixture(mode)
        value.getAsJsonArray("questions")[0].asJsonObject.change()
        rejects(value.toString())
    }

    private fun fixture(mode: String = "quiz") = JsonObject().apply {
        addProperty("id", "generated-set-1")
        addProperty("source", "ai")
        addProperty("title", "Bài tập du lịch")
        addProperty("mode", mode)
        addProperty("difficulty", "easy")
        addProperty("topic", "Du lịch")
        addProperty("questionCount", 3)
        add("questions", JsonArray().apply {
            for (index in 0 until 3) add(JsonObject().apply {
                val answer = if (mode == "speaking") "I study sentence $index." else "word $index"
                addProperty("prompt", when (mode) {
                    "fill_blank" -> "Fill gap $index: ___ ."
                    "listening" -> "Nghe và chọn đáp án đúng."
                    "speaking" -> answer
                    else -> "Question $index"
                })
                addProperty("answer", answer)
                add("choices", JsonArray().apply {
                    if (mode in setOf("quiz", "fill_blank", "listening")) {
                        add(answer); add("wrong $index a"); add("wrong $index b"); add("wrong $index c")
                    }
                })
                addProperty("hint", "Gợi ý $index")
                addProperty("spokenText", if (mode in setOf("listening", "speaking")) answer else "")
                addProperty("explanationVi", "Giải thích câu $index bằng tiếng Việt.")
            })
        })
    }
}
