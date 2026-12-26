package com.example.laptrinhungdungdidong.utils

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * 3-tier English pronunciation helper:
 * 1. Real native speaker MP3 from Free Dictionary API (for single words).
 * 2. Neural-sounding Google Translate TTS MP3 (for phrases or missing dictionary entries).
 * 3. Best local Android TextToSpeech voice (offline fallback, selecting highest-quality US/UK voice).
 */
class TtsHelper(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cacheDir = File(appContext.cacheDir, "tts_audio_cache").apply { mkdirs() }
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var tts: TextToSpeech? = TextToSpeech(appContext, this)
    private var isReady = false
    private var pendingSpeak: Pair<String, Boolean>? = null
    private var mediaPlayer: MediaPlayer? = null
    private var currentJob: Job? = null

    fun getAccent(): String {
        val saved = prefs.getString(KEY_ACCENT, ACCENT_US)
        return if (saved == ACCENT_UK) ACCENT_UK else ACCENT_US
    }

    fun setAccent(accent: String) {
        val normalized = if (accent.equals(ACCENT_UK, ignoreCase = true)) ACCENT_UK else ACCENT_US
        prefs.edit().putString(KEY_ACCENT, normalized).apply()
        if (isReady) {
            applyBestVoiceForAccent(normalized)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isReady = applyBestVoiceForAccent(getAccent())
            if (isReady) {
                tts?.setSpeechRate(0.95f)
                tts?.setPitch(1.0f)
                pendingSpeak?.let { (text, slow) ->
                    pendingSpeak = null
                    speakWithOfflineTts(text, slow)
                }
            } else {
                Log.w(TAG, "English language not supported by TTS engine.")
            }
        } else {
            Log.e(TAG, "Failed to initialize TTS engine, status: $status")
        }
    }

    private fun applyBestVoiceForAccent(accent: String): Boolean {
        val engine = tts ?: return false
        val targetLocale = if (accent == ACCENT_UK) Locale.UK else Locale.US
        val result = engine.setLanguage(targetLocale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            val fallback = engine.setLanguage(Locale.ENGLISH)
            if (fallback == TextToSpeech.LANG_MISSING_DATA || fallback == TextToSpeech.LANG_NOT_SUPPORTED) {
                return false
            }
        }

        try {
            val voices = engine.voices
            if (!voices.isNullOrEmpty()) {
                val matching = voices.filter { voice ->
                    voice.locale.language.equals("en", ignoreCase = true) &&
                        voice.locale.country.equals(targetLocale.country, ignoreCase = true)
                }.ifEmpty {
                    voices.filter { it.locale.language.equals("en", ignoreCase = true) }
                }

                val bestVoice = matching
                    .sortedWith(
                        compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                            .thenByDescending { it.quality }
                    )
                    .firstOrNull()

                if (bestVoice != null) {
                    engine.voice = bestVoice
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to select specific voice: ${e.message}")
        }
        return true
    }

    fun speak(text: String, slow: Boolean = false) {
        val cleanText = text.trim()
            .replace(Regex("[:;,.!?]+$"), "")
            .trim()
        if (cleanText.isBlank()) return

        currentJob?.cancel()
        stopCurrentAudio()

        val accent = getAccent()
        val cachedFile = File(cacheDir, buildCacheFileName(cleanText, accent))
        if (cachedFile.exists() && cachedFile.length() > MIN_AUDIO_BYTES) {
            if (playAudioFile(cachedFile, slow, cleanText)) return
        }

        currentJob = scope.launch {
            val downloadedFile = withContext(Dispatchers.IO) {
                fetchAndCacheAudio(cleanText, accent, cachedFile)
            }
            if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > MIN_AUDIO_BYTES) {
                if (!playAudioFile(downloadedFile, slow, cleanText)) {
                    speakWithOfflineTts(cleanText, slow)
                }
            } else {
                speakWithOfflineTts(cleanText, slow)
            }
        }
    }

    private fun fetchAndCacheAudio(cleanText: String, accent: String, targetFile: File): File? {
        // Tier 1: Real native speaker audio from Free Dictionary API (single words)
        if (!cleanText.contains(' ')) {
            val dictUrl = fetchDictionaryAudioUrl(cleanText, accent)
            if (dictUrl != null && downloadToFile(dictUrl, targetFile)) {
                return targetFile
            }
        }

        // Tier 2: Google Translate Neural TTS
        val tl = if (accent == ACCENT_UK) "en-GB" else "en-US"
        val encoded = URLEncoder.encode(cleanText, "UTF-8")
        val gttsUrl = "https://translate.googleapis.com/translate_tts?ie=UTF-8&client=gtx&tl=$tl&q=$encoded"
        if (downloadToFile(gttsUrl, targetFile)) {
            return targetFile
        }
        return null
    }

    private fun fetchDictionaryAudioUrl(word: String, accent: String): String? {
        return try {
            val encoded = URLEncoder.encode(word.lowercase(Locale.US), "UTF-8")
            val conn = (URL("https://api.dictionaryapi.dev/api/v2/entries/en/$encoded").openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 3000
            }
            try {
                if (conn.responseCode != 200) return null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val entries = JSONArray(body)
                val audioUrls = mutableListOf<String>()
                for (i in 0 until entries.length()) {
                    val entry = entries.getJSONObject(i)
                    val phonetics = entry.optJSONArray("phonetics") ?: continue
                    for (j in 0 until phonetics.length()) {
                        val audio = phonetics.getJSONObject(j).optString("audio", "").trim()
                        if (audio.isNotEmpty()) {
                            audioUrls.add(audio)
                        }
                    }
                }
                pickBestAudioUrl(audioUrls, accent)
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadToFile(urlStr: String, targetFile: File): Boolean {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 3000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile)")
            }
            try {
                if (conn.responseCode != 200) return false
                val contentType = conn.contentType?.lowercase(Locale.US).orEmpty()
                if (contentType.contains("text/html")) return false

                conn.inputStream.use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                if (tempFile.length() <= MIN_AUDIO_BYTES) {
                    tempFile.delete()
                    return false
                }
                if (targetFile.exists()) targetFile.delete()
                tempFile.renameTo(targetFile)
            } finally {
                conn.disconnect()
            }
        } catch (e: CancellationException) {
            tempFile.delete()
            throw e
        } catch (_: Exception) {
            tempFile.delete()
            false
        }
    }

    private fun playAudioFile(file: File, slow: Boolean, fallbackText: String): Boolean {
        stopCurrentAudio()
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            player.setDataSource(file.absolutePath)
            player.prepare()
            if (slow) {
                try {
                    player.playbackParams = player.playbackParams.setSpeed(0.75f)
                } catch (_: Exception) {
                }
            }
            player.setOnCompletionListener { mp ->
                if (mediaPlayer === mp) mediaPlayer = null
                try { mp.release() } catch (_: Exception) {}
            }
            player.setOnErrorListener { mp, _, _ ->
                if (mediaPlayer === mp) mediaPlayer = null
                try { mp.release() } catch (_: Exception) {}
                speakWithOfflineTts(fallbackText, slow)
                true
            }
            mediaPlayer = player
            player.start()
            true
        } catch (_: Exception) {
            try { player.release() } catch (_: Exception) {}
            false
        }
    }

    private fun speakWithOfflineTts(cleanText: String, slow: Boolean) {
        if (!isReady) {
            pendingSpeak = cleanText to slow
            return
        }
        try {
            tts?.setSpeechRate(if (slow) 0.72f else 0.95f)
            tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "tts_word_${System.currentTimeMillis()}")
        } catch (e: Exception) {
            Log.e(TAG, "Error speaking text: ${e.message}")
        }
    }

    private fun stopCurrentAudio() {
        val mp = mediaPlayer
        mediaPlayer = null
        try { mp?.stop() } catch (_: Exception) {}
        try { mp?.release() } catch (_: Exception) {}
        try { tts?.stop() } catch (_: Exception) {}
    }

    fun shutdown() {
        currentJob?.cancel()
        scope.cancel()
        stopCurrentAudio()
        try {
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = null
        isReady = false
    }

    companion object {
        private const val TAG = "TtsHelper"
        private const val PREFS_NAME = "tts_prefs"
        private const val KEY_ACCENT = "tts_accent"
        private const val MIN_AUDIO_BYTES = 500L

        const val ACCENT_US = "US"
        const val ACCENT_UK = "UK"

        fun pickBestAudioUrl(urls: List<String>, accent: String): String? {
            val normalized = urls.mapNotNull { raw ->
                val trimmed = raw.trim()
                when {
                    trimmed.isEmpty() -> null
                    trimmed.startsWith("//") -> "https:$trimmed"
                    else -> trimmed
                }
            }
            if (normalized.isEmpty()) return null

            val markers = if (accent.equals(ACCENT_UK, ignoreCase = true)) {
                listOf("-uk", "_uk", "-gb", "_gb", "uk.mp3", "gb.mp3")
            } else {
                listOf("-us", "_us", "us.mp3")
            }

            return normalized.firstOrNull { url ->
                val lower = url.lowercase(Locale.US)
                markers.any { lower.contains(it) }
            } ?: normalized.first()
        }

        fun buildCacheFileName(text: String, accent: String): String {
            val prefix = if (accent.equals(ACCENT_UK, ignoreCase = true)) "uk" else "us"
            val slug = text.trim()
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .ifEmpty { "word" }
                .take(48)
            return "${prefix}_${slug}.mp3"
        }
    }
}
