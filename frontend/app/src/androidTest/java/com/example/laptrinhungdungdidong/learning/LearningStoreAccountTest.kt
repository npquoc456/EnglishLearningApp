package com.example.laptrinhungdungdidong.learning

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.models.UserResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LearningStoreAccountTest {
    @Test fun accountSwitchDuringBatchKeepsUnsentRecordsWithOriginalAccount() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sessionPrefs = context.getSharedPreferences("flashcard_session", Context.MODE_PRIVATE)
        val original = sessionPrefs.all.toMap()
        val session = SessionManager(context)
        val firstId = 9223372001L
        val secondId = 9223372002L
        val prefs = context.getSharedPreferences("learning_user_$firstId", Context.MODE_PRIVATE)
        try {
            session.saveUser(user(firstId))
            var sent = 0
            val store = LearningStore(context) { _, _, _, expectedAccount ->
                assertEquals("user_$firstId", expectedAccount)
                sent++
                session.saveUser(user(secondId))
            }
            val pending = JSONArray()
            for (id in listOf("first", "second")) pending.put(JSONObject()
                .put("eventId", id).put("path", "attempts")
                .put("body", JSONObject().put("eventId", id)))
            prefs.edit().putString("pending", pending.toString()).commit()
            store.syncPending()
            assertEquals(1, sent)
            val remaining = JSONArray(prefs.getString("pending", "[]"))
            assertEquals(1, remaining.length())
            assertEquals("second", remaining.getJSONObject(0).getJSONObject("body").getString("eventId"))
            assertTrue(store.syncStatus().contains("đăng nhập lại tài khoản này"))
        } finally {
            context.deleteSharedPreferences("learning_user_$firstId")
            context.deleteSharedPreferences("learning_user_$secondId")
            val editor = sessionPrefs.edit().clear()
            original.forEach { (key, value) ->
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
    }

    private fun user(id: Long): UserResponse {
        val expires = System.currentTimeMillis() / 1000 + 3600
        val token = "header.${"{\"sub\":\"$id\",\"exp\":$expires}".encodeUtf8().base64Url()}.signature"
        return UserResponse(id, "Account isolation test", "test@example.invalid", null, 0, null,
            null, 20, false, null, null, token)
    }
}
