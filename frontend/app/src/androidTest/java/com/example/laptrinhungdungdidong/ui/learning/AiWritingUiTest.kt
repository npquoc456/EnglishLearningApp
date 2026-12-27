package com.example.laptrinhungdungdidong.ui.learning

import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.laptrinhungdungdidong.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AiWritingUiTest {
    @Test fun sampleShowsMarkedErrorsAndRestoresAfterRecreation() {
        ActivityScenario.launch(AiWritingActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<android.view.View>(R.id.learning_ai_sample).performClick()
                assertMarkedResult(activity)
            }
            scenario.recreate()
            scenario.onActivity { assertMarkedResult(it) }
        }
    }

    private fun assertMarkedResult(activity: AiWritingActivity) {
        val original = activity.findViewById<TextView>(R.id.learning_ai_original).text as Spanned
        val corrected = activity.findViewById<TextView>(R.id.learning_ai_corrected).text as Spanned
        assertEquals("She go to school everyday. I has a apple.", original.toString())
        assertEquals("She goes to school every day. I have an apple.", corrected.toString())
        assertEquals(4, original.getSpans(0, original.length, StrikethroughSpan::class.java).size)
        assertEquals(0, corrected.getSpans(0, corrected.length, StrikethroughSpan::class.java).size)
        assertTrue(corrected.getSpans(0, corrected.length, StyleSpan::class.java).isNotEmpty())
        assertTrue(corrected.getSpans(0, corrected.length, BackgroundColorSpan::class.java).isNotEmpty())
        assertEquals("Điểm mẫu: 65/100", activity.findViewById<TextView>(R.id.learning_ai_score).text.toString())
    }
}
