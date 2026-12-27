package com.example.laptrinhungdungdidong.data.learning

import android.content.Context
import com.example.laptrinhungdungdidong.data.session.SessionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Actual learning records are isolated by account, including a separate demo account. */
class LearningStore(context: Context,
    private val sendPending: suspend (Context, String, JSONObject, String) -> Unit = { app, path, body, account ->
        LearningApi.request(app, "POST", path, body, expectedAccount = account)
        Unit
    }
) {
    private val context = context.applicationContext
    private val session = SessionManager(this.context)
    private val account = accountKey(this.context)
    private val prefs = this.context.getSharedPreferences("learning_$account", Context.MODE_PRIVATE)
    private var activeItems = JSONArray()
    private var activeDeckId = -1L
    private var activeDeckTitle = ""
    private var activeEventId = UUID.randomUUID().toString()

    companion object {
        private const val FLASHCARD_PATH = "analytics/flashcard-sessions"
        private const val REVIEWS_PER_SESSION = 100
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val syncMutex = Mutex()
        fun accountKey(context: Context): String {
            val session = SessionManager(context)
            return if (session.isDemoMode()) "demo" else "user_${session.getUser()?.id ?: "guest"}"
        }
    }

    private fun read(key: String): JSONArray = try {
        JSONArray(prefs.getString(key, "[]"))
    } catch (_: Exception) { JSONArray() }

    private fun appendValue(old: JSONArray, value: JSONObject, limit: Int? = null): JSONArray {
        val eventId = value.optString("eventId")
        if (eventId.isNotEmpty() && (0 until old.length()).any { old.getJSONObject(it).optString("eventId") == eventId }) return old
        val kept = JSONArray()
        val start = if (limit == null) 0 else (old.length() - limit + 1).coerceAtLeast(0)
        for (i in start until old.length()) kept.put(old.get(i))
        kept.put(value)
        return kept
    }

    private fun append(key: String, value: JSONObject, limit: Int = 200) {
        synchronized(LearningStore::class.java) {
            val kept = appendValue(read(key), value, if (key == "pending") null else limit)
            prefs.edit().putString(key, kept.toString()).apply()
        }
    }

    /** Stable split IDs also make recovery safe after a request succeeded but its acknowledgement was lost. */
    private fun flashcardBatches(body: JSONObject): List<JSONObject> {
        val items = body.optJSONArray("items") ?: return listOf(body)
        if (items.length() <= REVIEWS_PER_SESSION) return listOf(body)
        val sourceId = body.optString("eventId").ifBlank { body.toString() }
        return (0 until items.length() step REVIEWS_PER_SESSION).map { start ->
            val batchItems = JSONArray()
            for (i in start until minOf(start + REVIEWS_PER_SESSION, items.length())) batchItems.put(items.get(i))
            val batchId = UUID.nameUUIDFromBytes("$sourceId:flashcard-batch:${start / REVIEWS_PER_SESSION}"
                .toByteArray(Charsets.UTF_8)).toString()
            JSONObject(body.toString()).put("eventId", batchId).put("items", batchItems)
        }
    }

    private fun pendingFlashcard(body: JSONObject) = JSONObject().put("eventId", body.getString("eventId"))
        .put("path", FLASHCARD_PATH).put("body", body)

    /** Upgrade old oversized records before one rejected request can block the upload queue. Caller holds the store lock. */
    private fun normalizeLegacyBatches() {
        val oldSessions = read("flashcardSessions")
        val oldPending = read("pending")
        var sessions = JSONArray()
        for (i in 0 until oldSessions.length()) {
            flashcardBatches(oldSessions.getJSONObject(i)).forEach { sessions = appendValue(sessions, it, 20) }
        }
        var pending = JSONArray()
        for (i in 0 until oldPending.length()) {
            val item = oldPending.getJSONObject(i)
            if (item.optString("path") == FLASHCARD_PATH) {
                flashcardBatches(item.getJSONObject("body")).forEach { pending = appendValue(pending, pendingFlashcard(it)) }
            } else pending = appendValue(pending, item)
        }
        if (sessions.toString() != oldSessions.toString() || pending.toString() != oldPending.toString()) {
            prefs.edit().putString("flashcardSessions", sessions.toString())
                .putString("pending", pending.toString()).commit()
        }
    }

    /** Local history, its outbox entries and active-session removal are one durable checkpoint. */
    private fun saveFlashcardBatches(bodies: List<JSONObject>) {
        var sessions = read("flashcardSessions")
        var pending = read("pending")
        val demo = account == "demo"
        bodies.forEach { body ->
            sessions = appendValue(sessions, body, 20)
            if (!demo) pending = appendValue(pending, pendingFlashcard(body))
        }
        prefs.edit().putString("flashcardSessions", sessions.toString())
            .putString("pending", pending.toString()).remove("activeSession")
            .putString("syncStatus", if (demo) "Demo: lưu trên thiết bị" else "Đã lưu trên máy, đang chờ đồng bộ")
            .commit()
    }

    fun recordExercise(type: String, score: Int, total: Int, durationSeconds: Int) {
        if (total <= 0) return
        val body = JSONObject().put("eventId", UUID.randomUUID().toString())
            .put("exerciseType", when (type.lowercase()) {
                "quiz" -> "Quiz"; "fill_blank" -> "FillBlank"; "listening" -> "Listening"
                "speaking" -> "Speaking"; else -> "Writing"
            }).put("score", score.coerceIn(0, total)).put("total", total)
            .put("durationSeconds", durationSeconds.coerceAtLeast(0)).put("createdAt", System.currentTimeMillis())
        append("exercises", body)
        if (type != "ai_writing") enqueue("attempts", body)
    }

    fun beginFlashcardSession(deckId: Long, title: String) {
        // Recover completed answers if Android killed an earlier study screen before Back was pressed.
        synchronized(LearningStore::class.java) {
            normalizeLegacyBatches()
            val abandoned = try { JSONObject(prefs.getString("activeSession", "{}")) } catch (_: Exception) { JSONObject() }
            if ((abandoned.optJSONArray("items")?.length() ?: 0) > 0) {
                saveFlashcardBatches(flashcardBatches(abandoned))
            } else prefs.edit().remove("activeSession").apply()
            activeEventId = UUID.randomUUID().toString()
            activeDeckId = deckId; activeDeckTitle = title; activeItems = JSONArray()
        }
        scope.launch { syncPending() }
    }

    fun recordFlashcard(word: String, correct: Boolean, decisionMs: Long) {
        if (word.isBlank()) return
        var checkpoint = false
        synchronized(LearningStore::class.java) {
            activeItems.put(JSONObject().put("word", word.trim()).put("isCorrect", correct)
                .put("responseTimeMs", decisionMs.coerceIn(50L, 300_000L)))
            if (activeItems.length() == REVIEWS_PER_SESSION) {
                saveFlashcardBatches(listOf(activeSession()))
                activeItems = JSONArray()
                activeEventId = UUID.randomUUID().toString()
                checkpoint = true
            } else prefs.edit().putString("activeSession", activeSession().toString()).apply()
        }
        if (checkpoint) scope.launch { syncPending() }
    }

    private fun activeSession() = JSONObject().put("eventId", activeEventId)
        .put("items", activeItems).put("deckId", activeDeckId).put("deckTitle", activeDeckTitle)
        .put("createdAt", System.currentTimeMillis())

    fun finishFlashcardSession() {
        synchronized(LearningStore::class.java) {
            if (activeItems.length() == 0) return
            saveFlashcardBatches(listOf(activeSession()))
            activeItems = JSONArray()
            activeEventId = UUID.randomUUID().toString()
        }
        scope.launch { syncPending() }
    }

    private fun enqueue(path: String, body: JSONObject) {
        if (account == "demo") { prefs.edit().putString("syncStatus", "Demo: lưu trên thiết bị").apply(); return }
        append("pending", JSONObject().put("eventId", body.getString("eventId")).put("path", path).put("body", body), 1000)
        prefs.edit().putString("syncStatus", "Đã lưu trên máy, đang chờ đồng bộ").apply()
        scope.launch { syncPending() }
    }

    suspend fun syncPending() = syncMutex.withLock {
        synchronized(LearningStore::class.java) { normalizeLegacyBatches() }
        while (true) {
            if (session.isDemoMode() || !session.isLoggedIn() || accountKey(context) != account) {
                if (read("pending").length() > 0) prefs.edit().putString("syncStatus",
                    "Đã lưu trên máy; đăng nhập lại tài khoản này để đồng bộ").apply()
                return@withLock
            }
            val pending = read("pending")
            if (pending.length() == 0) return@withLock
            val first = pending.getJSONObject(0)
            try {
                sendPending(context, first.getString("path"), first.getJSONObject("body"), account)
                synchronized(LearningStore::class.java) {
                    val latest = read("pending")
                    val rest = JSONArray()
                    val sentId = first.getJSONObject("body").optString("eventId")
                    for (i in 0 until latest.length()) {
                        val item = latest.getJSONObject(i)
                        if (item.getJSONObject("body").optString("eventId") != sentId) rest.put(item)
                    }
                    prefs.edit().putString("pending", rest.toString())
                        .putString("syncStatus", if (rest.length() == 0) "Đã đồng bộ" else "Đang đồng bộ").apply()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: LearningAccountChangedException) {
                prefs.edit().putString("syncStatus", "Đã lưu trên máy; đăng nhập lại tài khoản này để đồng bộ").apply()
                return@withLock
            }
            catch (_: Exception) {
                prefs.edit().putString("syncStatus", "Đã lưu trên máy; chưa kết nối được máy chủ").apply()
                return@withLock
            }
        }
    }

    fun syncStatus(): String = prefs.getString("syncStatus", if (session.isDemoMode()) "Demo: lưu trên thiết bị" else "Chưa có kết quả cần đồng bộ")!!
    fun sessions(): List<JSONObject> = read("flashcardSessions").let { list -> (0 until list.length()).map { list.getJSONObject(it) }.reversed() }
    fun exerciseCount(): Int = read("exercises").length()
    fun exerciseCorrect(): Int = read("exercises").let { list -> (0 until list.length()).sumOf { list.getJSONObject(it).optInt("score") } }
    fun cardCount(): Int = sessions().sumOf { it.optJSONArray("items")?.length() ?: 0 }

    data class WordStat(val word: String, val wrong: Int, val attempts: Int, val averageMs: Long, val deckId: Long)
    fun words(): List<WordStat> {
        val sessions = sessions().map { session ->
            val items = session.optJSONArray("items") ?: JSONArray()
            LearningStats.Session(session.optLong("deckId", -1L), (0 until items.length()).map { index ->
                val item = items.getJSONObject(index)
                LearningStats.Review(item.optString("word"), item.optBoolean("isCorrect"), item.optLong("responseTimeMs"))
            })
        }
        return LearningStats.words(sessions).map { WordStat(it.word, it.wrong, it.attempts, it.averageMs, it.deckId) }
    }

    fun weakWords(): List<WordStat> = words().filter { it.wrong > 0 }.sortedWith(compareByDescending<WordStat> { it.wrong }.thenByDescending { it.averageMs })
    fun slowWords(): List<WordStat> = words().sortedByDescending { it.averageMs }.take(10)
    fun weakTerms(): Set<String> = weakWords().map { it.word.lowercase() }.toSet()
    fun setFontScale(value: Float) { prefs.edit().putFloat("fontScale", value).apply() }
    fun fontScale(): Float = prefs.getFloat("fontScale", 1f)
}
