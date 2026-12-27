package com.example.laptrinhungdungdidong.learning

import android.content.Context
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.models.UserResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@RunWith(AndroidJUnit4::class)
class LearningStoreBatchTest {
    companion object {
        private val accountIds = AtomicLong(9223372100L)
    }
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val userId = accountIds.incrementAndGet()
    private lateinit var sessionPrefs: SharedPreferences
    private lateinit var learningPrefs: SharedPreferences
    private lateinit var originalSession: Map<String, *>

    @Before fun prepareAccount() {
        sessionPrefs = context.getSharedPreferences("flashcard_session", Context.MODE_PRIVATE)
        originalSession = sessionPrefs.all.toMap()
        learningPrefs = context.getSharedPreferences("learning_user_$userId", Context.MODE_PRIVATE)
        learningPrefs.edit().clear().commit()
        val expires = System.currentTimeMillis() / 1000 + 3600
        val token = "header.${"{\"sub\":\"$userId\",\"exp\":$expires}".encodeUtf8().base64Url()}.signature"
        SessionManager(context).saveUser(UserResponse(userId, "Batch test", "batch@example.invalid", null, 0,
            null, null, 20, false, null, null, token))
    }

    @After fun restoreAccount() {
        context.deleteSharedPreferences("learning_user_$userId")
        val editor = sessionPrefs.edit().clear()
        originalSession.forEach { (key, value) ->
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
            }
        }
        editor.commit()
    }

    @Test fun fullCheckpointsAndFinalRemainderSaveEveryReviewOnce() = runBlocking {
        val sent = Collections.synchronizedList(mutableListOf<JSONObject>())
        val store = LearningStore(context) { _, _, body, _ -> sent.add(JSONObject(body.toString())); Unit }
        store.beginFlashcardSession(42L, "Long deck")
        for (i in 0 until 100) store.recordFlashcard("word-$i", i % 2 == 0, 750)
        assertEquals(1, store.sessions().size)
        assertEquals(100, store.cardCount())
        assertFalse(learningPrefs.contains("activeSession"))
        for (i in 100 until 250) store.recordFlashcard("word-$i", i % 2 == 0, 750)
        store.finishFlashcardSession()
        store.finishFlashcardSession()
        store.syncPending()

        val local = store.sessions()
        assertEquals(listOf(50, 100, 100), local.map { it.getJSONArray("items").length() })
        assertBatches(local, 250, 42L, "Long deck")
        assertBatches(sent.toList(), 250, 42L, "Long deck")
        assertEquals(local.map { it.getString("eventId") }.toSet(), sent.map { it.getString("eventId") }.toSet())
        assertEquals(0, JSONArray(learningPrefs.getString("pending", "[]")).length())
        assertFalse(learningPrefs.contains("activeSession"))
    }

    @Test fun interruptedRemainderRecoversOnceAndKeepsOriginalDeckMetadata() = runBlocking {
        val sent = Collections.synchronizedList(mutableListOf<JSONObject>())
        val sender: suspend (Context, String, JSONObject, String) -> Unit = { _, _, body, _ ->
            sent.add(JSONObject(body.toString())); Unit
        }
        val interrupted = LearningStore(context, sender)
        interrupted.beginFlashcardSession(42L, "Original deck")
        for (i in 0 until 137) interrupted.recordFlashcard("word-$i", true, 500)
        assertEquals(37, JSONObject(learningPrefs.getString("activeSession", "{}")).getJSONArray("items").length())

        val recovered = LearningStore(context, sender)
        recovered.beginFlashcardSession(43L, "Next deck")
        recovered.beginFlashcardSession(43L, "Next deck")
        recovered.recordFlashcard("next-word", false, 1000)
        recovered.finishFlashcardSession()
        recovered.syncPending()

        val original = recovered.sessions().filter { it.getLong("deckId") == 42L }
        assertEquals(listOf(37, 100), original.map { it.getJSONArray("items").length() })
        assertBatches(original, 137, 42L, "Original deck")
        assertEquals(3, sent.size)
        assertEquals(3, sent.map { it.getString("eventId") }.toSet().size)
        assertEquals(138, sent.sumOf { it.getJSONArray("items").length() })
        assertEquals(1, recovered.sessions().count { it.getLong("deckId") == 43L })
        assertFalse(learningPrefs.contains("activeSession"))
    }

    @Test fun legacyOversizedRecoveryAndLostAcknowledgementUseStableSafeBatchIds() = runBlocking {
        val items = JSONArray()
        for (i in 0 until 205) items.put(JSONObject().put("word", "word-$i")
            .put("isCorrect", true).put("responseTimeMs", 500))
        val legacyId = "legacy_" + "x".repeat(73)
        val legacy = JSONObject().put("eventId", legacyId).put("items", items)
            .put("deckId", 42L).put("deckTitle", "Legacy deck").put("createdAt", 1L)
        val pending = JSONArray().put(JSONObject().put("eventId", legacyId)
            .put("path", "analytics/flashcard-sessions").put("body", legacy))
            .put(JSONObject().put("eventId", "later-attempt").put("path", "attempts")
                .put("body", JSONObject().put("eventId", "later-attempt")))
        learningPrefs.edit().putString("activeSession", legacy.toString())
            .putString("flashcardSessions", JSONArray().put(legacy).toString())
            .putString("pending", pending.toString()).commit()

        val allowUploads = AtomicBoolean(false)
        val loseFirstAcknowledgement = AtomicBoolean(true)
        val accepted = Collections.synchronizedMap(linkedMapOf<String, JSONObject>())
        val requests = Collections.synchronizedList(mutableListOf<String>())
        val store = LearningStore(context) { _, path, body, _ ->
            if (!allowUploads.get()) throw IOException("Offline")
            val eventId = body.getString("eventId")
            requests.add(eventId)
            if (path == "analytics/flashcard-sessions") {
                if (body.getJSONArray("items").length() > 100) throw IOException("Oversized batch")
            }
            accepted.putIfAbsent(eventId, JSONObject(body.toString()))
            if (loseFirstAcknowledgement.getAndSet(false)) throw IOException("Response lost after save")
        }
        store.beginFlashcardSession(43L, "New deck")
        store.syncPending()
        val batchIds = store.sessions().map { it.getString("eventId") }.toSet()
        assertEquals(3, batchIds.size)
        assertTrue(batchIds.all { it.matches(Regex("[A-Za-z0-9_-]{1,80}")) })
        assertBatches(store.sessions(), 205, 42L, "Legacy deck")
        assertEquals(4, JSONArray(learningPrefs.getString("pending", "[]")).length())
        assertFalse(learningPrefs.contains("activeSession"))

        allowUploads.set(true)
        store.syncPending()
        store.syncPending()
        assertEquals(batchIds + "later-attempt", accepted.keys.toSet())
        assertEquals(4, accepted.size)
        assertTrue(requests.size > accepted.size)
        assertBatches(accepted.values.filter { it.has("items") }, 205, 42L, "Legacy deck")
        assertEquals(0, JSONArray(learningPrefs.getString("pending", "[]")).length())

        // An old active snapshot can be replayed after an interrupted upgrade; server event IDs remain identical.
        learningPrefs.edit().putString("activeSession", legacy.toString()).commit()
        val reopened = LearningStore(context) { _, _, body, _ ->
            accepted.putIfAbsent(body.getString("eventId"), JSONObject(body.toString())); Unit
        }
        reopened.beginFlashcardSession(43L, "New deck")
        reopened.syncPending()
        assertEquals(batchIds, reopened.sessions().map { it.getString("eventId") }.toSet())
        assertEquals(4, accepted.size)
        assertEquals(205, reopened.cardCount())
    }

    private fun assertBatches(batches: List<JSONObject>, expectedReviews: Int, deckId: Long, title: String) {
        assertTrue(batches.all { it.getJSONArray("items").length() in 1..100 })
        assertTrue(batches.all { it.getLong("deckId") == deckId && it.getString("deckTitle") == title })
        assertEquals(batches.size, batches.map { it.getString("eventId") }.toSet().size)
        val words = batches.flatMap { batch ->
            val items = batch.getJSONArray("items")
            (0 until items.length()).map { items.getJSONObject(it).getString("word") }
        }
        assertEquals(expectedReviews, words.size)
        assertEquals((0 until expectedReviews).map { "word-$it" }.toSet(), words.toSet())
    }
}
