package com.example.laptrinhungdungdidong.ui.learning

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.text.InputFilter
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.learning.BasicWritingHistory
import com.example.laptrinhungdungdidong.data.learning.LearningApi
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.utils.TtsHelper
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Grammar corrections from the source `kien` branch, using the current Spring session. */
class AiWritingActivity : AppCompatActivity() {
    private val prompts = listOf(
        "Describe your favorite daily habit and why it helps you.",
        "Write about a memorable trip you took with friends or family.",
        "What are the benefits of learning English every day?",
        "Describe your ideal study environment and how you stay focused.",
        "Write a short paragraph introducing yourself for a job interview.")
    private lateinit var content: LinearLayout
    private lateinit var input: EditText
    private lateinit var promptLabel: TextView
    private lateinit var status: TextView
    private lateinit var evaluate: MaterialButton
    private lateinit var basicCheck: MaterialButton
    private lateinit var loading: ProgressBar
    private lateinit var resultContainer: LinearLayout
    private lateinit var historyContainer: LinearLayout
    private lateinit var basicHistoryContainer: LinearLayout
    private lateinit var basicHistory: BasicWritingHistory
    private lateinit var tts: TtsHelper
    private var promptIndex = 0
    private var lastResult: JSONObject? = null
    private var sampleResult = false
    private var basicResult = false
    private var evaluationJob: Job? = null
    private var historyJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        promptIndex = savedInstanceState?.getInt("prompt") ?: 0
        sampleResult = savedInstanceState?.getBoolean("sample") ?: false
        basicResult = savedInstanceState?.getBoolean("basic") ?: false
        basicHistory = BasicWritingHistory(this)
        content = LearningUi.screen(this, "Luyện viết câu AI")
        tts = TtsHelper(this)
        val tabs = LinearLayout(this)
        tabs.addView(LearningUi.button(this, "Viết từ", false).apply {
            setOnClickListener {
                startActivity(Intent(this@AiWritingActivity, PracticeActivity::class.java).putExtra(PracticeActivity.EXTRA_MODE, "writing")); finish()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        tabs.addView(LearningUi.button(this, "Viết câu AI").apply { isEnabled = false }, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(tabs)

        val card = LearningUi.card(this)
        card.addView(LearningUi.text(this, "VIẾT TỐT HƠN MỖI NGÀY", 11f, LearningUi.burgundy, true))
        promptLabel = LearningUi.text(this, prompts[promptIndex], 18f, LearningUi.ink, true)
        card.addView(promptLabel)
        card.addView(LearningUi.button(this, "Đổi chủ đề gợi ý", false).apply {
            setOnClickListener {
                promptIndex = (promptIndex + 1) % prompts.size
                promptLabel.text = prompts[promptIndex]
            }
        })
        card.addView(LearningUi.text(this, "Viết câu hoặc đoạn văn tiếng Anh (5–1500 ký tự)", 13f, LearningUi.muted))
        input = EditText(this).apply {
            id = R.id.learning_ai_input
            hint = "Ví dụ: She go to school every day…"
            gravity = android.view.Gravity.TOP
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 5
            filters = arrayOf(InputFilter.LengthFilter(1500))
            setText(savedInstanceState?.getString("draft").orEmpty())
            setPadding(LearningUi.dp(this, 10), LearningUi.dp(this, 10), LearningUi.dp(this, 10), LearningUi.dp(this, 10))
            setBackgroundColor(Color.rgb(250, 247, 248))
        }
        card.addView(input, LinearLayout.LayoutParams(-1, -2))
        status = LearningUi.text(this, "", 13f, LearningUi.muted).apply { id = R.id.learning_ai_status }
        card.addView(status)
        loading = ProgressBar(this).apply { visibility = View.GONE }
        card.addView(loading)
        evaluate = LearningUi.button(this, "Chấm bài bằng AI").apply {
            id = R.id.learning_ai_evaluate
            setOnClickListener { evaluateWriting() }
        }
        card.addView(evaluate)
        basicCheck = LearningUi.button(this, "Kiểm tra cơ bản (không dùng AI)", false).apply {
            setOnClickListener { checkBasicWriting() }
        }
        card.addView(basicCheck)
        card.addView(LearningUi.text(this,
            "Kiểm tra cơ bản chạy trên thiết bị, chỉ phát hiện một số lỗi theo quy tắc và có thể bỏ sót lỗi.", 12f, LearningUi.muted))
        card.addView(LearningUi.button(this, "Xem mẫu minh họa sửa lỗi", false).apply {
            id = R.id.learning_ai_sample
            setOnClickListener {
                if (evaluationJob?.isActive == true) return@setOnClickListener
                renderResult(sample(), true)
            }
        })
        content.addView(card)
        resultContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; id = R.id.learning_ai_result }
        content.addView(resultContainer)
        val localHistoryCard = LearningUi.card(this)
        localHistoryCard.addView(LearningUi.text(this, "Lịch sử kiểm tra cơ bản · trên thiết bị", 18f, LearningUi.burgundy, true))
        localHistoryCard.addView(LearningUi.text(this, "Lưu riêng từng tài khoản, không đồng bộ lên lịch sử AI.", 12f, LearningUi.muted))
        basicHistoryContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        localHistoryCard.addView(basicHistoryContainer)
        content.addView(localHistoryCard)
        val history = LearningUi.card(this)
        history.addView(LearningUi.text(this, "Lịch sử bài viết AI · trên máy chủ", 18f, LearningUi.burgundy, true))
        history.addView(LearningUi.button(this, "Làm mới lịch sử", false).apply { setOnClickListener { loadHistory() } })
        historyContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; id = R.id.learning_ai_history }
        history.addView(historyContainer)
        content.addView(history)
        savedInstanceState?.getString("result")?.let { raw ->
            try { renderResult(JSONObject(raw), sampleResult, basicResult) } catch (_: Exception) { }
        }
        loadBasicHistory()
        loadHistory()
        if (savedInstanceState?.getBoolean("pending") == true) {
            status.text = "Yêu cầu trước đã bị ngắt khi mở lại màn hình. Kiểm tra lịch sử hoặc chấm lại."
        }
    }

    private fun realSession(): Boolean {
        val session = SessionManager(this)
        return !session.isDemoMode() && session.isLoggedIn()
    }

    private fun evaluateWriting() {
        if (!realSession()) {
            status.text = "Vui lòng đăng nhập tài khoản thật để chấm AI và lưu lịch sử máy chủ. Bạn vẫn có thể kiểm tra cơ bản trên thiết bị."
            return
        }
        val draft = input.text.toString().trim()
        if (draft.length !in 5..1500) { status.text = "Vui lòng nhập từ 5 đến 1500 ký tự tiếng Anh."; return }
        if (evaluationJob?.isActive == true) return
        val started = SystemClock.elapsedRealtime()
        val topic = prompts[promptIndex]
        evaluate.isEnabled = false
        basicCheck.isEnabled = false
        input.isEnabled = false
        loading.visibility = View.VISIBLE
        status.text = "Đang chấm ngữ pháp và chính tả…"
        resultContainer.removeAllViews()
        lastResult = null
        sampleResult = false
        basicResult = false
        evaluationJob = lifecycleScope.launch {
            try {
                val result = LearningApi.request(this@AiWritingActivity, "POST", "writing/evaluate",
                    JSONObject().put("prompt", topic).put("userText", draft))
                if (!result.has("score") || result.optString("correctedText").isBlank()) {
                    throw java.io.IOException("Phản hồi chấm bài thiếu thông tin. Vui lòng thử lại.")
                }
                if (!result.has("userText")) result.put("userText", draft)
                renderResult(result, false)
                LearningStore(this@AiWritingActivity).recordExercise("ai_writing", result.optInt("score", 0).coerceIn(0, 100), 100,
                    ((SystemClock.elapsedRealtime() - started) / 1000).toInt())
                status.text = "Đã chấm xong. Bài viết đã được lưu trong lịch sử."
                loadHistory()
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { status.text = error.message ?: "Không chấm được bài. Vui lòng thử lại." }
            finally {
                evaluate.isEnabled = true; basicCheck.isEnabled = true; input.isEnabled = true; loading.visibility = View.GONE
            }
        }
    }

    private fun checkBasicWriting() {
        if (evaluationJob?.isActive == true) return
        val draft = input.text.toString().trim()
        if (draft.length !in 5..1500) { status.text = "Vui lòng nhập từ 5 đến 1500 ký tự tiếng Anh."; return }
        try {
            val checked = BasicWritingChecker.evaluate(draft)
            fun details(rows: List<BasicWritingChecker.Detail>) = JSONArray().apply {
                rows.forEach { put(JSONObject().put("original", it.original).put("correction", it.correction)
                    .put("explanationVi", it.explanationVi)) }
            }
            val result = JSONObject().put("userText", checked.userText).put("correctedText", checked.correctedText)
                .put("score", checked.score).put("prompt", prompts[promptIndex])
                .put("grammarDetails", details(checked.grammarDetails)).put("spellingDetails", details(checked.spellingDetails))
                .put("overallFeedbackVi", checked.overallFeedbackVi)
            basicHistory.save(result)
            renderResult(result, false, true)
            loadBasicHistory()
            status.text = "Đã kiểm tra cơ bản theo quy tắc và lưu trên thiết bị. Kết quả có thể bỏ sót lỗi."
        } catch (error: Exception) {
            status.text = error.message ?: "Chưa kiểm tra được bài viết. Vui lòng thử lại."
        }
    }

    private fun loadBasicHistory() {
        basicHistoryContainer.removeAllViews()
        val items = basicHistory.items()
        if (items.isEmpty()) basicHistoryContainer.addView(LearningUi.text(this,
            "Chưa có bài kiểm tra cơ bản nào trên thiết bị cho tài khoản này.", 13f, LearningUi.muted))
        items.forEach { row ->
            basicHistoryContainer.addView(LearningUi.button(this,
                "Cơ bản · điểm tham khảo ${row.optInt("score")}/100 · ${row.optString("userText").take(65)}", false).apply {
                setOnClickListener { renderResult(row, false, true) }
            })
        }
    }

    private fun loadHistory() {
        historyJob?.cancel()
        historyContainer.removeAllViews()
        if (!realSession()) {
            historyContainer.addView(LearningUi.text(this, "Đăng nhập tài khoản thật để xem lịch sử. Mẫu minh họa không được lưu.", 13f, LearningUi.muted))
            return
        }
        historyContainer.addView(LearningUi.text(this, "Đang tải lịch sử…", 13f, LearningUi.muted))
        historyJob = lifecycleScope.launch {
            try {
                val rows = LearningApi.request(this@AiWritingActivity, "GET", "writing/history").optJSONArray("items") ?: JSONArray()
                historyContainer.removeAllViews()
                if (rows.length() == 0) historyContainer.addView(LearningUi.text(this@AiWritingActivity, "Chưa có bài viết nào được chấm.", 13f, LearningUi.muted))
                for (i in 0 until minOf(rows.length(), 20)) {
                    val row = rows.optJSONObject(i) ?: continue
                    historyContainer.addView(LearningUi.button(this@AiWritingActivity,
                        "${row.optInt("score")}/100 · ${row.optString("userText").take(65)}", false).apply {
                        setOnClickListener { renderResult(row, false) }
                    })
                }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                historyContainer.removeAllViews()
                historyContainer.addView(LearningUi.text(this@AiWritingActivity, error.message ?: "Chưa tải được lịch sử.", 13f, LearningUi.muted))
            }
        }
    }

    private fun renderResult(result: JSONObject, sample: Boolean, basic: Boolean = false) {
        lastResult = result
        sampleResult = sample
        basicResult = basic
        if (basic) status.text = "Kết quả kiểm tra cơ bản theo quy tắc; lưu trên thiết bị, có thể bỏ sót lỗi."
        resultContainer.removeAllViews()
        val card = LearningUi.card(this)
        resultContainer.addView(card)
        if (sample) card.addView(LearningUi.text(this,
            "MẪU MINH HỌA · không chấm AI trực tiếp · không lưu lịch sử", 13f, LearningUi.burgundy, true))
        if (basic) card.addView(LearningUi.text(this,
            "KIỂM TRA CƠ BẢN · theo quy tắc · có thể bỏ sót lỗi", 13f, LearningUi.burgundy, true))
        val score = result.optInt("score", 0).coerceIn(0, 100)
        val scoreLabel = when { sample -> "Điểm mẫu"; basic -> "Điểm tham khảo"; else -> "Điểm" }
        card.addView(LearningUi.text(this, "$scoreLabel: $score/100", 25f, LearningUi.burgundy, true).apply { id = R.id.learning_ai_score })
        val original = result.optString("userText")
        val corrected = result.optString("correctedText", original)
        val grammar = result.optJSONArray("grammarDetails") ?: JSONArray()
        val spelling = result.optJSONArray("spellingDetails") ?: JSONArray()
        val originals = mutableListOf<String>()
        val corrections = mutableListOf<String>()
        listOf(grammar, spelling).forEach { details ->
            for (i in 0 until details.length()) details.optJSONObject(i)?.let {
                originals.add(it.optString("original")); corrections.add(it.optString("correction"))
            }
        }
        card.addView(LearningUi.text(this, "Bài làm của bạn (đánh dấu lỗi):", 14f, LearningUi.ink, true))
        card.addView(LearningUi.text(this, highlighted(original, originals, true), 17f).apply { id = R.id.learning_ai_original; setTextIsSelectable(true) })
        card.addView(LearningUi.text(this, "Câu gợi ý đã sửa:", 14f, LearningUi.ink, true))
        card.addView(LearningUi.text(this, highlighted(corrected, corrections, false), 17f).apply { id = R.id.learning_ai_corrected; setTextIsSelectable(true) })
        card.addView(LearningUi.button(this, "▶ Nghe câu đã sửa", false).apply { setOnClickListener { tts.speak(corrected) } })
        card.addView(LearningUi.text(this, "Lỗi ngữ pháp:", 15f, LearningUi.ink, true))
        card.addView(LearningUi.text(this, detailedErrors(grammar, result.optJSONArray("grammarErrors"), basic)))
        card.addView(LearningUi.text(this, "Lỗi chính tả:", 15f, LearningUi.ink, true))
        card.addView(LearningUi.text(this, detailedErrors(spelling, result.optJSONArray("spellingErrors"), basic)))
        val feedback = result.optString("overallFeedbackVi")
        if (feedback.isNotBlank()) {
            card.addView(LearningUi.text(this, "Nhận xét:", 15f, LearningUi.burgundy, true))
            card.addView(LearningUi.text(this, feedback))
        }
    }

    private fun highlighted(value: String, terms: List<String>, wrong: Boolean): CharSequence {
        val span = SpannableStringBuilder(value)
        WritingHighlights.ranges(value, terms).forEach { range ->
            span.setSpan(ForegroundColorSpan(if (wrong) LearningUi.red else LearningUi.green), range.start, range.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            span.setSpan(BackgroundColorSpan(if (wrong) Color.rgb(254, 226, 226) else Color.rgb(220, 252, 231)), range.start, range.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            span.setSpan(if (wrong) StrikethroughSpan() else StyleSpan(Typeface.BOLD), range.start, range.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return span
    }

    private fun detailedErrors(details: JSONArray, fallback: JSONArray?, basic: Boolean = false): CharSequence {
        val text = SpannableStringBuilder()
        for (i in 0 until details.length()) {
            val item = details.optJSONObject(i) ?: continue
            if (text.isNotEmpty()) text.append("\n\n")
            text.append("• ")
            val start = text.length
            text.append(item.optString("original"))
            if (text.length > start) {
                text.setSpan(ForegroundColorSpan(LearningUi.red), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text.setSpan(StrikethroughSpan(), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            text.append(" → ")
            val correctionStart = text.length
            text.append(item.optString("correction"))
            if (text.length > correctionStart) {
                text.setSpan(ForegroundColorSpan(LearningUi.green), correctionStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text.setSpan(StyleSpan(Typeface.BOLD), correctionStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val explanation = item.optString("explanationVi")
            if (explanation.isNotBlank()) text.append(": ").append(explanation)
        }
        if (text.isNotEmpty()) return text
        if (fallback != null && fallback.length() > 0) return (0 until fallback.length()).joinToString("\n") { "• ${fallback.optString(it)}" }
        return if (basic) "Chưa phát hiện lỗi trong các quy tắc cơ bản; vẫn có thể còn lỗi khác." else "Không phát hiện lỗi."
    }

    private fun sample(): JSONObject = JSONObject("""{
        "userText":"She go to school everyday. I has a apple.",
        "correctedText":"She goes to school every day. I have an apple.","score":65,
        "grammarDetails":[{"original":"go","correction":"goes","explanationVi":"Chủ ngữ ‘She’ ở hiện tại đơn cần động từ thêm -s."},
          {"original":"has","correction":"have","explanationVi":"Chủ ngữ ‘I’ đi với ‘have’."},
          {"original":"a apple","correction":"an apple","explanationVi":"Dùng ‘an’ trước âm nguyên âm ở đầu ‘apple’."}],
        "spellingDetails":[{"original":"everyday","correction":"every day","explanationVi":"Trong câu này cần cụm chỉ thời gian ‘mỗi ngày’, viết tách hai từ."}],
        "overallFeedbackVi":"Bạn đã diễn đạt được ý chính. Hãy chú ý chia động từ theo chủ ngữ và cách dùng mạo từ. Đây là kết quả mẫu minh họa."
    }""")

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("prompt", promptIndex); outState.putString("draft", input.text.toString())
        outState.putString("result", lastResult?.toString()); outState.putBoolean("sample", sampleResult)
        outState.putBoolean("basic", basicResult)
        outState.putBoolean("pending", evaluationJob?.isActive == true)
    }
    override fun onDestroy() { tts.shutdown(); super.onDestroy() }
}
