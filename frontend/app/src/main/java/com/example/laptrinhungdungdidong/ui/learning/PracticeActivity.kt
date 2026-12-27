package com.example.laptrinhungdungdidong.ui.learning

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.CountDownTimer
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.addTextChangedListener
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.api.ApiClient
import com.example.laptrinhungdungdidong.data.learning.DeckCache
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.models.CardResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.utils.TtsHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** The source exercises, integrated with FLASHCARD VN's decks, speech and current user. */
class PracticeActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_MODE = "learning_mode"
        const val EXTRA_DECK_ID = "DECK_ID"
        const val EXTRA_GENERATED_EXERCISE = "generated_exercise"
        const val EXTRA_GENERATED_ACCOUNT = "generated_exercise_account"
        private val titles = mapOf("quiz" to "Trắc nghiệm từ vựng", "fill_blank" to "Điền từ vào câu",
            "listening" to "Nghe và chọn từ", "writing" to "Viết từ", "speaking" to "Luyện nói tiếng Anh")
    }
    private lateinit var content: LinearLayout
    private lateinit var tts: TtsHelper
    private var mode = "quiz"
    private var generatedExercise = false
    private lateinit var practiceAccount: String
    private var questions = emptyList<PracticeQuestion>()
    private var bankLabel = "Bộ câu hỏi luyện tập mẫu"
    private var index = 0
    private var selected = ""
    private var answered = false
    private var results = false
    private var recorded = false
    private var startedAt = SystemClock.elapsedRealtime()
    private var deadline = 0L
    private var questionTimeMs = 30_000L
    private var timer: CountDownTimer? = null
    private val answers = mutableListOf<String>()
    private val correct = mutableListOf<Boolean>()
    private var timerLabel: TextView? = null

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) recognizeSpeech() else toast("Cần quyền micro để luyện nói. Bạn vẫn có thể bỏ qua câu.")
    }
    private val speechResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && !answered && !results && accountStillCurrent()) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { spoken ->
                selected = spoken
                submit(PracticeContent.speakingAccuracy(questions[index].answer, spoken) >= 60)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        practiceAccount = LearningStore.accountKey(this)
        val generatedJson = intent.getStringExtra(EXTRA_GENERATED_EXERCISE)
        generatedExercise = generatedJson != null || savedInstanceState?.getBoolean("generated") == true
        mode = intent.getStringExtra(EXTRA_MODE)?.takeIf { it in titles } ?: "quiz"
        content = LearningUi.screen(this, if (generatedExercise) "Bài tập AI · ${AiExerciseContent.modeLabel(mode)}" else titles.getValue(mode))
        tts = TtsHelper(this)
        if (generatedExercise) {
            // The original owner cannot change when a rejected activity is recreated.
            val owner = intent.getStringExtra(EXTRA_GENERATED_ACCOUNT)
            if (owner != practiceAccount) {
                showGeneratedError("Tài khoản đã thay đổi. Hãy mở lại bài từ lịch sử của tài khoản hiện tại.")
                return
            }
        }
        if (savedInstanceState?.containsKey("questions") == true) {
            val rows = JSONArray(savedInstanceState.getString("questions"))
            questions = (0 until rows.length()).map { i ->
                val q = rows.getJSONObject(i)
                val choices = q.getJSONArray("choices")
                PracticeQuestion(q.getString("prompt"), q.getString("answer"),
                    (0 until choices.length()).map { choices.getString(it) }, q.optString("hint"), q.optString("spoken"),
                    q.optString("explanationVi"))
            }
            bankLabel = savedInstanceState.getString("bank") ?: bankLabel
            index = savedInstanceState.getInt("index")
            selected = savedInstanceState.getString("selected").orEmpty()
            answered = savedInstanceState.getBoolean("answered")
            results = savedInstanceState.getBoolean("results")
            recorded = savedInstanceState.getBoolean("recorded")
            startedAt = savedInstanceState.getLong("started")
            deadline = savedInstanceState.getLong("deadline")
            questionTimeMs = savedInstanceState.getLong("questionTimeMs", 30_000L)
            answers.addAll(savedInstanceState.getStringArrayList("answers").orEmpty())
            correct.addAll(savedInstanceState.getBooleanArray("correct")?.toList().orEmpty())
            if (results) showResults() else showQuestion()
        } else if (generatedJson != null) loadGeneratedQuestions(generatedJson)
        else loadQuestions()
    }

    private fun loadGeneratedQuestions(raw: String) {
        try {
            val exercise = AiExerciseContent.parse(raw)
            require(exercise.mode == mode) { "Loại bài tập không khớp. Hãy mở lại bài từ lịch sử." }
            questions = exercise.questions
            questionTimeMs = when (exercise.difficulty) { "hard" -> 90_000L; "medium" -> 60_000L; else -> 45_000L }
            bankLabel = "AI · ${exercise.title} · ${AiExerciseContent.difficultyLabel(exercise.difficulty)}"
            answers.addAll(List(questions.size) { "" })
            correct.addAll(List(questions.size) { false })
            startedAt = SystemClock.elapsedRealtime()
            showQuestion()
        } catch (_: IllegalArgumentException) {
            showGeneratedError("Bài tập AI chưa hợp lệ. Hãy quay lại tạo bài mới hoặc mở bài khác từ lịch sử.")
        }
    }

    private fun showGeneratedError(message: String) {
        content.removeAllViews()
        content.addView(LearningUi.text(this, message, 16f, LearningUi.red))
        content.addView(LearningUi.button(this, "Quay lại tạo bài").apply { setOnClickListener { finish() } })
    }

    private fun accountStillCurrent(): Boolean {
        if (!generatedExercise || LearningStore.accountKey(this) == practiceAccount) return true
        finish()
        return false
    }

    override fun onResume() {
        super.onResume()
        if (::practiceAccount.isInitialized) accountStillCurrent()
    }

    private fun loadQuestions() {
        content.addView(LearningUi.text(this, "Đang chuẩn bị bài luyện tập…"))
        content.addView(ProgressBar(this))
        val cache = DeckCache(this)
        val account = LearningStore.accountKey(this)
        lifecycleScope.launch {
            val cards = mutableListOf<CardResponse>()
            var usingDownloadedCards = false
            fun downloadedCards(deckId: Long): List<CardResponse> = cache.cards(deckId).also {
                if (it.isNotEmpty()) usingDownloadedCards = true
            }
            val user = SessionManager(this@PracticeActivity).getUser()
            if (user != null && mode in setOf("quiz", "listening", "writing")) {
                val requestedDeck = intent.getLongExtra(EXTRA_DECK_ID, -1)
                val deckIds = if (requestedDeck > 0) listOf(requestedDeck) else {
                    try {
                        val response = ApiClient.service.getDecksByUserId(user.id)
                        if (response.isSuccessful) response.body().orEmpty().take(3).map { it.id }
                        else cache.decks().take(3).map { it.id }
                    } catch (error: CancellationException) { throw error }
                    catch (_: Exception) { cache.decks().take(3).map { it.id } }
                }
                for (deck in deckIds) {
                    val rows = try {
                        val response = ApiClient.service.getCardsByDeckId(deck)
                        if (response.isSuccessful) response.body().orEmpty() else downloadedCards(deck)
                    } catch (error: CancellationException) { throw error }
                    catch (_: Exception) { downloadedCards(deck) }
                    cards.addAll(rows)
                    if (cards.size >= 10) break
                }
            }
            if (LearningStore.accountKey(this@PracticeActivity) != account) {
                finish()
                return@launch
            }
            questions = PracticeContent.questions(mode, cards)
            bankLabel = when {
                !PracticeContent.usesDeckQuestions(mode, cards) -> "Bộ câu hỏi luyện tập mẫu"
                usingDownloadedCards -> "Từ bộ thẻ đã tải trên thiết bị"
                else -> "Từ bộ thẻ của bạn"
            }
            answers.addAll(List(questions.size) { "" })
            correct.addAll(List(questions.size) { false })
            startedAt = SystemClock.elapsedRealtime()
            showQuestion()
        }
    }

    private fun addWritingTabs() {
        if (mode != "writing") return
        val tabs = LinearLayout(this)
        tabs.addView(LearningUi.button(this, "Viết từ").apply { isEnabled = false }, LinearLayout.LayoutParams(0, -2, 1f))
        tabs.addView(LearningUi.button(this, "Viết câu AI", false).apply {
            setOnClickListener { startActivity(Intent(this@PracticeActivity, AiWritingActivity::class.java)); finish() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        content.addView(tabs)
    }

    private fun showQuestion() {
        timer?.cancel()
        content.removeAllViews()
        addWritingTabs()
        if (questions.isEmpty()) return
        val q = questions[index]
        content.addView(LearningUi.text(this, bankLabel, 12f, LearningUi.muted))
        val counter = LearningUi.text(this, "Câu ${index + 1} / ${questions.size}  ·  ${correct.count { it }} điểm", 14f, LearningUi.burgundy, true)
        counter.id = R.id.learning_counter
        content.addView(counter)
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = questions.size; this.progress = index + 1
            progressTintList = android.content.res.ColorStateList.valueOf(LearningUi.burgundy)
        }
        content.addView(progress)
        val card = LearningUi.card(this)
        content.addView(card)
        card.addView(LearningUi.text(this, when(mode) {
            "listening" -> "Nghe rồi chọn từ bạn nghe được"
            "speaking" -> "Đọc rõ câu tiếng Anh dưới đây"
            "writing" -> "Nhập từ tiếng Anh tương ứng"
            else -> "Chọn đáp án đúng"
        }, 12f, LearningUi.muted))
        card.addView(LearningUi.text(this, if (mode == "listening" && !answered) "🎧 Luyện nghe" else q.prompt, 23f, LearningUi.ink, true).apply {
            id = R.id.learning_question
        })
        if (q.hint.isNotBlank() && (mode != "listening" || answered)) card.addView(LearningUi.text(this, q.hint, 14f, LearningUi.muted))
        if (mode in setOf("listening", "speaking")) card.addView(LearningUi.button(this, "▶ Nghe mẫu", false).apply {
            id = R.id.learning_play_audio
            setOnClickListener { tts.speak(q.spokenText.ifBlank { q.answer }) }
        })
        if (mode == "quiz") {
            timerLabel = LearningUi.text(this, "", 14f, LearningUi.burgundy, true)
            card.addView(timerLabel)
            if (!answered) startTimer() else timerLabel?.text = "Đã trả lời"
        }
        val check = LearningUi.button(this, "Kiểm tra").apply {
            id = R.id.learning_check; isEnabled = selected.isNotBlank(); visibility = if (answered) View.GONE else View.VISIBLE
            setOnClickListener { submit(PracticeContent.matches(q.answer, selected)) }
        }
        if (q.choices.isNotEmpty()) {
            q.choices.forEachIndexed { choiceIndex, choice ->
                card.addView(LearningUi.button(this, "${('A'.code + choiceIndex).toChar()}. $choice", choice == selected).apply {
                    isEnabled = !answered
                    contentDescription = choice
                    setOnClickListener { selected = choice; showQuestion() }
                    if (answered && PracticeContent.matches(q.answer, choice)) setTextColor(LearningUi.green)
                })
            }
        } else if (mode == "writing") {
            card.addView(EditText(this).apply {
                id = R.id.learning_answer
                hint = if (generatedExercise) "Nhập từ hoặc cụm từ tiếng Anh…" else "Nhập từ tiếng Anh…"
                textSize = 19f; setSingleLine(true)
                setText(selected); isEnabled = !answered
                addTextChangedListener { selected = it.toString(); check.isEnabled = selected.isNotBlank() }
            })
            card.addView(LearningUi.button(this, "💡 Gợi ý chữ cái", false).apply {
                isEnabled = !answered
                setOnClickListener { toast(q.answer.first() + " " + "_ ".repeat((q.answer.length - 1).coerceAtLeast(0))) }
            })
        } else if (mode == "speaking") {
            card.addView(LearningUi.text(this, "Độ khớp từ được nhận diện; không phải điểm phát âm.", 12f, LearningUi.muted))
            card.addView(LearningUi.button(this, "🎙 Bắt đầu nói").apply {
                id = R.id.learning_speak; isEnabled = !answered
                setOnClickListener {
                    if (ContextCompat.checkSelfPermission(this@PracticeActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) recognizeSpeech()
                    else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            })
            check.visibility = View.GONE
        }
        card.addView(check)
        if (answered) {
            val feedback = LearningUi.card(this)
            feedback.id = R.id.learning_feedback
            feedback.setBackgroundColor(if (correct[index]) Color.rgb(220, 252, 231) else Color.rgb(254, 242, 242))
            feedback.addView(LearningUi.text(this, if (correct[index]) "✓ Chính xác!" else "Đáp án: ${q.answer}", 18f,
                if (correct[index]) LearningUi.green else LearningUi.red, true))
            feedback.addView(LearningUi.text(this, "Bạn trả lời: ${answers[index].ifBlank { "Chưa trả lời" }}"))
            if (q.explanationVi.isNotBlank()) feedback.addView(LearningUi.text(this, "Giải thích: ${q.explanationVi}"))
            if (mode == "speaking") {
                feedback.addView(LearningUi.text(this, "Độ khớp từ: ${PracticeContent.speakingAccuracy(q.answer, answers[index])}%"))
                feedback.addView(LearningUi.text(this, speakingComparison(q.answer, answers[index])))
            }
            content.addView(feedback)
            content.addView(LearningUi.button(this, if (index == questions.lastIndex) "Xem kết quả" else "Câu tiếp theo →").apply {
                id = R.id.learning_next
                setOnClickListener {
                    if (index == questions.lastIndex) showResults() else {
                        index++; answered = false; selected = ""; deadline = 0L; showQuestion()
                    }
                }
            })
        } else content.addView(LearningUi.button(this, "Bỏ qua câu này", false).apply {
            setOnClickListener { selected = ""; submit(false) }
        })
    }

    private fun startTimer() {
        if (deadline == 0L) deadline = SystemClock.elapsedRealtime() + questionTimeMs
        val remaining = deadline - SystemClock.elapsedRealtime()
        if (remaining <= 0) {
            timerLabel?.post { if (!answered && !results) { selected = "Hết giờ"; submit(false) } }
            return
        }
        timerLabel?.text = "⏱ ${(remaining + 999) / 1000}s"
        timer = object : CountDownTimer(remaining, 1_000) {
            override fun onTick(millisUntilFinished: Long) { timerLabel?.text = "⏱ ${(millisUntilFinished + 999) / 1000}s" }
            override fun onFinish() { if (!answered && !results) { selected = "Hết giờ"; submit(false) } }
        }.start()
    }

    private fun submit(isCorrect: Boolean) {
        if (answered || results || !accountStillCurrent()) return
        timer?.cancel(); answered = true
        answers[index] = selected
        correct[index] = isCorrect
        showQuestion()
    }

    private fun recognizeSpeech() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Đọc câu: ${questions[index].answer}")
        }
        try { speechResult.launch(intent) }
        catch (_: Exception) { toast("Thiết bị chưa có ứng dụng nhận diện giọng nói. Vui lòng cài dịch vụ giọng nói hoặc bỏ qua câu.") }
    }

    private fun speakingComparison(target: String, spoken: String): CharSequence {
        val words = spoken.lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9\\s]"), " ").split(Regex("\\s+")).toSet()
        val text = SpannableStringBuilder(target)
        Regex("[A-Za-z0-9]+").findAll(target).forEach { word ->
            text.setSpan(ForegroundColorSpan(if (word.value.lowercase(java.util.Locale.ROOT) in words) LearningUi.green else LearningUi.red),
                word.range.first, word.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return text
    }

    private fun showResults() {
        if (!accountStillCurrent()) return
        results = true; timer?.cancel()
        if (!recorded) {
            recorded = true
            LearningStore(this).recordExercise(mode, correct.count { it }, questions.size,
                ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt())
        }
        content.removeAllViews()
        val header = LearningUi.card(this)
        header.addView(LearningUi.text(this, "Hoàn thành bài luyện tập", 22f, LearningUi.burgundy, true))
        header.addView(LearningUi.text(this, "${correct.count { it }} / ${questions.size} câu đúng", 28f, LearningUi.ink, true).apply { id = R.id.learning_result_score })
        header.addView(LearningUi.text(this, bankLabel, 12f, LearningUi.muted))
        content.addView(header)
        questions.forEachIndexed { i, q ->
            content.addView(LearningUi.card(this).apply {
                addView(LearningUi.text(this@PracticeActivity, "${if (correct[i]) "✓" else "✕"} ${q.prompt}", 16f, if (correct[i]) LearningUi.green else LearningUi.red, true))
                addView(LearningUi.text(this@PracticeActivity, "Bạn trả lời: ${answers[i].ifBlank { "Bỏ qua" }}"))
                addView(LearningUi.text(this@PracticeActivity, "Đáp án: ${q.answer}", 15f, LearningUi.green))
                if (q.explanationVi.isNotBlank()) addView(LearningUi.text(this@PracticeActivity, "Giải thích: ${q.explanationVi}"))
            })
        }
        content.addView(LearningUi.button(this, "Luyện lại").apply {
            id = R.id.learning_retry
            setOnClickListener {
                index = 0; selected = ""; answered = false; results = false; recorded = false; deadline = 0
                answers.indices.forEach { answers[it] = ""; correct[it] = false }
                startedAt = SystemClock.elapsedRealtime(); showQuestion()
            }
        })
        content.addView(LearningUi.button(this, "Về trang trước", false).apply { setOnClickListener { finish() } })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("generated", generatedExercise)
        if (questions.isEmpty()) return
        val rows = JSONArray()
        questions.forEach { q -> rows.put(JSONObject().put("prompt", q.prompt).put("answer", q.answer)
            .put("choices", JSONArray(q.choices)).put("hint", q.hint).put("spoken", q.spokenText)
            .put("explanationVi", q.explanationVi)) }
        outState.putString("questions", rows.toString()); outState.putString("bank", bankLabel)
        outState.putInt("index", index); outState.putString("selected", selected)
        outState.putBoolean("answered", answered); outState.putBoolean("results", results); outState.putBoolean("recorded", recorded)
        outState.putLong("started", startedAt); outState.putLong("deadline", deadline)
        outState.putLong("questionTimeMs", questionTimeMs)
        outState.putStringArrayList("answers", ArrayList(answers)); outState.putBooleanArray("correct", correct.toBooleanArray())
    }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    override fun onDestroy() { timer?.cancel(); tts.shutdown(); super.onDestroy() }
}
