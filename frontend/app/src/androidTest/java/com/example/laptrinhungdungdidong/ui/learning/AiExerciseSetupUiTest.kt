package com.example.laptrinhungdungdidong.ui.learning

import android.content.Context
import android.content.SharedPreferences
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.models.UserResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AiExerciseSetupUiTest {
    @Test fun chosenSettingsSurviveRecreationAndMissingTokenCannotGenerate() {
        withPreservedSession { session ->
            session.saveUser(user(9223372991L))
            assertFalse(session.isLoggedIn())
            ActivityScenario.launch(AiExerciseActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.findViewById<EditText>(R.id.ai_exercise_topic).setText("Travel and transport")
                    activity.findViewById<Spinner>(R.id.ai_exercise_mode).setSelection(2)
                    activity.findViewById<RadioGroup>(R.id.ai_exercise_difficulty).check(R.id.ai_exercise_hard)
                    activity.findViewById<SeekBar>(R.id.ai_exercise_count).progress = 7
                    assertChosenSettings(activity)
                    activity.findViewById<View>(R.id.ai_exercise_generate).performClick()
                    assertRequiresLoginWithoutResult(activity)
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    assertChosenSettings(activity)
                    activity.findViewById<View>(R.id.ai_exercise_generate).performClick()
                    assertRequiresLoginWithoutResult(activity)
                }
            }
        }
    }

    @Test fun demoCannotCreateOrDisplayAGeneratedExercise() {
        withPreservedSession { session ->
            session.startDemoSession(user(9223372992L))
            assertTrue(session.isDemoMode())
            ActivityScenario.launch(AiExerciseActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.findViewById<View>(R.id.ai_exercise_generate).performClick()
                    assertRequiresLoginWithoutResult(activity)
                    val history = activity.findViewById<ViewGroup>(R.id.ai_exercise_history)
                    assertEquals(1, history.childCount)
                    assertTrue((history.getChildAt(0) as TextView).text.contains("Đăng nhập"))
                }
            }
        }
    }

    private fun assertChosenSettings(activity: AiExerciseActivity) {
        assertEquals("Travel and transport", activity.findViewById<EditText>(R.id.ai_exercise_topic).text.toString())
        assertEquals(2, activity.findViewById<Spinner>(R.id.ai_exercise_mode).selectedItemPosition)
        assertEquals(R.id.ai_exercise_hard, activity.findViewById<RadioGroup>(R.id.ai_exercise_difficulty).checkedRadioButtonId)
        assertEquals(7, activity.findViewById<SeekBar>(R.id.ai_exercise_count).progress)
        assertEquals("Số câu hỏi: 10", activity.findViewById<TextView>(R.id.ai_exercise_count_label).text.toString())
    }

    private fun assertRequiresLoginWithoutResult(activity: AiExerciseActivity) {
        val message = activity.findViewById<TextView>(R.id.ai_exercise_status).text.toString()
        assertTrue(message.contains("đăng nhập tài khoản thật", ignoreCase = true))
        assertEquals(0, activity.findViewById<ViewGroup>(R.id.ai_exercise_result).childCount)
        assertNull(activity.findViewById<View>(R.id.ai_exercise_start))
        assertEquals(View.GONE, activity.findViewById<View>(R.id.ai_exercise_progress).visibility)
        assertTrue(activity.findViewById<View>(R.id.ai_exercise_generate).isEnabled)
    }

    private fun withPreservedSession(block: (SessionManager) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("flashcard_session", Context.MODE_PRIVATE)
        val original = prefs.all.toMap()
        try {
            prefs.edit().clear().commit()
            block(SessionManager(context))
        } finally { restore(prefs, original) }
    }

    private fun user(id: Long) = UserResponse(id, "AI exercise setup test", "test@example.invalid", null, 0,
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
