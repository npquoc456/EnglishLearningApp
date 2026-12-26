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
 * Cloud Vision AI client supporting:
 * - OpenRouter (`sk-or-...` keys via `openrouter/free` multimodal router)
 * - Google Gemini (`AQ...` / `AIza...` keys via Interactions API Flash rotation + generateContent fallback)
 */
object GeminiVisionScanner {

    private const val PREFS_NAME = "gemini_prefs"
    private const val KEY_API = "gemini_api_key"
    private const val KEY_CUSTOM_BASE_URL = "custom_base_url"
    private const val KEY_CUSTOM_MODEL = "custom_model"
    private const val DEFAULT_9ROUTER_MODEL = "gpt-4o-mini"
    private const val INTERACTIONS_URL = "https://generativelanguage.googleapis.com/v1beta/interactions"
    private const val OPENROUTER_URL = "https://openrouter.ai/api/v1/chat/completions"
    private const val OPENROUTER_MODEL = "openrouter/free"
    private val GEMINI_INTERACTION_MODELS = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.6-flash",
        "gemini-3.8-flash",
        "gemini-4-hydrogen"
    )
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

    fun getCustomBaseUrl(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val userUrl = prefs.getString(KEY_CUSTOM_BASE_URL, null)?.trim().orEmpty()
        return userUrl.ifEmpty { BuildConfig.CUSTOM_AI_BASE_URL.trim() }
    }

    fun getCustomModel(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val userModel = prefs.getString(KEY_CUSTOM_MODEL, null)?.trim().orEmpty()
        return userModel.ifEmpty { BuildConfig.CUSTOM_AI_MODEL.trim() }
    }

    fun saveConfig(context: Context, apiKey: String, baseUrl: String, model: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        val cleanKey = apiKey.replace(Regex("\\s+"), "")
        val cleanUrl = baseUrl.trim()
        val cleanModel = model.trim()

        if (cleanKey.isEmpty()) editor.remove(KEY_API) else editor.putString(KEY_API, cleanKey)
        if (cleanUrl.isEmpty()) editor.remove(KEY_CUSTOM_BASE_URL) else editor.putString(KEY_CUSTOM_BASE_URL, cleanUrl)
        if (cleanModel.isEmpty()) editor.remove(KEY_CUSTOM_MODEL) else editor.putString(KEY_CUSTOM_MODEL, cleanModel)
        editor.apply()
    }

    fun hasApiKey(context: Context): Boolean =
        getCustomBaseUrl(context).isNotBlank() || getApiKey(context).isNotBlank()

    fun isOpenRouterKey(apiKey: String): Boolean =
        apiKey.trim().startsWith("sk-or-", ignoreCase = true)

    fun getProviderName(context: Context): String {
        val baseUrl = getCustomBaseUrl(context)
        val key = getApiKey(context)
        return when {
            baseUrl.isNotBlank() -> "9Router AI"
            key.isBlank() -> "AI Offline"
            isOpenRouterKey(key) -> "OpenRouter AI"
            else -> "Gemini AI"
        }
    }

    fun buildChatCompletionsUrl(rawBaseUrl: String): String {
        val trimmed = rawBaseUrl.trim().trimEnd('/')
        return when {
            trimmed.endsWith("/chat/completions", ignoreCase = true) -> trimmed
            trimmed.endsWith("/v1", ignoreCase = true) -> "$trimmed/chat/completions"
            else -> "$trimmed/v1/chat/completions"
        }
    }

    suspend fun scanBitmap(
        context: Context,
        bitmap: Bitmap,
        mode: ScanMode
    ): Result<List<ScannedVocabCandidate>> = withContext(Dispatchers.IO) {
        val customBaseUrl = getCustomBaseUrl(context)
        val apiKey = getApiKey(context)
        if (customBaseUrl.isBlank() && apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Chưa cấu hình API Key"))
        }

        val jpegBase64 = encodeBitmapToBase64(bitmap, mode)
        val prompt = buildPrompt(mode)

        if (customBaseUrl.isNotBlank()) {
            val endpoint = buildChatCompletionsUrl(customBaseUrl)
            val configuredModel = getCustomModel(context)
            val initialModel = configuredModel.ifBlank {
                discoverNineRouterModel(customBaseUrl, apiKey) ?: DEFAULT_9ROUTER_MODEL
            }
            val res = callOpenAiCompatibleApi(
                endpointUrl = endpoint,
                apiKey = apiKey,
                model = initialModel,
                prompt = prompt,
                jpegBase64 = jpegBase64,
                mode = mode,
                source = "9ROUTER",
                addOpenRouterHeaders = false
            )
            if (res.isSuccess) return@withContext res

            val err = res.exceptionOrNull()?.message.orEmpty()
            if (err.contains("HTTP 400") || err.contains("HTTP 404")) {
                val discovered = discoverNineRouterModel(customBaseUrl, apiKey)
                if (!discovered.isNullOrBlank() && discovered != initialModel) {
                    return@withContext callOpenAiCompatibleApi(
                        endpointUrl = endpoint,
                        apiKey = apiKey,
                        model = discovered,
                        prompt = prompt,
                        jpegBase64 = jpegBase64,
                        mode = mode,
                        source = "9ROUTER",
                        addOpenRouterHeaders = false
                    )
                }
            }
            return@withContext res
        }

        if (isOpenRouterKey(apiKey)) {
            return@withContext callOpenAiCompatibleApi(
                endpointUrl = OPENROUTER_URL,
                apiKey = apiKey,
                model = OPENROUTER_MODEL,
                prompt = prompt,
                jpegBase64 = jpegBase64,
                mode = mode,
                source = "OPENROUTER",
                addOpenRouterHeaders = true
            )
        }

        var lastError: Result<List<ScannedVocabCandidate>> =
            Result.failure(IllegalStateException("Không gọi được Gemini"))

        for (model in GEMINI_INTERACTION_MODELS) {
            var res = callInteractionsApi(model, apiKey, prompt, jpegBase64, mode, includeGenConfig = true)
            if (res.isSuccess) return@withContext res

            val err = res.exceptionOrNull()?.message.orEmpty()
            if (err.contains("HTTP 400")) {
                res = callInteractionsApi(model, apiKey, prompt, jpegBase64, mode, includeGenConfig = false)
                if (res.isSuccess) return@withContext res
            }
            lastError = res

            val retryable = err.contains("HTTP 404") || err.contains("HTTP 429") ||
                err.contains("HTTP 503") || err.contains("HTTP 400")
            if (!retryable) break
        }

        val err = lastError.exceptionOrNull()?.message.orEmpty()
        if (err.contains("HTTP 404") || err.contains("HTTP 400") || err.contains("HTTP 403") || err.contains("HTTP 429")) {
            val fallbackRes = callGenerateContentFallback(apiKey, prompt, jpegBase64, mode)
            if (fallbackRes.isSuccess) return@withContext fallbackRes
        }
        lastError
    }

    private fun discoverNineRouterModel(rawBaseUrl: String, apiKey: String): String? {
        val base = rawBaseUrl.trim().trimEnd('/')
        val modelsUrl = when {
            base.endsWith("/chat/completions", ignoreCase = true) ->
                base.removeSuffix("/chat/completions") + "/models"
            base.endsWith("/v1", ignoreCase = true) -> "$base/models"
            else -> "$base/v1/models"
        }
        val builder = Request.Builder().url(modelsUrl).get()
        if (apiKey.isNotBlank()) {
            builder.addHeader("Authorization", "Bearer $apiKey")
        }
        return try {
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty()
                val data = JsonParser.parseString(body).asJsonObject.getAsJsonArray("data") ?: return null
                val ids = data.mapNotNull { el ->
                    el.takeIf { it.isJsonObject }?.asJsonObject?.get("id")?.takeIf { !it.isJsonNull }?.asString?.trim()
                }.filter { it.isNotEmpty() }
                if (ids.isEmpty()) return null
                ids.firstOrNull { it.contains("gpt-4o", ignoreCase = true) }
                    ?: ids.firstOrNull { it.contains("gpt-5", ignoreCase = true) }
                    ?: ids.firstOrNull { it.contains("chatgpt", ignoreCase = true) }
                    ?: ids.firstOrNull { it.startsWith("cx/", ignoreCase = true) }
                    ?: ids.first()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun callOpenAiCompatibleApi(
        endpointUrl: String,
        apiKey: String,
        model: String,
        prompt: String,
        jpegBase64: String,
        mode: ScanMode,
        source: String,
        addOpenRouterHeaders: Boolean
    ): Result<List<ScannedVocabCandidate>> {
        val bodyJson = buildOpenAiCompatibleBody(model, prompt, jpegBase64)
        val builder = Request.Builder()
            .url(endpointUrl)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (apiKey.isNotBlank()) {
            builder.addHeader("Authorization", "Bearer $apiKey")
        }
        if (addOpenRouterHeaders) {
            builder.addHeader("HTTP-Referer", "https://flashcardvn.app")
            builder.addHeader("X-Title", "Flashcard VN")
        }
        val request = builder.build()

        return try {
            client.newCall(request).execute().use { response ->
                val respBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException(formatHttpError(response.code, respBody)))
                }
                val text = extractOpenRouterText(respBody)
                if (text.isBlank()) {
                    return Result.failure(IllegalStateException("$source không trả về kết quả"))
                }
                val parsed = parseGeminiJson(text, mode, source = source)
                if (parsed.isEmpty()) {
                    Result.failure(IllegalStateException("Không đọc được JSON từ $source"))
                } else {
                    Result.success(parsed)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun callInteractionsApi(
        model: String,
        apiKey: String,
        prompt: String,
        jpegBase64: String,
        mode: ScanMode,
        includeGenConfig: Boolean
    ): Result<List<ScannedVocabCandidate>> {
        val bodyJson = buildInteractionsBody(model, prompt, jpegBase64, includeGenConfig)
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

    fun extractOpenRouterText(respBody: String): String {
        val root = try {
            JsonParser.parseString(respBody).asJsonObject
        } catch (_: Exception) {
            return ""
        }
        val message = root.getAsJsonArray("choices")
            ?.firstOrNull()
            ?.asJsonObject
            ?.getAsJsonObject("message")
            ?: return ""

        val contentEl = message.get("content") ?: return ""
        if (contentEl.isJsonPrimitive) {
            return contentEl.asString.trim()
        }
        if (contentEl.isJsonArray) {
            val sb = StringBuilder()
            for (el in contentEl.asJsonArray) {
                if (!el.isJsonObject) continue
                val obj = el.asJsonObject
                val text = obj.get("text")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                if (text.isNotBlank()) sb.append(text).append('\n')
            }
            return sb.toString().trim()
        }
        return ""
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
            Output ONLY a JSON array: [{"term":"english","definition":"nghĩa tiếng Việt","phonetic":"IPA","wordType":"noun|verb|adj|adv|phrase"}]. No markdown.
        """.trimIndent()

        return when (mode) {
            ScanMode.OBJECT -> """
                Identify up to 6 main specific objects in this image (no generic words like object, product, material, thing).
                $baseSchema
            """.trimIndent()

            ScanMode.OCR -> """
                Extract up to 15 English vocabulary words or English-Vietnamese pairs from this image; translate English-only words to concise Vietnamese.
                $baseSchema
            """.trimIndent()

            ScanMode.AUTO -> """
                If readable vocabulary text/book appears, extract up to 15 English-Vietnamese pairs; otherwise identify up to 6 specific physical objects.
                $baseSchema
            """.trimIndent()
        }
    }

    private fun buildOpenAiCompatibleBody(model: String, prompt: String, jpegBase64: String): String {
        val textPart = JsonObject().apply {
            addProperty("type", "text")
            addProperty("text", prompt)
        }
        val imageUrlObj = JsonObject().apply {
            addProperty("url", "data:image/jpeg;base64,$jpegBase64")
        }
        val imagePart = JsonObject().apply {
            addProperty("type", "image_url")
            add("image_url", imageUrlObj)
        }
        val contentArray = JsonArray().apply {
            add(textPart)
            add(imagePart)
        }
        val messageObj = JsonObject().apply {
            addProperty("role", "user")
            add("content", contentArray)
        }
        val messages = JsonArray().apply { add(messageObj) }

        return JsonObject().apply {
            addProperty("model", model)
            addProperty("temperature", 0.1)
            addProperty("max_tokens", 1024)
            add("messages", messages)
        }.toString()
    }

    private fun buildInteractionsBody(
        model: String,
        prompt: String,
        jpegBase64: String,
        includeGenConfig: Boolean
    ): String {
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
            addProperty("model", model)
            add("input", inputArray)
            if (includeGenConfig) {
                add("generation_config", JsonObject().apply {
                    addProperty("thinking_level", "low")
                    addProperty("temperature", 0.1)
                    addProperty("max_output_tokens", 1024)
                })
            }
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

    private fun encodeBitmapToBase64(bitmap: Bitmap, mode: ScanMode): String {
        val maxDim = if (mode == ScanMode.OBJECT) 512 else 800
        val quality = if (mode == ScanMode.OBJECT) 68 else 72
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
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    fun parseGeminiJson(
        rawText: String,
        mode: ScanMode,
        source: String = "GEMINI"
    ): List<ScannedVocabCandidate> {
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
                    source = source
                )
            )
            if (results.size >= 30) break
        }
        return results
    }
}
