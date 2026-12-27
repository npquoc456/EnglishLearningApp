package com.example.laptrinhungdungdidong.ui.learning

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.models.UserResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeneratedPracticeUiTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val accountId = 9223372301L
    private val account = "user_$accountId"
    private val sessionPrefs = context.getSharedPreferences("flashcard_session", Context.MODE_PRIVATE)
    private lateinit var originalSession: Map<String, *>

    @Before fun prepareAccount() {
        originalSession = sessionPrefs.all.toMap()
        sessionPrefs.edit().clear().commit()
        context.deleteSharedPreferences("learning_$account")
        SessionManager(context).saveUser(UserResponse(accountId, "Generated practice test", "test@example.invalid",
            null, 0, null, null, 20, false, null, null))
    }

    @After fun restoreAccount() {
        val editor = sessionPrefs.edit().clear()
        originalSession.forEach { (key, value) ->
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
        context.deleteSharedPreferences("learning_$account")
    }

    @Test fun generatedQuestionsKeepExplanationsProgressAndOneResultAcrossRecreation() {
        ActivityScenario.launch<PracticeActivity>(intent(exercise())).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals("She ___ tennis every Sunday. (1)", activity.findViewById<TextView>(R.id.learning_question).text.toString())
                assertTrue(labels(activity).any { it.contains("AI · Present simple") && it.contains("Khó") })
                assertFalse(labels(activity).any { it.startsWith("Giải thích:") })
                answerCorrectly(activity)
                assertTrue(labels(activity).any { it == "Giải thích: Ngôi thứ ba số ít dùng plays." })
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertTrue(labels(activity).any { it == "Giải thích: Ngôi thứ ba số ít dùng plays." })
                activity.findViewById<View>(R.id.learning_next).performClick()
                answerCorrectly(activity)
                activity.findViewById<View>(R.id.learning_next).performClick()
                answerCorrectly(activity)
                activity.findViewById<View>(R.id.learning_next).performClick()
                assertEquals("3 / 3 câu đúng", activity.findViewById<TextView>(R.id.learning_result_score).text.toString())
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertEquals("3 / 3 câu đúng", activity.findViewById<TextView>(R.id.learning_result_score).text.toString())
                val prefs = context.getSharedPreferences("learning_$account", Context.MODE_PRIVATE)
                assertEquals(1, JSONArray(prefs.getString("exercises", "[]")).length())
                activity.findViewById<View>(R.id.learning_retry).performClick()
                assertTrue(activity.findViewById<TextView>(R.id.learning_counter).text.startsWith("Câu 1 / 3"))
                assertFalse(activity.findViewById<View>(R.id.learning_check).isEnabled)
                assertFalse(labels(activity).any { it.startsWith("Giải thích:") })
            }
        }
    }

    @Test fun malformedGeneratedSetShowsErrorInsteadOfSampleQuestions() {
        ActivityScenario.launch<PracticeActivity>(intent("{\"source\":\"ai\",\"questions\":[]}")).use { scenario ->
            scenario.onActivity { activity ->
                assertTrue(labels(activity).any { it.contains("Bài tập AI chưa hợp lệ") })
                assertNull(activity.findViewById<View>(R.id.learning_question))
                assertFalse(labels(activity).any { it.contains("Bộ câu hỏi luyện tập mẫu") })
            }
        }
    }

    @Test fun generatedSetCannotOpenUnderAnotherAccount() {
        ActivityScenario.launch<PracticeActivity>(intent(exercise()).putExtra(
            PracticeActivity.EXTRA_GENERATED_ACCOUNT, "user_9223372302")).use { scenario ->
            scenario.onActivity { activity ->
                assertTrue(labels(activity).any { it.contains("Tài khoản đã thay đổi") })
                assertNull(activity.findViewById<View>(R.id.learning_question))
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertTrue(labels(activity).any { it.contains("Tài khoản đã thay đổi") })
                assertNull(activity.findViewById<View>(R.id.learning_question))
                assertFalse(labels(activity).any { it.contains("Present simple") })
            }
        }
    }

    private fun answerCorrectly(activity: PracticeActivity) {
        descendants(activity.window.decorView).single { it.contentDescription?.toString() == "plays" }.performClick()
        activity.findViewById<View>(R.id.learning_check).performClick()
    }

    private fun intent(raw: String) = Intent(context, PracticeActivity::class.java)
        .putExtra(PracticeActivity.EXTRA_MODE, "quiz")
        .putExtra(PracticeActivity.EXTRA_GENERATED_ACCOUNT, account)
        .putExtra(PracticeActivity.EXTRA_GENERATED_EXERCISE, raw)

    private fun exercise(): String {
        val questions = JSONArray()
        for (i in 1..3) questions.put(JSONObject().put("prompt", "She ___ tennis every Sunday. ($i)")
            .put("answer", "plays").put("choices", JSONArray(listOf("play", "plays", "played", "playing")))
            .put("hint", "").put("spokenText", "").put("explanationVi", "Ngôi thứ ba số ít dùng plays."))
        return JSONObject().put("id", "generated-test").put("source", "ai").put("mode", "quiz")
            .put("difficulty", "hard").put("topic", "Present simple").put("title", "Present simple")
            .put("questionCount", 3).put("questions", questions).toString()
    }

    private fun labels(activity: PracticeActivity) = descendants(activity.window.decorView)
        .filterIsInstance<TextView>().map { it.text.toString() }.toList()

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
}
