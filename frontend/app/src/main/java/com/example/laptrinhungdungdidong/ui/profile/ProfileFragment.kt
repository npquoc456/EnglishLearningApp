package com.example.laptrinhungdungdidong.ui.profile

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.api.ApiClient
import com.example.laptrinhungdungdidong.data.learning.DeckCache
import com.example.laptrinhungdungdidong.data.learning.LearningApi
import com.example.laptrinhungdungdidong.data.learning.LearningStore
import com.example.laptrinhungdungdidong.data.models.UserUpdateRequest
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.FragmentProfileBinding
import com.example.laptrinhungdungdidong.ui.auth.LoginActivity
import com.example.laptrinhungdungdidong.utils.AvatarHelper
import com.example.laptrinhungdungdidong.utils.AvatarUploader
import com.example.laptrinhungdungdidong.utils.StudyReminder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.TimeZone

class ProfileFragment : Fragment() {
    private var _binding: FragmentProfileBinding? = null
    private val binding get() = _binding!!
    private lateinit var sessionManager: SessionManager
    private var loading = false
    private var syncLabel: TextView? = null
    private var pendingTest = false
    private val selectAvatar = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) uploadSelectedAvatar(uri)
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (_binding == null) return@registerForActivityResult
        val reminder = StudyReminder(requireContext())
        if (granted) {
            if (pendingTest) showTestNotification() else reminder.schedule()
        } else toast("Chưa cấp quyền thông báo. Bạn có thể bật lại trong cài đặt ứng dụng.")
        pendingTest = false
        updateReminderLabel()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        sessionManager = SessionManager(requireContext())
        loadUserData()
        setupListeners()
        setupLearningPanel()
        refreshStatistics()
    }

    private fun loadUserData() {
        val user = sessionManager.getUser() ?: return
        loading = true
        binding.tvFullName.text = user.fullName ?: "Bạn"
        binding.tvEmail.text = user.email.orEmpty()
        AvatarHelper.load(user.id, binding.ivUserAvatar, viewLifecycleOwner.lifecycleScope)
        binding.tvProfileStreak.text = "${user.currentStreak ?: 0} ngày"
        binding.tvStreakCount.text = "🔥 ${user.currentStreak ?: 0}"
        binding.sbDailyLimit.progress = user.dailyNewCardsLimit ?: 20
        binding.tvDailyCardLimit.text = "${binding.sbDailyLimit.progress} thẻ/ngày"
        binding.swAutoAudio.isChecked = user.autoPlayAudio ?: true
        binding.swOffline.isChecked = DeckCache(requireContext()).enabled()
        updateOfflineLabel()
        updateReminderLabel()
        updateDirectionButtons()
        updateFontButtons()
        loading = false
    }

    private fun refreshStatistics() {
        val user = sessionManager.getUser() ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val store = LearningStore(requireContext())
            store.syncPending()
            if (_binding == null) return@launch
            syncLabel?.text = store.syncStatus()
            val correct = store.sessions().sumOf { session ->
                val items = session.optJSONArray("items")
                if (items == null) 0 else (0 until items.length()).count { items.getJSONObject(it).optBoolean("isCorrect") }
            }
            binding.tvXpStat.text = "⚡ ${(correct + store.exerciseCorrect()) * 10}"
            val reminder = StudyReminder(requireContext())
            if (!sessionManager.isDemoMode() && !reminder.hasConfiguration()) {
                try {
                    val cloud = LearningApi.request(requireContext(), "GET", "streaks")
                    val settings = cloud.optJSONObject("reminder")
                    if (settings != null && !reminder.hasConfiguration()) {
                        reminder.configure(settings.optBoolean("enabled"), settings.optInt("hour", 20), settings.optInt("minute", 30))
                        if (_binding != null) updateReminderLabel()
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Keep the local schedule when cloud settings are unavailable. */ }
            }
            try {
                val stat = ApiClient.service.getStudySummary(user.id)
                if (_binding != null && stat.isSuccessful) binding.tvMasteredStat.text = "🎴 ${stat.body()?.mastered ?: 0}"
                val decks = ApiClient.service.getDecksByUserId(user.id)
                if (_binding != null && decks.isSuccessful) binding.tvSavedCardsStatus.text = "${decks.body().orEmpty().sumOf { it.totalCards ?: 0 }} thẻ ›"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (_binding != null) binding.tvSavedCardsStatus.text = "${DeckCache(requireContext()).decks().size} bộ ngoại tuyến ›" }
        }
    }

    private fun setupListeners() {
        binding.btnEditProfile.setOnClickListener { selectAvatar.launch("image/*") }
        binding.ivUserAvatar.setOnClickListener { selectAvatar.launch("image/*") }
        binding.tvFullName.setOnClickListener { editProfile() }
        binding.sbDailyLimit.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.tvDailyCardLimit.text = "${progress.coerceAtLeast(5)} thẻ/ngày"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) { saveSettings() }
        })
        binding.btnDecreaseLimit.setOnClickListener { binding.sbDailyLimit.progress = (binding.sbDailyLimit.progress - 5).coerceAtLeast(5); saveSettings() }
        binding.btnIncreaseLimit.setOnClickListener { binding.sbDailyLimit.progress = (binding.sbDailyLimit.progress + 5).coerceAtMost(100); saveSettings() }
        binding.swAutoAudio.setOnCheckedChangeListener { _, _ -> if (!loading) saveSettings() }
        binding.btnDirectionEnVi.setOnClickListener { updateUser(UserUpdateRequest(defaultStudyDirection = "EN_TO_VI")) }
        binding.btnDirectionViEn.setOnClickListener { updateUser(UserUpdateRequest(defaultStudyDirection = "VI_TO_EN")) }
        listOf(binding.btnFontS to 0.85f, binding.btnFontM to 1f, binding.btnFontL to 1.2f).forEach { (button, size) ->
            button.setOnClickListener { LearningStore(requireContext()).setFontScale(size); updateFontButtons() }
        }
        binding.tvReminderTime.setOnClickListener { showReminderOptions() }
        binding.tvSavedCardsStatus.setOnClickListener {
            activity?.findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(R.id.bottom_navigation)?.selectedItemId = R.id.nav_decks
        }
        binding.swOffline.setOnCheckedChangeListener { _, enabled ->
            if (loading) return@setOnCheckedChangeListener
            val cache = DeckCache(requireContext())
            if (!enabled) { cache.disable(); updateOfflineLabel(); return@setOnCheckedChangeListener }
            binding.swOffline.isEnabled = false
            viewLifecycleOwner.lifecycleScope.launch {
                try { val total = cache.download(); toast("Đã tải $total thẻ về thiết bị") }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { toast(e.message ?: "Tải chưa hoàn tất"); loading = true; binding.swOffline.isChecked = false; loading = false }
                finally { if (_binding != null) { binding.swOffline.isEnabled = true; updateOfflineLabel() } }
            }
        }
        binding.btnSupport.setOnClickListener {
            AlertDialog.Builder(requireContext()).setTitle("Trợ giúp FLASHCARD VN")
                .setMessage("• Trang chủ → Luyện tập để luyện nghe, nói, đọc, viết và sửa câu AI.\n• Bộ Thẻ → Tạo bộ để thêm từ, IPA, ví dụ và quét ảnh.\n• Thống kê dựa trên kết quả bạn đã làm, lưu riêng từng tài khoản.\n• Chế độ Demo dùng dữ liệu trên thiết bị; AI trực tuyến cần đăng nhập thật.")
                .setPositiveButton("Đóng", null).show()
        }
        binding.btnLogout.setOnClickListener {
            StudyReminder(requireContext()).cancel()
            sessionManager.logout()
            startActivity(Intent(requireContext(), LoginActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK })
        }
    }

    private fun setupLearningPanel() {
        val panel = binding.profileLearningPanel
        panel.addView(Button(requireContext()).apply { text = "Chỉnh sửa tên hồ sơ"; isAllCaps = false; setOnClickListener { editProfile() } })
        panel.addView(Button(requireContext()).apply { text = "Thống kê 20 phiên ôn gần nhất"; isAllCaps = false; setOnClickListener { showAnalytics() } })
        panel.addView(Button(requireContext()).apply { text = "Gửi thông báo nhắc học thử"; isAllCaps = false; setOnClickListener { pendingTest = true; requestNotificationsOrRun() } })
        syncLabel = TextView(requireContext()).apply { text = LearningStore(requireContext()).syncStatus(); textSize = 12f }
        panel.addView(syncLabel)
    }

    private fun editProfile() {
        val input = EditText(requireContext()).apply { setText(sessionManager.getUser()?.fullName.orEmpty()); hint = "Họ và tên" }
        val dialog = AlertDialog.Builder(requireContext()).setTitle("Chỉnh sửa hồ sơ").setView(input)
            .setPositiveButton("Lưu", null).setNegativeButton("Hủy", null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = input.text.toString().trim()
            if (name.isBlank() || name.length > 120) input.error = "Nhập tên từ 1 đến 120 ký tự"
            else { updateUser(UserUpdateRequest(fullName = name)); dialog.dismiss() }
        } }
        dialog.show()
    }

    private fun saveSettings() {
        if (!loading) updateUser(UserUpdateRequest(dailyNewCardsLimit = binding.sbDailyLimit.progress.coerceAtLeast(5), autoPlayAudio = binding.swAutoAudio.isChecked))
    }
    private fun updateUser(request: UserUpdateRequest) {
        val user = sessionManager.getUser() ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val result = ApiClient.service.updateUser(user.id, request)
                check(result.isSuccessful && result.body() != null) { "Máy chủ chưa lưu được thay đổi" }
                sessionManager.saveUser(result.body()!!)
                if (_binding != null) { loadUserData(); toast("Đã lưu cài đặt") }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (_binding != null) { loadUserData(); toast("Chưa lưu: ${e.message}") } }
        }
    }
    private fun updateDirectionButtons() {
        val reverse = sessionManager.getUser()?.defaultStudyDirection == "VI_TO_EN"
        binding.btnDirectionEnVi.alpha = if (reverse) 0.5f else 1f
        binding.btnDirectionViEn.alpha = if (reverse) 1f else 0.5f
    }
    private fun updateFontButtons() {
        val size = LearningStore(requireContext()).fontScale()
        listOf(binding.btnFontS to 0.85f, binding.btnFontM to 1f, binding.btnFontL to 1.2f).forEach { (button, value) -> button.alpha = if (size == value) 1f else 0.5f }
    }
    private fun updateOfflineLabel() {
        val cache = DeckCache(requireContext())
        binding.tvOfflineStatus.text = if (cache.enabled()) "${cache.decks().size} bộ · ${cache.decks().sumOf { cache.cards(it.id).size }} thẻ trên thiết bị" else "Chưa tải bộ thẻ về thiết bị"
    }
    private fun updateReminderLabel() {
        val reminder = StudyReminder(requireContext())
        binding.tvReminderTime.text = if (reminder.isEnabled()) "%02d:%02d mỗi ngày ›".format(reminder.hour(), reminder.minute()) else "Đang tắt ›"
    }
    private fun showReminderOptions() {
        AlertDialog.Builder(requireContext()).setTitle("Nhắc học hằng ngày")
            .setItems(arrayOf("Chọn giờ và bật nhắc học", "Tắt nhắc học", "Gửi thông báo thử")) { _, choice ->
                val reminder = StudyReminder(requireContext())
                when (choice) {
                    0 -> TimePickerDialog(requireContext(), { _, hour, minute ->
                        reminder.configure(true, hour, minute); updateReminderLabel(); pendingTest = false; requestNotificationsOrRun()
                        syncReminder(true, hour, minute)
                    }, reminder.hour(), reminder.minute(), true).show()
                    1 -> { reminder.configure(false, reminder.hour(), reminder.minute()); updateReminderLabel(); syncReminder(false, reminder.hour(), reminder.minute()) }
                    2 -> { pendingTest = true; requestNotificationsOrRun() }
                }
            }.show()
    }
    private fun requestNotificationsOrRun() {
        if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (pendingTest) { showTestNotification(); pendingTest = false }
        else if (!StudyReminder(requireContext()).schedule()) toast("Thông báo đang bị tắt trong cài đặt hệ thống")
    }
    private fun showTestNotification() { toast(if (StudyReminder(requireContext()).sendTest()) "Đã gửi thông báo thử" else "Chưa gửi: thông báo đang bị tắt trong hệ thống") }
    private fun syncReminder(enabled: Boolean, hour: Int, minute: Int) {
        updateUser(UserUpdateRequest(reminderTime = "%02d:%02d".format(hour, minute)))
        if (sessionManager.isDemoMode()) return
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                LearningApi.request(requireContext(), "PUT", "streaks/reminder", JSONObject().put("enabled", enabled)
                    .put("hour", hour).put("minute", minute).put("timezone", TimeZone.getDefault().id))
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (_binding != null) toast("Lịch nhắc đã lưu trên máy; chưa đồng bộ được máy chủ") }
        }
    }
    private fun showAnalytics() {
        val store = LearningStore(requireContext())
        val local = "${store.sessions().size}/20 phiên ôn · ${store.cardCount()} lượt thẻ\n\nTừ hay sai:\n" +
            store.weakWords().take(10).joinToString("\n") { "${it.word}: ${it.wrong}/${it.attempts} lần" }.ifBlank { "Chưa có từ sai" } +
            "\n\nTừ phản hồi chậm:\n" + store.slowWords().joinToString("\n") { "${it.word}: ${"%.1f".format(it.averageMs / 1000.0)} giây" }.ifBlank { "Chưa có dữ liệu" }
        val dialog = AlertDialog.Builder(requireContext()).setTitle("Thống kê học tập").setMessage("Trên thiết bị:\n$local\n\n${store.syncStatus()}")
            .setPositiveButton("Đóng", null).show()
        if (sessionManager.isDemoMode()) return
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val cloud = LearningApi.request(requireContext(), "GET", "analytics/flashcard-summary")
                if (dialog.isShowing) dialog.setMessage("Trên thiết bị:\n$local\n\nMáy chủ: ${cloud.optInt("totalSessions")} phiên · ${cloud.optInt("totalReviews")} lượt · đúng ${cloud.optDouble("overallAccuracy")}%\n${store.syncStatus()}")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (dialog.isShowing) dialog.setMessage("Trên thiết bị:\n$local\n\nChưa tải được thống kê máy chủ. Dữ liệu trên máy vẫn được giữ.") }
        }
    }
    private fun uploadSelectedAvatar(uri: Uri) {
        val user = sessionManager.getUser() ?: return
        val context = requireContext().applicationContext
        binding.btnEditProfile.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val saved = AvatarUploader.upload(context, user.id, uri)
                if (_binding != null) {
                    toast(if (saved) "Đã đổi ảnh đại diện" else "Chưa lưu được ảnh")
                    if (saved) AvatarHelper.load(user.id, binding.ivUserAvatar, viewLifecycleOwner.lifecycleScope)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (_binding != null) toast("Không tải được ảnh đại diện") }
            finally { _binding?.btnEditProfile?.isEnabled = true }
        }
    }
    private fun toast(text: String) { context?.let { Toast.makeText(it, text, Toast.LENGTH_LONG).show() } }
    override fun onDestroyView() { super.onDestroyView(); syncLabel = null; _binding = null }
}
