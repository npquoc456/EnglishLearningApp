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
 */
object GeminiVisionScanner {

    private const val PREFS_NAME = "gemini_prefs"
    private const val KEY_API = "gemini_api_key"
    private const val PRIMARY_MODEL = "gemini-2.5-flash"
    private const val FALLBACK_MODEL = "gemini-2.0-flash"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun getApiKey(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val userKey = prefs.getString(KEY_API, null)?.trim().orEmpty()
        return userKey.ifEmpty { BuildConfig.GEMINI_API_KEY.trim() }
    }

    fun saveApiKey(context: Context, key: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cleaned = key.trim()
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
        val bodyJson = buildRequestBody(prompt, jpegBase64)

        val primaryResult = callGeminiModel(PRIMARY_MODEL, apiKey, bodyJson, mode)
        if (primaryResult.isSuccess) return@withContext primaryResult

        val err = primaryResult.exceptionOrNull()?.message.orEmpty()
        if (err.contains("HTTP 404") || err.contains("HTTP 503")) {
            val fallbackResult = callGeminiModel(FALLBACK_MODEL, apiKey, bodyJson, mode)
            if (fallbackResult.isSuccess) return@withContext fallbackResult
        }
        primaryResult
    }

    private fun callGeminiModel(
        model: String,
        apiKey: String,
        bodyJson: String,
        mode: ScanMode
    ): Result<List<ScannedVocabCandidate>> {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val respBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("HTTP ${response.code}"))
                }
                val root = JsonParser.parseString(respBody).asJsonObject
                val candidates = root.getAsJsonArray("candidates")
                val text = candidates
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

    private fun buildPrompt(mode: ScanMode): String {
        val baseSchema = """
            Return ONLY a JSON array of objects with exact keys:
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

    private fun buildRequestBody(prompt: String, jpegBase64: String): String {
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
        val cleaned = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        if (cleaned.isEmpty()) return emptyList()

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
