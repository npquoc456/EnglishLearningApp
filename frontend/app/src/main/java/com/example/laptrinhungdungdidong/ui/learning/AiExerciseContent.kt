package com.example.laptrinhungdungdidong.ui.learning

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.math.BigDecimal
import java.util.Locale

/** Validates a generated set before any of its questions reach the practice screen. */
object AiExerciseContent {
    data class GeneratedExercise(
        val id: String,
        val title: String,
        val mode: String,
        val difficulty: String,
        val topic: String,
        val questionCount: Int,
        val questions: List<PracticeQuestion>
    )

    private val modes = setOf("quiz", "fill_blank", "listening", "writing", "speaking")
    private val difficulties = setOf("easy", "medium", "hard")
    private const val INVALID = "Bài tập AI chưa hợp lệ. Vui lòng tạo lại hoặc mở một bài khác."

    fun parse(raw: String): GeneratedExercise {
        try {
            require(raw.isNotBlank() && raw.length <= 100_000)
            val root = JsonReader(StringReader(raw)).use { reader ->
                reader.isLenient = false
                val parsed = readJson(reader, 0)
                require(reader.peek() == JsonToken.END_DOCUMENT && parsed.isJsonObject)
                parsed.asJsonObject
            }
            require(text(root, "source", 2, true) == "ai")
            val id = text(root, "id", 80, true)
            require(id.matches(Regex("[A-Za-z0-9_-]{1,80}")))
            val title = text(root, "title", 120, true)
            val mode = text(root, "mode", 20, true)
            val difficulty = text(root, "difficulty", 10, true)
            require(mode in modes && difficulty in difficulties)
            val topic = text(root, "topic", 200)
            val number = root.get("questionCount")
            require(number != null && number.isJsonPrimitive && number.asJsonPrimitive.isNumber)
            require(number.asString.matches(Regex("[3-9]|10")))
            val count = number.asInt
            val rows = root.get("questions")
            require(rows != null && rows.isJsonArray && rows.asJsonArray.size() == count)
            val questions = rows.asJsonArray.map { question -> parseQuestion(question, mode) }
            // Listening uses the same generic instruction; its distinct audio is the actual question.
            val identities = questions.map { normalized(if (mode == "listening") it.spokenText else it.prompt) }
            require(identities.distinct().size == questions.size)
            return GeneratedExercise(id, title, mode, difficulty, topic, count, questions)
        } catch (_: Exception) {
            throw IllegalArgumentException(INVALID)
        }
    }

    fun difficultyLabel(difficulty: String): String = when (difficulty) {
        "easy" -> "Dễ · A1–A2"
        "medium" -> "Trung bình · B1–B2"
        "hard" -> "Khó · C1–C2"
        else -> throw IllegalArgumentException(INVALID)
    }

    fun modeLabel(mode: String): String = when (mode) {
        "quiz" -> "Trắc nghiệm"
        "fill_blank" -> "Điền từ"
        "listening" -> "Nghe và chọn đáp án"
        "writing" -> "Viết từ"
        "speaking" -> "Luyện nói"
        else -> throw IllegalArgumentException(INVALID)
    }

    private fun parseQuestion(element: JsonElement, mode: String): PracticeQuestion {
        require(element.isJsonObject)
        val row = element.asJsonObject
        val prompt = text(row, "prompt", 600, true)
        var answer = text(row, "answer", if (mode == "writing") 80 else 240, true)
        val hint = text(row, "hint", 300)
        val spoken = text(row, "spokenText", 500, mode in setOf("listening", "speaking"))
        val explanation = text(row, "explanationVi", 1000, true)
        val options = row.get("choices")
        require(options != null && options.isJsonArray)
        val choices = options.asJsonArray.map {
            require(it.isJsonPrimitive && it.asJsonPrimitive.isString)
            it.asString.trim().also { option -> require(option.isNotEmpty() && option.length <= 240) }
        }
        if (mode in setOf("quiz", "fill_blank", "listening")) {
            require(choices.size == 4 && choices.map(::normalized).distinct().size == 4)
            answer = choices.single { normalized(it) == normalized(answer) }
        } else require(choices.isEmpty())
        if (mode == "fill_blank") require(prompt.contains("___"))
        if (mode in setOf("listening", "speaking")) require(normalized(spoken) == normalized(answer))
        if (mode == "speaking") require(normalized(prompt) == normalized(answer))
        return PracticeQuestion(prompt, answer, choices, hint, spoken, explanation)
    }

    private fun text(row: JsonObject, key: String, maximum: Int, required: Boolean = false): String {
        val value = row.get(key)
        if (value == null || value.isJsonNull) {
            require(!required)
            return ""
        }
        require(value.isJsonPrimitive && value.asJsonPrimitive.isString)
        return value.asString.trim().also { require(it.length <= maximum && (!required || it.isNotEmpty())) }
    }

    private fun normalized(value: String) = value.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    // JsonParser's compatibility mode accepts non-JSON syntax. Read strictly and reject duplicate keys.
    private fun readJson(reader: JsonReader, depth: Int): JsonElement {
        require(depth <= 8)
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> JsonObject().apply {
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    require(!has(key))
                    add(key, readJson(reader, depth + 1))
                }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> JsonArray().apply {
                reader.beginArray()
                while (reader.hasNext()) add(readJson(reader, depth + 1))
                reader.endArray()
            }
            JsonToken.STRING -> JsonPrimitive(reader.nextString())
            JsonToken.NUMBER -> JsonPrimitive(BigDecimal(reader.nextString()))
            JsonToken.BOOLEAN -> JsonPrimitive(reader.nextBoolean())
            JsonToken.NULL -> { reader.nextNull(); JsonNull.INSTANCE }
            else -> throw IllegalArgumentException(INVALID)
        }
    }
}
