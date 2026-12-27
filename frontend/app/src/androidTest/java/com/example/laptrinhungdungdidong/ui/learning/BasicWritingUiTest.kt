package com.example.laptrinhungdungdidong.ui.learning

import android.content.Context
import android.content.SharedPreferences
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.learning.BasicWritingHistory
import com.example.laptrinhungdungdidong.data.models.UserResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BasicWritingUiTest {
    @Test fun basicCheckUsesDraftRestoresAndKeepsHistoryInItsAccount() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sessionPrefs = context.getSharedPreferences("flashcard_session", Context.MODE_PRIVATE)
        val firstId = 9223372011L
        val secondId = 9223372012L
        val firstPrefs = context.getSharedPreferences("basic_writing_user_$firstId", Context.MODE_PRIVATE)
        val secondPrefs = context.getSharedPreferences("basic_writing_user_$secondId", Context.MODE_PRIVATE)
        val originals = listOf(sessionPrefs, firstPrefs, secondPrefs).map { it to it.all.toMap() }
        val session = SessionManager(context)
        try {
            sessionPrefs.edit().clear().commit()
            firstPrefs.edit().clear().commit()
            secondPrefs.edit().clear().commit()
            // A local account without a token cannot issue live AI/history network requests.
            session.saveUser(user(firstId))
            assertFalse(session.isLoggedIn())
            val firstAccountHistory = BasicWritingHistory(context)
            ActivityScenario.launch(AiWritingActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.findViewById<EditText>(R.id.learning_ai_input).setText("She go to school. I has an apple.")
                    descendants(activity.window.decorView).filterIsInstance<TextView>()
                        .single { it.text.toString() == "Kiểm tra cơ bản (không dùng AI)" }.performClick()
                    assertBasicResult(activity)
                    assertEquals(1, firstAccountHistory.items().size)
                    assertEquals(1, activity.findViewById<ViewGroup>(R.id.learning_ai_history).childCount)
                    assertTrue(activity.findViewById<ViewGroup>(R.id.learning_ai_history)
                        .getChildAt(0).let { it as TextView }.text.contains("Đăng nhập"))
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    assertBasicResult(activity)
                    assertEquals(1, firstAccountHistory.items().size)
                }
            }
            session.saveUser(user(secondId))
            assertTrue(BasicWritingHistory(context).items().isEmpty())
            assertTrue(firstAccountHistory.items().isEmpty())
            ActivityScenario.launch(AiWritingActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val labels = descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
                    assertFalse(labels.any { it.startsWith("Cơ bản · điểm tham khảo") })
                    assertTrue(labels.any { it.contains("Chưa có bài kiểm tra cơ bản") })
                }
            }
            session.saveUser(user(firstId))
            assertEquals("She go to school. I has an apple.", BasicWritingHistory(context).items().single().getString("userText"))
        } finally {
            originals.forEach { (prefs, values) -> restore(prefs, values) }
        }
    }

    private fun assertBasicResult(activity: AiWritingActivity) {
        assertEquals("She go to school. I has an apple.", activity.findViewById<TextView>(R.id.learning_ai_original).text.toString())
        assertEquals("She goes to school. I have an apple.", activity.findViewById<TextView>(R.id.learning_ai_corrected).text.toString())
        assertTrue(activity.findViewById<TextView>(R.id.learning_ai_score).text.startsWith("Điểm tham khảo: "))
        assertTrue(descendants(activity.findViewById(R.id.learning_ai_result)).filterIsInstance<TextView>()
            .any { it.text.toString() == "KIỂM TRA CƠ BẢN · theo quy tắc · có thể bỏ sót lỗi" })
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }

    private fun user(id: Long) = UserResponse(id, "Basic writing test", "test@example.invalid", null, 0,
        null, null, 20, false, null, null)

    private fun restore(prefs: SharedPreferences, values: Map<String, *>) {
        val editor = prefs.edit().clear()
        values.forEach { (key, value) ->
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        editor.commit()
    }
}
