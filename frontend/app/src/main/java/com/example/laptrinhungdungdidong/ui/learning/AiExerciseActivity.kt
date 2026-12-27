package com.example.laptrinhungdungdidong.ui.learning

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Rect
import android.os.Bundle
import android.text.InputFilter
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.learning.LearningApi
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Creates actual AI exercise sets with the same authenticated Spring account as the rest of the app. */
class AiExerciseActivity : AppCompatActivity() {
    private val modes = listOf("quiz", "fill_blank", "listening", "writing", "speaking")
    private val difficulties = listOf("easy", "medium", "hard")
    private val difficultyIds = listOf(R.id.ai_exercise_easy, R.id.ai_exercise_medium, R.id.ai_exercise_hard)
    private lateinit var account: String
    private lateinit var topic: EditText
    private lateinit var mode: Spinner
    private lateinit var difficulty: RadioGroup
    private lateinit var count: SeekBar
    private lateinit var countLabel: TextView
    private lateinit var generate: MaterialButton
    private lateinit var refreshHistory: MaterialButton
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var result: LinearLayout
    private lateinit var history: LinearLayout
    private var start: MaterialButton? = null
    private val historyButtons = mutableListOf<MaterialButton>()
    private var readySet: JSONObject? = null
    private var generationJob: Job? = null
    private var historyJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        account = LearningStore.accountKey(this)
        val restored = savedInstanceState?.takeIf { it.getString("account") == account }
        val content = LearningUi.screen(this, "Tạo bài tập AI")
        val form = LearningUi.card(this)
        form.addView(LearningUi.text(this, "BÀI LUYỆN THEO TRÌNH ĐỘ CỦA BẠN", 11f, LearningUi.burgundy, true))
        form.addView(LearningUi.text(this,
            "Chọn loại bài, độ khó và chủ đề. AI sẽ tạo câu hỏi, đáp án và giải thích bằng tiếng Việt.", 15f))
        form.addView(LearningUi.text(this, "Chủ đề (tùy chọn)", 14f, LearningUi.ink, true))
        topic = EditText(this).apply {
            id = R.id.ai_exercise_topic
            hint = "Ví dụ: du lịch, công việc, thì hiện tại đơn"
            maxLines = 3
            filters = arrayOf(InputFilter.LengthFilter(200))
            setText(restored?.getString("topic").orEmpty())
            isSaveEnabled = false
        }
        form.addView(topic, LinearLayout.LayoutParams(-1, -2))
        form.addView(LearningUi.text(this, "Để trống để luyện tiếng Anh tổng hợp.", 12f, LearningUi.muted))
        form.addView(LearningUi.text(this, "Loại bài tập", 14f, LearningUi.ink, true))
        mode = Spinner(this).apply {
            id = R.id.ai_exercise_mode
            contentDescription = "Loại bài tập"
            adapter = ArrayAdapter(this@AiExerciseActivity, android.R.layout.simple_spinner_item,
                modes.map(AiExerciseContent::modeLabel)).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(modes.indexOf(restored?.getString("mode")).coerceAtLeast(0))
            isSaveEnabled = false
        }
        form.addView(mode, LinearLayout.LayoutParams(-1, LearningUi.dp(form, 52)))
        form.addView(LearningUi.text(this,
            "Bài viết luyện từ hoặc cụm từ có đáp án. Bài nói đo độ khớp từ được nhận diện, không chấm âm vị.", 12f, LearningUi.muted))
        form.addView(LearningUi.text(this, "Độ khó", 14f, LearningUi.ink, true))
        difficulty = RadioGroup(this).apply {
            id = R.id.ai_exercise_difficulty
            orientation = RadioGroup.VERTICAL
            isSaveEnabled = false
        }
        difficulties.forEachIndexed { index, value ->
            difficulty.addView(RadioButton(this).apply {
                id = difficultyIds[index]
                text = AiExerciseContent.difficultyLabel(value)
                textSize = 15f
                setTextColor(LearningUi.ink)
                buttonTintList = ColorStateList.valueOf(LearningUi.burgundy)
                minHeight = LearningUi.dp(this, 46)
                isSaveEnabled = false
            })
        }
        difficulty.check(difficultyIds[difficulties.indexOf(restored?.getString("difficulty")).coerceAtLeast(0)])
        form.addView(difficulty)
        countLabel = LearningUi.text(this, "", 14f, LearningUi.ink, true).apply { id = R.id.ai_exercise_count_label }
        form.addView(countLabel)
        count = SeekBar(this).apply {
            id = R.id.ai_exercise_count
            contentDescription = "Số câu hỏi, từ 3 đến 10"
            max = 7
            progress = ((restored?.getInt("count", 5) ?: 5).coerceIn(3, 10) - 3)
            progressTintList = ColorStateList.valueOf(LearningUi.burgundy)
            thumbTintList = ColorStateList.valueOf(LearningUi.burgundy)
            isSaveEnabled = false
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    countLabel.text = "Số câu hỏi: ${progress + 3}"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        countLabel.text = "Số câu hỏi: ${count.progress + 3}"
        form.addView(count, LinearLayout.LayoutParams(-1, LearningUi.dp(form, 48)))
        form.addView(LearningUi.text(this, "Dễ: A1–A2 · Trung bình: B1–B2 · Khó: C1–C2 (mức tham chiếu).", 12f, LearningUi.muted))
        status = LearningUi.text(this, "", 13f, LearningUi.muted).apply { id = R.id.ai_exercise_status }
        form.addView(status)
        progress = ProgressBar(this).apply { id = R.id.ai_exercise_progress; visibility = View.GONE }
        form.addView(progress)
        generate = LearningUi.button(this, "Tạo bài tập bằng AI").apply {
            id = R.id.ai_exercise_generate
            setOnClickListener { generateExercise() }
        }
        form.addView(generate)
        content.addView(form)
        result = LinearLayout(this).apply { id = R.id.ai_exercise_result; orientation = LinearLayout.VERTICAL }
        content.addView(result)
        val historyCard = LearningUi.card(this)
        historyCard.addView(LearningUi.text(this, "Bài tập AI đã tạo", 18f, LearningUi.burgundy, true))
        historyCard.addView(LearningUi.text(this, "20 bộ gần nhất của tài khoản này. Chọn một bộ để làm lại.", 12f, LearningUi.muted))
        refreshHistory = LearningUi.button(this, "Làm mới danh sách", false).apply {
            id = R.id.ai_exercise_refresh
            setOnClickListener { loadHistory() }
        }
        historyCard.addView(refreshHistory)
        history = LinearLayout(this).apply { id = R.id.ai_exercise_history; orientation = LinearLayout.VERTICAL }
        historyCard.addView(history)
        content.addView(historyCard)
        restored?.getString("generated")?.let { raw ->
            try { showGenerated(JSONObject(raw)) }
            catch (_: Exception) { status.text = "Chưa khôi phục được bộ câu hỏi. Hãy chọn lại từ danh sách bài đã tạo." }
        }
        if (restored?.getBoolean("pending") == true) {
            status.text = "Lần tạo trước đã bị ngắt khi mở lại màn hình. Kiểm tra danh sách bài đã tạo hoặc bấm tạo lại."
        } else if (status.text.isBlank()) {
            status.text = if (realSession()) "Chọn thiết lập rồi bấm tạo bài tập."
            else "Đăng nhập tài khoản thật để tạo bài tập AI. Chế độ Demo không tạo câu hỏi AI."
        }
        loadHistory()
    }

    override fun onResume() {
        super.onResume()
        if (::account.isInitialized && !sameAccount()) invalidateAccount()
    }

    private fun sameAccount() = LearningStore.accountKey(this) == account

    private fun realSession(): Boolean {
        val session = SessionManager(this)
        return sameAccount() && !session.isDemoMode() && session.isLoggedIn()
    }

    private fun invalidateAccount() {
        readySet = null
        result.removeAllViews()
        history.removeAllViews()
        historyButtons.clear()
        setBusy(false)
        status.text = "Tài khoản đã thay đổi. Hãy quay lại rồi mở màn hình này để tạo bài cho tài khoản hiện tại."
    }

    private fun setBusy(busy: Boolean) {
        val enabled = !busy && sameAccount()
        topic.isEnabled = enabled; mode.isEnabled = enabled; count.isEnabled = enabled
        for (i in 0 until difficulty.childCount) difficulty.getChildAt(i).isEnabled = enabled
        generate.isEnabled = enabled; refreshHistory.isEnabled = enabled
        start?.isEnabled = enabled
        historyButtons.forEach { it.isEnabled = enabled }
        progress.visibility = if (busy && sameAccount()) View.VISIBLE else View.GONE
    }

    private fun generateExercise() {
        if (generationJob?.isActive == true) return
        if (!sameAccount()) { invalidateAccount(); return }
        if (!realSession()) {
            status.text = "Vui lòng đăng nhập tài khoản thật để tạo bài tập AI và lưu bài."
            return
        }
        val selectedMode = modes[mode.selectedItemPosition]
        val selectedDifficulty = difficulties[difficultyIds.indexOf(difficulty.checkedRadioButtonId).coerceAtLeast(0)]
        val request = JSONObject().put("mode", selectedMode).put("difficulty", selectedDifficulty)
            .put("topic", topic.text.toString().trim()).put("questionCount", count.progress + 3)
        readySet = null
        result.removeAllViews()
        start = null
        setBusy(true)
        status.text = "AI đang tạo ${count.progress + 3} câu · ${AiExerciseContent.difficultyLabel(selectedDifficulty)}…"
        generationJob = lifecycleScope.launch {
            try {
                val exercise = LearningApi.request(this@AiExerciseActivity, "POST", "exercises/generate", request,
                    expectedAccount = account)
                if (!sameAccount()) { invalidateAccount(); return@launch }
                val validated = AiExerciseContent.parse(exercise.toString())
                if (validated.mode != selectedMode || validated.difficulty != selectedDifficulty ||
                    validated.questionCount != request.getInt("questionCount")) {
                    throw IllegalArgumentException("Bộ câu hỏi chưa khớp thiết lập đã chọn. Vui lòng tạo lại.")
                }
                showGenerated(exercise, true)
                status.text = "Đã tạo xong. Bấm Bắt đầu làm bài để luyện tập."
                loadHistory()
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (!sameAccount()) invalidateAccount()
                else status.text = error.message ?: "Chưa tạo được bài tập. Vui lòng thử lại."
            } finally { setBusy(false) }
        }
    }

    private fun showGenerated(exercise: JSONObject, scrollToResult: Boolean = false) {
        if (!sameAccount()) { invalidateAccount(); return }
        val parsed = AiExerciseContent.parse(exercise.toString())
        readySet = JSONObject(exercise.toString())
        result.removeAllViews()
        val card = LearningUi.card(this)
        card.addView(LearningUi.text(this, "BÀI TẬP DO AI TẠO", 11f, LearningUi.burgundy, true))
        card.addView(LearningUi.text(this, parsed.title, 21f, LearningUi.ink, true))
        card.addView(LearningUi.text(this,
            "${AiExerciseContent.modeLabel(parsed.mode)} · ${AiExerciseContent.difficultyLabel(parsed.difficulty)} · ${parsed.questionCount} câu", 14f))
        if (parsed.topic.isNotBlank()) card.addView(LearningUi.text(this, "Chủ đề: ${parsed.topic}", 13f, LearningUi.muted))
        card.addView(LearningUi.text(this, "Làm bài, xem đáp án và giải thích sau mỗi câu. Nội dung AI có thể có sai sót.", 13f, LearningUi.muted))
        start = LearningUi.button(this, "Bắt đầu làm bài").apply {
            id = R.id.ai_exercise_start
            isEnabled = generationJob?.isActive != true
            setOnClickListener { openExercise() }
        }
        card.addView(start)
        result.addView(card)
        if (scrollToResult) result.post {
            result.requestRectangleOnScreen(Rect(0, 0, result.width, result.height), false)
        }
    }

    private fun openExercise() {
        if (generationJob?.isActive == true) return
        if (!sameAccount()) { invalidateAccount(); return }
        val raw = readySet?.toString() ?: return
        try {
            val parsed = AiExerciseContent.parse(raw)
            startActivity(Intent(this, PracticeActivity::class.java)
                .putExtra(PracticeActivity.EXTRA_MODE, parsed.mode)
                .putExtra(PracticeActivity.EXTRA_GENERATED_EXERCISE, raw)
                .putExtra(PracticeActivity.EXTRA_GENERATED_ACCOUNT, account))
        } catch (error: Exception) { status.text = error.message ?: "Chưa mở được bộ câu hỏi." }
    }

    private fun loadHistory() {
        historyJob?.cancel()
        historyButtons.clear()
        history.removeAllViews()
        if (!sameAccount()) { invalidateAccount(); return }
        if (!realSession()) {
            history.addView(LearningUi.text(this, "Đăng nhập tài khoản thật để xem và tạo bài tập AI.", 13f, LearningUi.muted))
            return
        }
        history.addView(LearningUi.text(this, "Đang tải danh sách bài đã tạo…", 13f, LearningUi.muted))
        historyJob = lifecycleScope.launch {
            try {
                val rows = LearningApi.request(this@AiExerciseActivity, "GET", "exercises/history", expectedAccount = account)
                    .optJSONArray("items") ?: JSONArray()
                if (!sameAccount()) { invalidateAccount(); return@launch }
                history.removeAllViews()
                val usable = (0 until minOf(rows.length(), 20)).mapNotNull { index ->
                    val row = rows.optJSONObject(index) ?: return@mapNotNull null
                    try { AiExerciseContent.parse(row.toString()); row } catch (_: IllegalArgumentException) { null }
                }
                if (usable.isEmpty()) history.addView(LearningUi.text(this@AiExerciseActivity,
                    "Chưa có bộ bài tập AI nào. Hãy chọn thiết lập ở trên để tạo bài đầu tiên.", 13f, LearningUi.muted))
                usable.forEach { row ->
                    val parsed = AiExerciseContent.parse(row.toString())
                    val button = LearningUi.button(this@AiExerciseActivity,
                        "${parsed.title}\n${AiExerciseContent.difficultyLabel(parsed.difficulty)} · ${AiExerciseContent.modeLabel(parsed.mode)} · ${parsed.questionCount} câu", false).apply {
                        isEnabled = generationJob?.isActive != true
                        setOnClickListener {
                            if (generationJob?.isActive == true) return@setOnClickListener
                            if (!sameAccount()) { invalidateAccount(); return@setOnClickListener }
                            showGenerated(row, true)
                            status.text = "Đã chọn bài đã tạo. Bấm Bắt đầu làm bài để luyện lại."
                        }
                    }
                    historyButtons.add(button)
                    history.addView(button)
                }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (!sameAccount()) { invalidateAccount(); return@launch }
                history.removeAllViews()
                history.addView(LearningUi.text(this@AiExerciseActivity,
                    error.message ?: "Chưa tải được danh sách bài đã tạo. Vui lòng làm mới.", 13f, LearningUi.muted))
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("account", account)
        outState.putString("topic", topic.text.toString())
        outState.putString("mode", modes[mode.selectedItemPosition])
        outState.putString("difficulty", difficulties[difficultyIds.indexOf(difficulty.checkedRadioButtonId).coerceAtLeast(0)])
        outState.putInt("count", count.progress + 3)
        outState.putString("generated", readySet?.toString())
        outState.putBoolean("pending", generationJob?.isActive == true)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        if (savedInstanceState.getString("account") == account) super.onRestoreInstanceState(savedInstanceState)
    }
}
