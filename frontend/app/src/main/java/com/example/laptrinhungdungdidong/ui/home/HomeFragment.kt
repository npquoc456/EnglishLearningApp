package com.example.laptrinhungdungdidong.ui.home

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import android.widget.LinearLayout
import android.widget.EditText
import android.widget.TextView
import android.widget.Button
import android.text.Editable
import android.text.TextWatcher
import androidx.appcompat.app.AlertDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.learning.LearningApi
import com.example.laptrinhungdungdidong.data.learning.DeckCache
import com.example.laptrinhungdungdidong.ui.learning.PracticeActivity
import com.example.laptrinhungdungdidong.ui.learning.AiWritingActivity
import com.example.laptrinhungdungdidong.ui.learning.AiExerciseActivity
import com.example.laptrinhungdungdidong.utils.StudyReminder
import com.example.laptrinhungdungdidong.data.learning.LearningSearch
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.laptrinhungdungdidong.data.api.ApiClient
import com.example.laptrinhungdungdidong.data.models.CardResponse
import com.example.laptrinhungdungdidong.data.models.DeckResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.FragmentHomeBinding
import com.example.laptrinhungdungdidong.ui.adapters.UrgentCardAdapter
import com.example.laptrinhungdungdidong.ui.deck.CreateDeckActivity
import com.example.laptrinhungdungdidong.ui.study.StudyActivity
import com.example.laptrinhungdungdidong.utils.TtsHelper
import com.example.laptrinhungdungdidong.utils.AvatarHelper
import kotlinx.coroutines.launch

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var sessionManager: SessionManager
    private lateinit var ttsHelper: TtsHelper
    private lateinit var urgentAdapter: UrgentCardAdapter
    private var availableDecks: List<DeckResponse> = emptyList()
    private var learningStatus: TextView? = null
    private var firstDeckId: Long? = null
    private var firstDeckTitle: String? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        sessionManager = SessionManager(requireContext())
        ttsHelper = TtsHelper(requireContext())
        sessionManager.getUser()?.let { AvatarHelper.load(it.id, binding.ivAvatar, viewLifecycleOwner.lifecycleScope) }
        binding.btnAvatar.setOnClickListener {
            (activity as? com.example.laptrinhungdungdidong.MainActivity)
                ?.findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(
                    com.example.laptrinhungdungdidong.R.id.bottom_navigation)
                ?.selectedItemId = com.example.laptrinhungdungdidong.R.id.nav_profile
        }

        setupUrgentRecyclerView()
        setupLearningPanel()

        binding.btnCreateDeckFromHome.setOnClickListener {
            startActivity(Intent(requireContext(), CreateDeckActivity::class.java))
        }

        binding.btnStartSRS.setOnClickListener {
            if (firstDeckId != null) {
                val intent = Intent(requireContext(), StudyActivity::class.java).apply {
                    putExtra("DECK_ID", firstDeckId)
                    putExtra("DECK_TITLE", firstDeckTitle ?: "Bộ thẻ")
                }
                startActivity(intent)
            } else {
                Toast.makeText(requireContext(), "Hãy tạo bộ thẻ đầu tiên của bạn!", Toast.LENGTH_SHORT).show()
                startActivity(Intent(requireContext(), CreateDeckActivity::class.java))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        loadUserData()
        loadHomeData()
        StudyReminder(requireContext()).schedule()
        viewLifecycleOwner.lifecycleScope.launch {
            val store = LearningStore(requireContext())
            store.syncPending()
            learningStatus?.text = store.syncStatus()
        }
    }

    private fun setupLearningPanel() {
        val panel = binding.learningPanel
        fun label(text: String, size: Float = 14f) = TextView(requireContext()).apply {
            this.text = text; textSize = size
            setTextColor(requireContext().getColor(com.example.laptrinhungdungdidong.R.color.text_primary))
            setPadding(0, 8, 0, 8)
        }
        panel.addView(label("LUYỆN TẬP", 16f))
        panel.addView(Button(requireContext()).apply {
            id = com.example.laptrinhungdungdidong.R.id.ai_exercise_home
            text = "Tạo bài tập bằng AI"; isAllCaps = false
            setTextColor(requireContext().getColor(com.example.laptrinhungdungdidong.R.color.primary))
            setOnClickListener { startActivity(Intent(requireContext(), AiExerciseActivity::class.java)) }
        })
        panel.addView(label("Chọn chủ đề, độ khó và số câu hỏi cho bài luyện mới.", 12f))
        val search = EditText(requireContext()).apply { hint = "Tìm bài tập (có hoặc không dấu)"; setSingleLine(true) }
        panel.addView(search)
        val filters = ChipGroup(requireContext()).apply { isSingleSelection = true; isSelectionRequired = true }
        var selected = "Tất cả"
        val entries = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        val exercises = listOf(
            Triple("quiz", "Trắc nghiệm từ vựng", "Đọc"),
            Triple("fill_blank", "Điền từ vào câu", "Đọc"),
            Triple("listening", "Nghe và chọn từ", "Nghe"),
            Triple("writing", "Viết từ tiếng Anh", "Viết"),
            Triple("ai", "Luyện viết câu AI · Sửa ngữ pháp & chính tả", "Viết"),
            Triple("speaking", "Luyện nói tiếng Anh", "Nói")
        )
        fun render() {
            entries.removeAllViews()
            val query = LearningSearch.normalize(search.text.toString())
            exercises.filter { (_, title, skill) -> (selected == "Tất cả" || skill == selected) &&
                LearningSearch.normalize("$title $skill").contains(query) }.forEach { (mode, title, _) ->
                entries.addView(Button(requireContext()).apply {
                    text = title; isAllCaps = false
                    setTextColor(requireContext().getColor(com.example.laptrinhungdungdidong.R.color.primary))
                    setOnClickListener { if (mode == "ai") startActivity(Intent(requireContext(), AiWritingActivity::class.java)) else launchPractice(mode) }
                })
            }
            if (entries.childCount == 0) entries.addView(label("Không có bài tập phù hợp"))
        }
        listOf("Tất cả", "Nghe", "Nói", "Đọc", "Viết").forEachIndexed { index, skill ->
            filters.addView(Chip(requireContext()).apply {
                id = View.generateViewId(); text = skill; isCheckable = true; isChecked = index == 0
                setOnClickListener { selected = skill; render() }
            })
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render() }
            override fun afterTextChanged(s: Editable?) {}
        })
        panel.addView(filters); panel.addView(entries); render()
        panel.addView(Button(requireContext()).apply { text = "Thống kê & ôn từ yếu"; isAllCaps = false; setOnClickListener { showAnalytics() } })
        learningStatus = label(LearningStore(requireContext()).syncStatus(), 12f)
        panel.addView(learningStatus)
    }

    private fun launchPractice(mode: String) {
        fun open(deck: DeckResponse?) {
            startActivity(Intent(requireContext(), PracticeActivity::class.java).apply {
                putExtra(PracticeActivity.EXTRA_MODE, mode)
                if (deck != null) { putExtra("DECK_ID", deck.id); putExtra("DECK_TITLE", deck.title) }
            })
        }
        if (availableDecks.isEmpty()) { open(null); return }
        AlertDialog.Builder(requireContext()).setTitle("Chọn bộ từ để luyện tập")
            .setItems(availableDecks.map { it.title }.toTypedArray()) { _, index -> open(availableDecks[index]) }
            .setNegativeButton("Hủy", null).show()
    }

    private fun showAnalytics() {
        val store = LearningStore(requireContext())
        val sessions = store.sessions()
        val weak = store.weakWords()
        val slow = store.slowWords()
        val text = buildString {
            append("${sessions.size}/20 phiên ôn gần nhất · ${store.cardCount()} lượt thẻ\n")
            append("${store.exerciseCount()} bài tập đã hoàn thành\n\n")
            append("Từ hay sai\n")
            append(if (weak.isEmpty()) "Chưa có từ sai" else weak.take(10).joinToString("\n") { "${it.word}: sai ${it.wrong}/${it.attempts}" })
            append("\n\nTừ quyết định chậm\n")
            append(if (slow.isEmpty()) "Chưa có dữ liệu thời gian" else slow.joinToString("\n") { "${it.word}: ${"%.1f".format(it.averageMs / 1000.0)} giây" })
            append("\n\n${store.syncStatus()}")
        }
        AlertDialog.Builder(requireContext()).setTitle("Tiến bộ thực tế trên thiết bị").setMessage(text)
            .setPositiveButton("Ôn từ yếu") { _, _ ->
                val deckIds = weak.map { it.deckId }.filter { it > 0 }.distinct()
                if (deckIds.isEmpty()) Toast.makeText(requireContext(), "Hãy đánh giá thẻ trong bộ từ để có danh sách ôn từ yếu", Toast.LENGTH_LONG).show()
                else AlertDialog.Builder(requireContext()).setTitle("Chọn bộ có từ yếu")
                    .setItems(deckIds.map { id -> availableDecks.firstOrNull { it.id == id }?.title ?: "Bộ thẻ #$id" }.toTypedArray()) { _, index ->
                        startActivity(Intent(requireContext(), StudyActivity::class.java)
                            .putExtra("DECK_ID", deckIds[index]).putExtra("DECK_TITLE", "Ôn từ yếu").putExtra(StudyActivity.EXTRA_WEAK_ONLY, true))
                    }.setNegativeButton("Hủy", null).show()
            }.setNegativeButton("Đóng", null).show()
    }

    private fun setupUrgentRecyclerView() {
        urgentAdapter = UrgentCardAdapter(
            cards = emptyList(),
            onPracticeClick = { card ->
                val intent = Intent(requireContext(), StudyActivity::class.java).apply {
                    putExtra("DECK_ID", card.deckId)
                    putExtra("CARD_TERM", card.term)
                }
                startActivity(intent)
            },
            onAudioClick = { card ->
                ttsHelper.speak(card.term)
            }
        )
        binding.rvUrgentCards.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = urgentAdapter
        }
    }

    private fun loadUserData() {
        val user = sessionManager.getUser()
        if (user != null) {
            val to = java.util.Date()
            val from = java.util.Calendar.getInstance().apply {
                add(java.util.Calendar.DAY_OF_YEAR, -6)
            }.time
            val dateFormat = java.text.SimpleDateFormat("d 'Thg' M", java.util.Locale.forLanguageTag("vi-VN"))
            binding.tvWeeklyDateRange.text = dateFormat.format(from) + " – " + dateFormat.format(to)
            val name = user.fullName ?: "Bạn"
            val firstName = name.split(" ").lastOrNull() ?: name
            binding.tvGreetingSub.text = "CHÀO ${firstName.uppercase()}, SẴN SÀNG BỨT PHÁ?"
            val streak = user.currentStreak ?: 0
            binding.tvHeaderStreak.text = "$streak ngày"

            if (streak > 0) {
                binding.tvBannerStreakTitle.text = "Phong độ tuần này rất tốt!"
                binding.tvBannerStreakSub.text = "Chuỗi học tập hiện tại: $streak ngày liên tiếp"
                binding.tvStreakCardTitle.text = "Chuỗi $streak ngày liên tục! ✪"
                binding.tvStreakCardSub.text = "Duy trì ôn tập đều đặn mỗi ngày"
                binding.tvHeatStreak.text = "$streak ngày liên tiếp 🔥"
            } else {
                binding.tvBannerStreakTitle.text = "Chào mừng bạn mới!"
                binding.tvBannerStreakSub.text = "Bắt đầu học thẻ từ vựng để kích hoạt chuỗi trí nhớ."
                binding.tvStreakCardTitle.text = "Bắt đầu chuỗi học tập! ✪"
                binding.tvStreakCardSub.text = "Học hôm nay để kích hoạt chuỗi đầu tiên"
                binding.tvHeatStreak.text = "0 ngày liên tiếp 🔥"
            }
        }
    }

    private fun loadHomeData() {
        val user = sessionManager.getUser() ?: return
        val context = requireContext().applicationContext
        val account = LearningStore.accountKey(context)
        val cache = DeckCache(context)
        viewLifecycleOwner.lifecycleScope.launch {
            var showingDownloadedDecks = false
            binding.btnStartSRS.text = "▶ Ôn ngay  ~5 phút"
            try {
                val decksRes = ApiClient.service.getDecksByUserId(user.id)
                if (_binding == null || LearningStore.accountKey(context) != account) return@launch
                if (!decksRes.isSuccessful || decksRes.body() == null) throw java.io.IOException("Không tải được bộ thẻ")
                if (decksRes.isSuccessful && decksRes.body() != null && decksRes.body()!!.isNotEmpty()) {
                    val decks = decksRes.body()!!
                    availableDecks = decks
                    val first = decks.first()
                    firstDeckId = first.id
                    firstDeckTitle = first.title
                    val totalCards = decks.sumOf { it.totalCards ?: 0 }

                    if (totalCards > 0) {
                        binding.tvDueCardCount.text = "$totalCards thẻ cần ôn"
                        binding.layoutSRSAction.visibility = View.VISIBLE
                        binding.layoutNoCardsDue.visibility = View.GONE
                        binding.layoutSRSControls.visibility = View.VISIBLE
                        binding.pbSRS.max = totalCards
                        binding.pbSRS.progress = 0
                        binding.tvSrsMastered.text = "● Đã thuộc: 0"
                        binding.tvSrsLearning.text = "● Đang học: $totalCards"
                        binding.tvSrsNew.text = "● Mới: $totalCards"
                    } else {
                        // User has deck(s), but 0 cards: hide "Ôn ngay" (Ảnh 1)
                        firstDeckId = first.id
                        firstDeckTitle = first.title
                        binding.tvDueCardCount.text = "0 thẻ cần ôn"
                        binding.layoutSRSAction.visibility = View.GONE
                        binding.layoutNoCardsDue.visibility = View.VISIBLE
                        binding.layoutSRSControls.visibility = View.GONE
                        binding.pbSRS.progress = 0
                        binding.tvSrsMastered.text = "● Đã thuộc: 0"
                        binding.tvSrsLearning.text = "● Đang học: 0"
                        binding.tvSrsNew.text = "● Mới: 0"
                    }
                } else {
                    // No decks: 0 cards, hide "Ôn ngay" (Ảnh 1)
                    availableDecks = emptyList()
                    firstDeckId = null
                    firstDeckTitle = null
                    binding.tvDueCardCount.text = "0 thẻ cần ôn"
                    binding.layoutSRSAction.visibility = View.GONE
                    binding.layoutNoCardsDue.visibility = View.VISIBLE
                    binding.layoutSRSControls.visibility = View.GONE
                    binding.pbSRS.progress = 0
                    binding.tvSrsMastered.text = "● Đã thuộc: 0"
                    binding.tvSrsLearning.text = "● Đang học: 0"
                    binding.tvSrsNew.text = "● Mới: 0"
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (_binding == null || LearningStore.accountKey(context) != account) return@launch
                showingDownloadedDecks = true
                availableDecks = cache.decks()
                val first = availableDecks.firstOrNull { cache.cards(it.id).isNotEmpty() }
                firstDeckId = first?.id
                firstDeckTitle = first?.title
                val downloadedCards = availableDecks.sumOf { cache.cards(it.id).size }
                binding.tvDueCardCount.text = if (downloadedCards == 0) "Chưa có thẻ tải về để đọc ngoại tuyến" else "$downloadedCards thẻ đã tải · đọc ngoại tuyến"
                binding.btnStartSRS.text = "Đọc thẻ đã tải"
                binding.layoutSRSAction.visibility = if (first == null) View.GONE else View.VISIBLE
                binding.layoutNoCardsDue.visibility = if (first == null) View.VISIBLE else View.GONE
                binding.layoutSRSControls.visibility = View.GONE
                binding.pbSRS.progress = 0
                binding.tvSrsMastered.text = "● Đã thuộc: 0"
                binding.tvSrsLearning.text = "● Đang học: 0"
                binding.tvSrsNew.text = "● Mới: 0"
            }

            // Real SRS counters; no guessed "mastered" or fake completion progress.
            if (!showingDownloadedDecks) try {
                val summaryResponse = ApiClient.service.getStudySummary(user.id)
                if (summaryResponse.isSuccessful) {
                    val stat = summaryResponse.body()
                    if (stat != null) {
                        val due = stat.due.toInt()
                        val total = stat.total.toInt()
                        binding.tvDueCardCount.text = "$due thẻ cần ôn"
                        binding.tvUrgentBadge.text = "$due từ"
                        binding.layoutSRSAction.visibility = if (due > 0) View.VISIBLE else View.GONE
                        binding.layoutNoCardsDue.visibility = if (due > 0) View.GONE else View.VISIBLE
                        binding.layoutSRSControls.visibility = if (total > 0) View.VISIBLE else View.GONE
                        binding.pbSRS.max = total.coerceAtLeast(1)
                        binding.pbSRS.progress = stat.mastered.toInt()
                        binding.tvSrsMastered.text = "● Đã thuộc: ${stat.mastered}"
                        binding.tvSrsLearning.text = "● Đang học: ${stat.learning}"
                        binding.tvSrsNew.text = "● Mới: ${stat.newCards}"
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
            }

            // Refresh streak/profile values from RDS after a completed study session.
            try {
                val freshUser = ApiClient.service.getUserById(user.id)
                if (freshUser.isSuccessful && freshUser.body() != null) {
                    sessionManager.saveUser(freshUser.body()!!)
                    loadUserData()
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
            }

            // Real study stats for this user
            try {
                val sessionsRes = ApiClient.service.getSessionsByUserId(user.id)
                if (sessionsRes.isSuccessful && sessionsRes.body() != null && sessionsRes.body()!!.isNotEmpty()) {
                    val cutoff = java.util.Calendar.getInstance().apply {
                        add(java.util.Calendar.DAY_OF_YEAR, -7)
                    }.time
                    val parser = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
                    val sessions = sessionsRes.body()!!.filter { session ->
                        try {
                            val raw = session.studiedAt?.take(19) ?: ""
                            parser.parse(raw)?.after(cutoff) == true
                        } catch (_: Exception) { false }
                    }
                    val totalReviewed = sessions.sumOf { it.totalCards }
                    val totalCorrect = sessions.sumOf { it.correctCards }
                    val totalMinutes = sessions.sumOf { (it.durationSeconds ?: 0) / 60 }
                    val accuracy = if (totalReviewed > 0) (totalCorrect * 100 / totalReviewed) else 0

                    binding.tvWeeklyReviewedCards.text = "$totalReviewed"
                    binding.tvWeeklyReviewedSub.text = "+$totalReviewed thẻ"
                    binding.tvWeeklyAccuracy.text = "$accuracy%"
                    binding.tvWeeklyStudyTime.text = "${totalMinutes}p"
                    binding.tvWeeklyStudyTimeSub.text = "$totalMinutes phút"
                } else {
                    binding.tvWeeklyReviewedCards.text = "0"
                    binding.tvWeeklyReviewedSub.text = "+0 thẻ"
                    binding.tvWeeklyAccuracy.text = "0%"
                    binding.tvWeeklyStudyTime.text = "0p"
                    binding.tvWeeklyStudyTimeSub.text = "0 phút"
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                binding.tvWeeklyReviewedCards.text = "0"
                binding.tvWeeklyAccuracy.text = "0%"
                binding.tvWeeklyStudyTime.text = "0p"
            }

            if (!sessionManager.isDemoMode()) {
                try {
                    val streaks = LearningApi.request(requireContext(), "GET", "streaks")
                    val streak = streaks.optInt("currentStreak")
                    binding.tvHeaderStreak.text = "$streak ngày"
                    binding.tvHeatStreak.text = "$streak ngày liên tiếp 🔥"
                    binding.tvStreakCardTitle.text = if (streak > 0) "Chuỗi $streak ngày liên tục! ✪" else "Bắt đầu chuỗi học tập! ✪"
                    binding.tvStreakCardSub.text = if (streaks.optBoolean("learnedToday")) "Đã hoàn thành hoạt động học hôm nay" else "Học hôm nay để giữ chuỗi"
                    val days = streaks.optJSONArray("last7Days")
                    val dots = listOf(binding.dotDay1, binding.dotDay2, binding.dotDay3, binding.dotDay4, binding.dotDay5, binding.dotDay6, binding.dotDay7)
                    val heat = listOf(binding.heatDay2, binding.heatDay3, binding.heatDay4, binding.heatDay5, binding.heatDay6, binding.heatDay7, binding.root.findViewById<TextView>(com.example.laptrinhungdungdidong.R.id.heatDayCN))
                    if (days != null) for (i in 0 until minOf(7, days.length())) {
                        val day = days.getJSONObject(i)
                        val active = day.optBoolean("active")
                        dots[i].setBackgroundResource(if (active) com.example.laptrinhungdungdidong.R.drawable.bg_burgundy_button else com.example.laptrinhungdungdidong.R.drawable.bg_pill_gray)
                        val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(day.optString("date"))
                        if (date != null) {
                            val calendar = java.util.Calendar.getInstance().apply { time = date }
                            val index = (calendar.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
                            heat[index].text = if (active) day.optInt("activitiesCount").toString() else "-"
                            heat[index].setBackgroundResource(if (active) com.example.laptrinhungdungdidong.R.drawable.bg_pill_red else com.example.laptrinhungdungdidong.R.drawable.bg_pill_gray)
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { /* Existing card streak remains visible if learning server is offline. */ }
            }

            // Urgent cards
            binding.rvUrgentCards.visibility = View.GONE
            binding.tvEmptyHomeUrgent.visibility = View.VISIBLE
            // Badge already set from SRS due-count when the API is available.
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        ttsHelper.shutdown()
        learningStatus = null
        _binding = null
    }
}
