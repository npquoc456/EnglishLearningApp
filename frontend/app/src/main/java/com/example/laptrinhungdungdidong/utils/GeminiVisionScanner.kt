package com.example.laptrinhungdungdidong.utils

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import com.example.laptrinhungdungdidong.BuildConfig
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Gemini Vision API client for accurate object recognition and bilingual OCR.
 * Uses Gemini Interactions API (gemini-4-hydrogen) with fallback to generateContent (gemini-flash-latest).
 */
object GeminiVisionScanner {

    private const val PREFS_NAME = "gemini_prefs"
    private const val KEY_API = "gemini_api_key"
    private const val INTERACTIONS_URL = "https://generativelanguage.googleapis.com/v1beta/interactions"
    private const val INTERACTIONS_MODEL = "gemini-4-hydrogen"
    private const val GENERATE_FALLBACK_MODEL = "gemini-flash-latest"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun getApiKey(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val userKey = prefs.getString(KEY_API, null)?.replace(Regex("\\s+"), "").orEmpty()
        return userKey.ifEmpty { BuildConfig.GEMINI_API_KEY.replace(Regex("\\s+"), "") }
    }

    fun saveApiKey(context: Context, key: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cleaned = key.replace(Regex("\\s+"), "")
        if (cleaned.isEmpty()) {
            prefs.edit().remove(KEY_API).apply()
        } else {
            prefs.edit().putString(KEY_API, cleaned).apply()
        }
    }

    fun hasApiKey(context: Context): Boolean = getApiKey(context).isNotBlank()

    suspend fun scanBitmap(
        context: Context,
        bitmap: Bitmap,
        mode: ScanMode
    ): Result<List<ScannedVocabCandidate>> = withContext(Dispatchers.IO) {
        val apiKey = getApiKey(context)
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Chưa cấu hình Gemini API Key"))
        }

        val jpegBase64 = encodeBitmapToBase64(bitmap)
        val prompt = buildPrompt(mode)

        val interactionRes = callInteractionsApi(apiKey, prompt, jpegBase64, mode)
        if (interactionRes.isSuccess) return@withContext interactionRes

        val err = interactionRes.exceptionOrNull()?.message.orEmpty()
        if (err.contains("HTTP 404") || err.contains("HTTP 400") || err.contains("HTTP 403")) {
            val fallbackRes = callGenerateContentFallback(apiKey, prompt, jpegBase64, mode)
            if (fallbackRes.isSuccess) return@withContext fallbackRes
        }
        interactionRes
    }

    private fun callInteractionsApi(
        apiKey: String,
        prompt: String,
        jpegBase64: String,
        mode: ScanMode
    ): Result<List<ScannedVocabCandidate>> {
        val bodyJson = buildInteractionsBody(prompt, jpegBase64)
        val request = Request.Builder()
            .url(INTERACTIONS_URL)
            .addHeader("x-goog-api-key", apiKey)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val respBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException(formatHttpError(response.code, respBody)))
                }
                val text = extractInteractionText(respBody)
                if (text.isBlank()) {
                    return Result.failure(IllegalStateException("Gemini không trả về kết quả"))
                }
                Result.success(parseGeminiJson(text, mode))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun callGenerateContentFallback(
        apiKey: String,
        prompt: String,
        jpegBase64: String,
        mode: ScanMode
    ): Result<List<ScannedVocabCandidate>> {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$GENERATE_FALLBACK_MODEL:generateContent"
        val bodyJson = buildGenerateContentBody(prompt, jpegBase64)
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val respBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException(formatHttpError(response.code, respBody)))
                }
                val root = JsonParser.parseString(respBody).asJsonObject
                val text = root.getAsJsonArray("candidates")
                    ?.firstOrNull()
                    ?.asJsonObject
                    ?.getAsJsonObject("content")
                    ?.getAsJsonArray("parts")
                    ?.firstOrNull()
                    ?.asJsonObject
                    ?.get("text")
                    ?.asString
                    .orEmpty()
                if (text.isBlank()) {
                    return Result.failure(IllegalStateException("Gemini không trả về kết quả"))
                }
                Result.success(parseGeminiJson(text, mode))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun formatHttpError(code: Int, respBody: String): String {
        val detail = try {
            val obj = JsonParser.parseString(respBody).asJsonObject
            obj.getAsJsonObject("error")?.get("message")?.asString?.take(80)
        } catch (_: Exception) {
            null
        }
        return if (!detail.isNullOrBlank()) "HTTP $code: $detail" else "HTTP $code"
    }

    fun extractInteractionText(respBody: String): String {
        val root = try {
            JsonParser.parseString(respBody).asJsonObject
        } catch (_: Exception) {
            return ""
        }

        // 1. Current schema: steps[] -> type == "model_output" -> content[] -> text
        val steps = root.getAsJsonArray("steps")
        if (steps != null && steps.size() > 0) {
            val preferred = StringBuilder()
            val anyStepText = StringBuilder()
            for (stepEl in steps) {
                if (!stepEl.isJsonObject) continue
                val step = stepEl.asJsonObject
                val stepType = step.get("type")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val contentArr = step.getAsJsonArray("content") ?: continue
                for (blockEl in contentArr) {
                    if (!blockEl.isJsonObject) continue
                    val block = blockEl.asJsonObject
                    val blockType = block.get("type")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    val text = block.get("text")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    if (text.isNotBlank() && (blockType.isEmpty() || blockType == "text")) {
                        if (stepType == "model_output") preferred.append(text).append('\n')
                        anyStepText.append(text).append('\n')
                    }
                }
            }
            val result = preferred.toString().trim().ifEmpty { anyStepText.toString().trim() }
            if (result.isNotEmpty()) return result
        }

        // 2. Legacy schema: outputs[] -> text
        val outputs = root.getAsJsonArray("outputs")
        if (outputs != null && outputs.size() > 0) {
            val sb = StringBuilder()
            for (outEl in outputs) {
                if (!outEl.isJsonObject) continue
                val outObj = outEl.asJsonObject
                val outType = outObj.get("type")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val text = outObj.get("text")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                if (text.isNotBlank() && (outType.isEmpty() || outType == "text")) {
                    sb.append(text).append('\n')
                }
            }
            val result = sb.toString().trim()
            if (result.isNotEmpty()) return result
        }

        // 3. Direct output_text fallback
        return root.get("output_text")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
    }

    private fun buildPrompt(mode: ScanMode): String {
        val baseSchema = """
            Return ONLY a valid JSON array (no markdown, no explanation) of objects with exact keys:
            - "term": English word or short phrase (lowercase, no numbering)
            - "definition": concise natural Vietnamese meaning
            - "phonetic": IPA pronunciation (e.g. "/ˈkɒf.i mʌɡ/") or ""
            - "wordType": one of "noun", "verb", "adj", "adv", "phrase"
        """.trimIndent()

        return when (mode) {
            ScanMode.OBJECT -> """
                You are an English vocabulary assistant. Identify up to 10 distinct, specific physical objects visible in this image (avoid generic words like "object", "product", "material", "thing", "background").
                $baseSchema
            """.trimIndent()

            ScanMode.OCR -> """
                You are an English vocabulary assistant. Extract up to 30 English vocabulary words or English-Vietnamese pairs from this document, book page, table, or handwritten note. Keep Vietnamese diacritics accurate. If only English words appear, provide accurate Vietnamese definitions.
                $baseSchema
            """.trimIndent()

            ScanMode.AUTO -> """
                You are an English vocabulary assistant.
                - If this image is a document, book, vocabulary list, or handwritten note with readable words, extract up to 30 English vocabulary items (and keep/translate their Vietnamese meanings accurately).
                - Otherwise, identify up to 10 distinct, specific physical objects visible in the image (avoid generic words like "object", "product", "material", "thing").
                $baseSchema
            """.trimIndent()
        }
    }

    private fun buildInteractionsBody(prompt: String, jpegBase64: String): String {
        val textInput = JsonObject().apply {
            addProperty("type", "text")
            addProperty("text", prompt)
        }
        val imageInput = JsonObject().apply {
            addProperty("type", "image")
            addProperty("mime_type", "image/jpeg")
            addProperty("data", jpegBase64)
        }
        val inputArray = JsonArray().apply {
            add(textInput)
            add(imageInput)
        }
        return JsonObject().apply {
            addProperty("model", INTERACTIONS_MODEL)
            add("input", inputArray)
        }.toString()
    }

    private fun buildGenerateContentBody(prompt: String, jpegBase64: String): String {
        val inlineData = JsonObject().apply {
            addProperty("mime_type", "image/jpeg")
            addProperty("data", jpegBase64)
        }
        val imagePart = JsonObject().apply { add("inline_data", inlineData) }
        val textPart = JsonObject().apply { addProperty("text", prompt) }

        val parts = JsonArray().apply {
            add(textPart)
            add(imagePart)
        }
        val content = JsonObject().apply { add("parts", parts) }
        val contents = JsonArray().apply { add(content) }

        val genConfig = JsonObject().apply {
            addProperty("responseMimeType", "application/json")
            addProperty("temperature", 0.2)
        }

        return JsonObject().apply {
            add("contents", contents)
            add("generationConfig", genConfig)
        }.toString()
    }

    private fun encodeBitmapToBase64(bitmap: Bitmap): String {
        val maxDim = 1024
        val longest = max(bitmap.width, bitmap.height)
        val scaled = if (longest > maxDim) {
            val ratio = maxDim.toFloat() / longest.toFloat()
            val w = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
            val h = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, w, h, true)
        } else {
            bitmap
        }

        val out = ByteArrayOutputStream()
        try {
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    fun parseGeminiJson(rawText: String, mode: ScanMode): List<ScannedVocabCandidate> {
        var cleaned = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        if (cleaned.isEmpty()) return emptyList()

        val firstBracket = cleaned.indexOf('[')
        val lastBracket = cleaned.lastIndexOf(']')
        val firstBrace = cleaned.indexOf('{')
        if (firstBracket >= 0 && lastBracket > firstBracket && (firstBrace < 0 || firstBracket < firstBrace)) {
            cleaned = cleaned.substring(firstBracket, lastBracket + 1)
        }

        val element = try {
            JsonParser.parseString(cleaned)
        } catch (_: Exception) {
            return emptyList()
        }

        val array: JsonArray = when {
            element.isJsonArray -> element.asJsonArray
            element.isJsonObject -> {
                val obj = element.asJsonObject
                obj.getAsJsonArray("items")
                    ?: obj.getAsJsonArray("words")
                    ?: obj.getAsJsonArray("vocabulary")
                    ?: obj.getAsJsonArray("data")
                    ?: return emptyList()
            }
            else -> return emptyList()
        }

        val results = mutableListOf<ScannedVocabCandidate>()
        val seen = mutableSetOf<String>()
        for (item in array) {
            if (!item.isJsonObject) continue
            val obj = item.asJsonObject
            val term = obj.get("term")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (term.length < 2) continue
            val key = term.lowercase(Locale.US)
            if (!seen.add(key)) continue

            val definition = obj.get("definition")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val phonetic = obj.get("phonetic")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val wordType = obj.get("wordType")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()

            results.add(
                ScannedVocabCandidate(
                    term = term,
                    definition = definition,
                    phonetic = phonetic,
                    wordType = wordType.ifBlank { if (mode == ScanMode.OBJECT) "noun" else "" },
                    confidence = null,
                    source = "GEMINI"
                )
            )
            if (results.size >= 30) break
        }
        return results
    }
}
