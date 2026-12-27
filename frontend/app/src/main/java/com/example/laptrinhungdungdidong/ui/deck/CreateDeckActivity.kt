package com.example.laptrinhungdungdidong.ui.deck

import android.Manifest
import com.example.laptrinhungdungdidong.data.learning.LearningApi
import org.json.JSONObject
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.laptrinhungdungdidong.R
import com.example.laptrinhungdungdidong.data.api.ApiClient
import com.example.laptrinhungdungdidong.data.models.CardCreateRequest
import com.example.laptrinhungdungdidong.data.models.DeckCreateRequest
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.example.laptrinhungdungdidong.databinding.ActivityCreateDeckBinding
import com.example.laptrinhungdungdidong.databinding.ItemCreateCardRowBinding
import com.example.laptrinhungdungdidong.utils.EnglishDictionaryHelper
import com.example.laptrinhungdungdidong.utils.GeminiVisionScanner
import com.example.laptrinhungdungdidong.utils.ImageScannerHelper
import com.example.laptrinhungdungdidong.utils.ScanMode
import com.example.laptrinhungdungdidong.utils.ScannedVocabCandidate
import com.example.laptrinhungdungdidong.utils.TtsHelper
import com.google.android.material.chip.Chip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

class CreateDeckActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCreateDeckBinding
    private lateinit var ttsHelper: TtsHelper
    private val cardViews = mutableListOf<ItemCreateCardRowBinding>()
    private val maxCardsPerDeck = 50
    private var cameraImageUri: Uri? = null
    private var currentScanMode = ScanMode.AUTO
    private var lastScannedUri: Uri? = null

    private val takePictureLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success && cameraImageUri != null) {
            processImageWithAi(cameraImageUri!!)
        }
    }

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            processImageWithAi(uri)
        }
    }

    private val requestCameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
            launchCamera()
        } else {
            Toast.makeText(this, "Cần cấp quyền camera để chụp tài liệu từ vựng", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCreateDeckBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ttsHelper = TtsHelper(this)

        // Handle Status Bar & Navigation Bar Insets
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.topBar.updatePadding(top = systemBars.top)
            binding.bottomActions.updatePadding(bottom = systemBars.bottom)
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnClose.setOnClickListener { finish() }
        binding.btnCancel.setOnClickListener { finish() }

        // Start with 1 clean empty card row for the new user
        addCardRow("", "", "", "", "", "")

        binding.btnAddCard.setOnClickListener {
            addCardRow("", "", "", "", "", "")
        }

        // Scan mode selector
        binding.btnScanModeAuto.setOnClickListener {
            currentScanMode = ScanMode.AUTO
            updateScanModeUi()
        updateGeminiKeyButton()

        binding.btnGeminiKey.setOnClickListener { showGeminiKeyDialog() }
        }
        binding.btnScanModeObject.setOnClickListener {
            currentScanMode = ScanMode.OBJECT
            updateScanModeUi()
        updateGeminiKeyButton()

        binding.btnGeminiKey.setOnClickListener { showGeminiKeyDialog() }
        }
        binding.btnScanModeOcr.setOnClickListener {
            currentScanMode = ScanMode.OCR
            updateScanModeUi()
        updateGeminiKeyButton()

        binding.btnGeminiKey.setOnClickListener { showGeminiKeyDialog() }
        }
        updateScanModeUi()
        updateGeminiKeyButton()

        binding.btnGeminiKey.setOnClickListener { showGeminiKeyDialog() }

        // Camera AI buttons
        binding.btnOpenCamera.setOnClickListener { checkPermissionAndLaunchCamera() }
        binding.btnMethodCamera.setOnClickListener { checkPermissionAndLaunchCamera() }
        binding.btnSelectPhoto.setOnClickListener { pickImageLauncher.launch("image/*") }

        // Paste text dialog
        binding.btnMethodPaste.setOnClickListener { showPasteTextDialog() }

        binding.btnSubmitCreateDeck.setOnClickListener {
            submitDeck()
        }
    }

    private fun checkPermissionAndLaunchCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchCamera()
        } else {
            requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun launchCamera() {
        try {
            val photoFile = File.createTempFile("ocr_camera_", ".jpg", cacheDir)
            cameraImageUri = FileProvider.getUriForFile(
                this,
                "${applicationContext.packageName}.fileprovider",
                photoFile
            )
            takePictureLauncher.launch(cameraImageUri)
        } catch (e: Exception) {
            Toast.makeText(this, "Không thể khởi động camera: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateScanModeUi() {
        val activeBg = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(this, R.color.white))
        val inactiveBg = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#33FFFFFF"))
        val activeText = ContextCompat.getColor(this, R.color.primary)
        val inactiveText = ContextCompat.getColor(this, R.color.white)

        val mapping = listOf(
            binding.btnScanModeAuto to ScanMode.AUTO,
            binding.btnScanModeObject to ScanMode.OBJECT,
            binding.btnScanModeOcr to ScanMode.OCR
        )
        for ((btn, mode) in mapping) {
            val selected = mode == currentScanMode
            btn.backgroundTintList = if (selected) activeBg else inactiveBg
            btn.setTextColor(if (selected) activeText else inactiveText)
        }
    }

    private fun updateGeminiKeyButton() {
        val baseUrl = GeminiVisionScanner.getCustomBaseUrl(this)
        val key = GeminiVisionScanner.getApiKey(this)
        binding.btnGeminiKey.text = when {
            baseUrl.isNotBlank() -> "✨ 9Router"
            key.isBlank() -> "🔑 Nhập Key"
            GeminiVisionScanner.isOpenRouterKey(key) -> "✨ OpenRouter"
            else -> "✨ Gemini ON"
        }
    }

    private fun showGeminiKeyDialog() {
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }

        val etBaseUrl = EditText(this).apply {
            hint = "9Router Base URL (vd: http://192.168.1.10:20128/v1)"
            setText(GeminiVisionScanner.getCustomBaseUrl(this@CreateDeckActivity))
            setSingleLine(true)
        }
        val etModel = EditText(this).apply {
            hint = "Model 9Router (vd: gpt-4o-mini hoặc tên combo)"
            setText(GeminiVisionScanner.getCustomModel(this@CreateDeckActivity))
            setSingleLine(true)
        }
        val etKey = EditText(this).apply {
            hint = "API Key (9Router sk-..., OpenRouter sk-or-..., Gemini)"
            setText(GeminiVisionScanner.getApiKey(this@CreateDeckActivity))
            setSelection(text.length)
            setSingleLine(true)
        }

        container.addView(etBaseUrl)
        container.addView(etModel)
        container.addView(etKey)

        AlertDialog.Builder(this)
            .setTitle("Cấu hình AI Vision (9Router / OpenRouter / Gemini)")
            .setMessage("• Dùng 9Router + ChatGPT: nhập IP máy tính chạy 9Router (vd http://192.168.x.x:20128/v1; Emulator dùng 10.0.2.2:20128/v1), tên model và key từ Dashboard.\n• Dùng OpenRouter / Gemini: để trống 2 ô đầu, chỉ dán API Key.")
            .setView(container)
            .setPositiveButton("Lưu") { _, _ ->
                GeminiVisionScanner.saveConfig(
                    this,
                    apiKey = etKey.text.toString(),
                    baseUrl = etBaseUrl.text.toString(),
                    model = etModel.text.toString()
                )
                updateGeminiKeyButton()
                val msg = if (GeminiVisionScanner.hasApiKey(this)) {
                    "Đã bật quét ảnh bằng ${GeminiVisionScanner.getProviderName(this)}!"
                } else {
                    "Đã chuyển về AI Offline"
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Xóa cấu hình") { _, _ ->
                GeminiVisionScanner.saveConfig(this, "", "", "")
                updateGeminiKeyButton()
                Toast.makeText(this, "Đã xóa cấu hình, dùng AI Offline", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun processImageWithAi(uri: Uri, mode: ScanMode = currentScanMode) {
        lastScannedUri = uri
        val provider = GeminiVisionScanner.getProviderName(this)
        val statusMsg = when {
            GeminiVisionScanner.hasApiKey(this) -> "Đang phân tích ảnh bằng $provider..."
            mode == ScanMode.OBJECT -> "Đang nhận diện vật thể bằng AI Offline..."
            mode == ScanMode.OCR -> "Đang quét văn bản bằng AI OCR..."
            else -> "Đang phân tích ảnh bằng AI Offline..."
        }
        Toast.makeText(this, statusMsg, Toast.LENGTH_SHORT).show()
        binding.btnOpenCamera.isEnabled = false
        binding.btnOpenCamera.text = "⏳ Đang quét AI..."
        binding.btnSelectPhoto.isEnabled = false

        lifecycleScope.launch {
            try {
                val outcome = ImageScannerHelper.scanImageDetailed(this@CreateDeckActivity, uri, mode)
                if (isFinishing || isDestroyed) return@launch
                if (!outcome.fallbackNotice.isNullOrBlank()) {
                    Toast.makeText(this@CreateDeckActivity, outcome.fallbackNotice, Toast.LENGTH_LONG).show()
                }
                if (outcome.candidates.isEmpty()) {
                    showNoScanResultDialog(mode)
                } else {
                    showScanResultsDialog(outcome.candidates, mode, outcome.providerLabel)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(this@CreateDeckActivity, "Lỗi phân tích ảnh: ${e.message}", Toast.LENGTH_LONG).show()
                }
            } finally {
                if (!isFinishing && !isDestroyed) {
                    binding.btnOpenCamera.isEnabled = true
                    binding.btnOpenCamera.text = "📷 Mở Camera ngay"
                    binding.btnSelectPhoto.isEnabled = true
                }
            }
        }
    }

    private fun showNoScanResultDialog(failedMode: ScanMode) {
        val altMode = if (failedMode == ScanMode.OBJECT) ScanMode.OCR else ScanMode.OBJECT
        val altLabel = if (altMode == ScanMode.OBJECT) "Quét vật thể" else "Quét văn bản"
        val builder = AlertDialog.Builder(this)
            .setTitle("Không nhận diện được từ vựng")
            .setMessage("Ảnh chưa đủ rõ hoặc không tìm thấy vật thể/chữ phù hợp. Bạn có thể thử chế độ $altLabel trên chính ảnh này hoặc chụp lại rõ hơn.")
            .setNegativeButton("Đóng", null)
        val uri = lastScannedUri
        if (uri != null) {
            builder.setPositiveButton("Thử $altLabel") { _, _ ->
                currentScanMode = altMode
                updateScanModeUi()
        updateGeminiKeyButton()

        binding.btnGeminiKey.setOnClickListener { showGeminiKeyDialog() }
                processImageWithAi(uri, altMode)
            }
        }
        builder.show()
    }

    private fun showScanResultsDialog(
        candidates: List<ScannedVocabCandidate>,
        usedMode: ScanMode,
        providerLabel: String
    ) {
        val labels = candidates.map { c ->
            val defText = c.definition.ifBlank { "chưa có nghĩa" }
            if (c.source == "OBJECT" && c.confidence != null) {
                "${c.term} (${(c.confidence * 100).toInt()}%) — $defText"
            } else {
                "${c.term} — $defText"
            }
        }.toTypedArray()

        val checked = BooleanArray(candidates.size) { true }
        val altMode = if (usedMode == ScanMode.OBJECT) ScanMode.OCR else ScanMode.OBJECT
        val altLabel = if (altMode == ScanMode.OBJECT) "Thử Quét vật thể" else "Thử Quét văn bản"

        val builder = AlertDialog.Builder(this)
            .setTitle("Kết quả $providerLabel (${candidates.size} từ)")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Thêm vào bộ thẻ") { _, _ ->
                val selected = candidates.filterIndexed { idx, _ -> checked[idx] }
                if (selected.isNotEmpty()) {
                    populateScannedCandidates(selected)
                } else {
                    Toast.makeText(this, "Chưa chọn từ nào để thêm", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Hủy", null)

        val uri = lastScannedUri
        if (uri != null) {
            builder.setNeutralButton(altLabel) { _, _ ->
                currentScanMode = altMode
                updateScanModeUi()
        updateGeminiKeyButton()

        binding.btnGeminiKey.setOnClickListener { showGeminiKeyDialog() }
                processImageWithAi(uri, altMode)
            }
        }
        builder.show()
    }

    private fun populateScannedCandidates(candidates: List<ScannedVocabCandidate>) {
        if (cardViews.size == 1) {
            val first = cardViews.first()
            if (first.etTerm.text.isNullOrBlank() && first.etDefinition.text.isNullOrBlank()) {
                binding.llCardsContainer.removeView(first.root)
                cardViews.clear()
            }
        }

        val remainingSlots = (maxCardsPerDeck - cardViews.size).coerceAtLeast(0)
        val accepted = candidates.take(remainingSlots)
        if (accepted.isEmpty()) {
            Toast.makeText(this, "Mỗi bộ thẻ tối đa $maxCardsPerDeck thẻ", Toast.LENGTH_SHORT).show()
            return
        }

        for (item in accepted) {
            addCardRow(
                term = item.term,
                definition = item.definition,
                phonetic = item.phonetic,
                wordType = item.wordType.ifBlank { "noun" },
                example = "",
                synonyms = ""
            )
        }

        val message = if (accepted.size < candidates.size) {
            "Đã thêm ${accepted.size}/${candidates.size} thẻ (giới hạn $maxCardsPerDeck thẻ/bộ)"
        } else {
            "Đã thêm ${accepted.size} thẻ từ vựng!"
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun showPasteTextDialog() {
        val input = EditText(this).apply {
            hint = "Ví dụ:\nhome: nhà\npencil: bút chì\napple: quả táo"
            minLines = 6
            setPadding(40, 30, 40, 30)
        }

        AlertDialog.Builder(this)
            .setTitle("Dán danh sách từ vựng")
            .setMessage("Mỗi dòng 1 từ kèm nghĩa (ngăn cách bởi dấu hai chấm : hoặc gạch ngang -)")
            .setView(input)
            .setPositiveButton("Trích xuất thành thẻ") { _, _ ->
                val pasted = input.text.toString()
                if (pasted.isNotBlank()) {
                    parseAndPopulateExtractedText(pasted)
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun parseAndPopulateExtractedText(rawText: String) {
        val lines = rawText.split("\n")
        val pairs = mutableListOf<Pair<String, String>>()

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            // Split by : or - or – or =
            val parts = trimmed.split(Regex("[:–\\-=]"), limit = 2)
            if (parts.size >= 2) {
                val term = parts[0].trim()
                val def = parts[1].trim()
                if (term.isNotEmpty() && def.isNotEmpty()) {
                    pairs.add(Pair(term, def))
                }
            } else {
                // If line contains multiple spaces / tabs
                val spaced = trimmed.split(Regex("\\s{2,}|\t"))
                if (spaced.size >= 2 && spaced[0].isNotBlank() && spaced[1].isNotBlank()) {
                    pairs.add(Pair(spaced[0].trim(), spaced[1].trim()))
                }
            }
        }

        if (pairs.isEmpty()) {
            Toast.makeText(this, "Không tìm thấy cặp từ : nghĩa hợp lệ (VD: home: nhà)", Toast.LENGTH_LONG).show()
            return
        }

        // If the first card row is still completely empty, remove it so we don't have an empty first card
        if (cardViews.size == 1) {
            val first = cardViews.first()
            if (first.etTerm.text.isNullOrBlank() && first.etDefinition.text.isNullOrBlank()) {
                binding.llCardsContainer.removeView(first.root)
                cardViews.clear()
            }
        }

        // Avoid creating hundreds of complex views from an OCR image on low-RAM phones.
        val remainingSlots = (maxCardsPerDeck - cardViews.size).coerceAtLeast(0)
        val acceptedPairs = pairs.take(remainingSlots)
        if (acceptedPairs.isEmpty()) {
            Toast.makeText(this, "Mỗi bộ thẻ tối đa $maxCardsPerDeck thẻ", Toast.LENGTH_SHORT).show()
            return
        }
        for (pair in acceptedPairs) {
            addCardRow(
                term = pair.first,
                definition = pair.second,
                phonetic = "",
                wordType = "noun",
                example = "",
                synonyms = ""
            )
        }

        val message = if (acceptedPairs.size < pairs.size) {
            "Đã thêm ${acceptedPairs.size}/${pairs.size} thẻ (giới hạn $maxCardsPerDeck thẻ/bộ)"
        } else {
            "Đã thêm ${acceptedPairs.size} thẻ từ vựng!"
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun addCardRow(
        term: String,
        definition: String,
        phonetic: String,
        wordType: String,
        example: String,
        synonyms: String
    ) {
        if (cardViews.size >= maxCardsPerDeck) {
            Toast.makeText(this, "Giới hạn $maxCardsPerDeck thẻ/bộ", Toast.LENGTH_SHORT).show()
            return
        }
        val index = cardViews.size + 1
        val rowBinding = ItemCreateCardRowBinding.inflate(LayoutInflater.from(this), binding.llCardsContainer, false)

        rowBinding.tvCardIndexBadge.text = index.toString()
        rowBinding.tvCardTitle.text = "Thẻ số $index"
        rowBinding.etTerm.setText(term)
        rowBinding.etDefinition.setText(definition)
        rowBinding.etPhonetic.setText(phonetic)
        rowBinding.etWordType.setText(wordType)
        rowBinding.etExample.setText(example)
        rowBinding.etSynonyms.setText(synonyms)

        // Gợi ý định nghĩa tiếng Việt tự động khi người dùng gõ từ tiếng Anh bằng Google Dịch
        var searchJob: Runnable? = null
        val searchHandler = android.os.Handler(android.os.Looper.getMainLooper())

        val performLookup = { query: String ->
            EnglishDictionaryHelper.lookup(query) { suggestion ->
                if (!isFinishing && !isDestroyed && rowBinding in cardViews) {
                    val currentText = rowBinding.etTerm.text.toString().trim()
                    if (currentText.equals(query, ignoreCase = true) && suggestion != null && suggestion.definitions.isNotEmpty()) {
                        rowBinding.layoutMeaningSuggestions.visibility = android.view.View.VISIBLE
                        rowBinding.chipGroupSuggestions.removeAllViews()

                        for (def in suggestion.definitions) {
                            val chip = Chip(this@CreateDeckActivity).apply {
                                text = def
                                textSize = 12f
                                chipBackgroundColor = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#EEF2FF"))
                                setTextColor(android.graphics.Color.parseColor("#9C1C40"))
                                chipStrokeColor = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#E0E7FF"))
                                chipStrokeWidth = 2f
                                isClickable = true
                                isCheckable = false

                                setOnClickListener {
                                    rowBinding.etDefinition.setText(def)
                                    if (rowBinding.etPhonetic.text.isNullOrBlank() && suggestion.phonetic != null) {
                                        rowBinding.etPhonetic.setText(suggestion.phonetic)
                                    }
                                    if (rowBinding.etWordType.text.isNullOrBlank() && suggestion.wordType != null) {
                                        rowBinding.etWordType.setText(suggestion.wordType)
                                    }
                                    rowBinding.layoutMeaningSuggestions.visibility = android.view.View.GONE
                                }
                            }
                            rowBinding.chipGroupSuggestions.addView(chip)
                        }
                    } else if (currentText.isEmpty()) {
                        rowBinding.layoutMeaningSuggestions.visibility = android.view.View.GONE
                    }
                }
            }
        }

        rowBinding.etTerm.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim() ?: ""
                searchJob?.let { searchHandler.removeCallbacks(it) }

                if (query.isEmpty()) {
                    rowBinding.layoutMeaningSuggestions.visibility = android.view.View.GONE
                    return
                }

                // Debounce 500ms để giảm request khi người dùng đang gõ phím
                val job = Runnable { performLookup(query) }
                searchJob = job
                searchHandler.postDelayed(job, 500)
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        // Nút dịch nhanh bằng Google Dịch
        rowBinding.btnQuickTranslate.setOnClickListener {
            val word = rowBinding.etTerm.text.toString().trim()
            if (word.isBlank()) {
                Toast.makeText(this, "Vui lòng nhập thuật ngữ tiếng Anh trước", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            Toast.makeText(this, "Đang dịch bằng Google Dịch...", Toast.LENGTH_SHORT).show()
            EnglishDictionaryHelper.lookup(word) { suggestion ->
                if (!isFinishing && !isDestroyed && suggestion != null) {
                    val def = suggestion.definitions.firstOrNull()
                    if (!def.isNullOrBlank()) {
                        rowBinding.etDefinition.setText(def)
                    }
                    if (rowBinding.etPhonetic.text.isNullOrBlank() && suggestion.phonetic != null) {
                        rowBinding.etPhonetic.setText(suggestion.phonetic)
                    }
                    if (rowBinding.etWordType.text.isNullOrBlank() && suggestion.wordType != null) {
                        rowBinding.etWordType.setText(suggestion.wordType)
                    }
                    Toast.makeText(this, "Đã dịch thành công!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Không tìm thấy bản dịch", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val enrichButton = com.google.android.material.button.MaterialButton(this).apply {
            text = "✨ Điền IPA, nghĩa & ví dụ bằng AI"; isAllCaps = false
            setOnClickListener {
                val word = rowBinding.etTerm.text.toString().trim()
                if (word.isBlank()) { rowBinding.etTerm.error = "Nhập từ tiếng Anh trước"; return@setOnClickListener }
                isEnabled = false; text = "Đang bổ sung bằng AI..."
                lifecycleScope.launch {
                    try {
                        val data = LearningApi.request(this@CreateDeckActivity, "POST", "flashcards/enrich", JSONObject().put("word", word))
                        if (rowBinding in cardViews && rowBinding.etTerm.text.toString().trim() == word) {
                            val ipa = data.optString("ipa", data.optString("ipaPronunciation", ""))
                            if (ipa.isNotBlank()) rowBinding.etPhonetic.setText(ipa)
                            rowBinding.etDefinition.setText(data.optString("meaning", data.optString("definition", "")))
                            rowBinding.etExample.setText(data.optString("exampleSentence", data.optString("example", "")))
                            val type = data.optString("wordType", data.optString("type"))
                            if (type.isNotBlank()) rowBinding.etWordType.setText(type)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { Toast.makeText(this@CreateDeckActivity, "Chưa bổ sung được AI: ${e.message}", Toast.LENGTH_LONG).show() }
                    finally { isEnabled = true; text = "✨ Điền IPA, nghĩa & ví dụ bằng AI" }
                }
            }
        }
        (rowBinding.root.getChildAt(0) as? android.widget.LinearLayout)?.addView(enrichButton)

        // Text-to-speech button to pronounce English term
        rowBinding.btnSpeakCardTerm.setOnClickListener {
            val word = rowBinding.etTerm.text.toString().trim()
            if (word.isNotBlank()) {
                ttsHelper.speak(word)
            } else {
                Toast.makeText(this, "Vui lòng nhập thuật ngữ tiếng Anh để nghe phát âm", Toast.LENGTH_SHORT).show()
            }
        }

        rowBinding.btnDeleteCard.setOnClickListener {
            if (cardViews.size > 1) {
                binding.llCardsContainer.removeView(rowBinding.root)
                cardViews.remove(rowBinding)
                updateCardIndices()
            } else {
                Toast.makeText(this, "Bộ thẻ cần ít nhất 1 thẻ từ vựng", Toast.LENGTH_SHORT).show()
            }
        }

        cardViews.add(rowBinding)
        binding.llCardsContainer.addView(rowBinding.root)
        updateHeaderAndButton()
    }

    private fun updateCardIndices() {
        cardViews.forEachIndexed { idx, row ->
            val num = idx + 1
            row.tvCardIndexBadge.text = num.toString()
            row.tvCardTitle.text = "Thẻ số $num"
        }
        updateHeaderAndButton()
    }

    private fun updateHeaderAndButton() {
        val count = cardViews.size
        binding.tvCardsListHeader.text = "DANH SÁCH THẺ TỪ VỰNG ($count)"
        binding.btnSubmitCreateDeck.text = "✓  Tạo bộ thẻ ($count từ)"
    }

    private fun submitDeck() {
        val title = binding.etDeckTitle.text.toString().trim()
        if (title.isEmpty()) {
            binding.etDeckTitle.error = "Vui lòng nhập tên bộ thẻ"
            return
        }

        val validCards = cardViews.mapNotNull { row ->
            val t = row.etTerm.text.toString().trim()
            val d = row.etDefinition.text.toString().trim()
            val p = row.etPhonetic.text.toString().trim()
            val w = row.etWordType.text.toString().trim()
            if (t.isNotEmpty() && d.isNotEmpty()) {
                CardCreateRequest(
                    deckId = 0L,
                    term = t,
                    definition = d,
                    ipaPronunciation = p.ifEmpty { null },
                    wordType = w.ifEmpty { null },
                    exampleSentence = row.etExample.text.toString().trim().ifEmpty { null },
                    synonyms = row.etSynonyms.text.toString().trim().ifEmpty { null }
                )
            } else null
        }

        if (validCards.isEmpty()) {
            Toast.makeText(this, "Vui lòng nhập ít nhất 1 thuật ngữ và định nghĩa hợp lệ", Toast.LENGTH_SHORT).show()
            return
        }

        val user = SessionManager(this).getUser()
        if (user == null) {
            Toast.makeText(this, "Vui lòng đăng nhập lại", Toast.LENGTH_SHORT).show()
            return
        }

        binding.btnSubmitCreateDeck.isEnabled = false
        binding.btnSubmitCreateDeck.text = "Đang lưu bộ thẻ..."

        lifecycleScope.launch {
            try {
                val deckReq = DeckCreateRequest(
                    userId = user.id,
                    title = title,
                    categoryTag = "Từ vựng",
                    visibility = "PUBLIC"
                )
                val deckRes = ApiClient.service.createDeck(deckReq)
                if (deckRes.isSuccessful && deckRes.body() != null) {
                    val createdDeck = deckRes.body()!!
                    for ((idx, cardReq) in validCards.withIndex()) {
                        val cReq = CardCreateRequest(
                            deckId = createdDeck.id,
                            term = cardReq.term,
                            definition = cardReq.definition,
                            ipaPronunciation = cardReq.ipaPronunciation,
                            wordType = cardReq.wordType,
                            exampleSentence = cardReq.exampleSentence,
                            synonyms = cardReq.synonyms,
                            orderIndex = idx + 1
                        )
                        val cardResult = ApiClient.service.createCard(cReq)
                        if (!cardResult.isSuccessful) {
                            throw IllegalStateException("Không thể lưu thẻ số ${idx + 1} (HTTP ${cardResult.code()})")
                        }
                    }
                    Toast.makeText(this@CreateDeckActivity, "Tạo bộ thẻ thành công!", Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    Toast.makeText(this@CreateDeckActivity, "Không thể lưu bộ thẻ lên server", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Toast.makeText(this@CreateDeckActivity, "Lưu chưa hoàn tất: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                binding.btnSubmitCreateDeck.isEnabled = true
                updateHeaderAndButton()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ttsHelper.shutdown()
    }
}
