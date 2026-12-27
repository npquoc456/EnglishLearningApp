package com.example.englishlearningsoftware;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class SpeakingActivity extends AppCompatActivity {
    private static final String[][] PROMPTS = {
        {"I practice speaking English every day.", "Tôi luyện nói tiếng Anh mỗi ngày."},
        {"Could you speak a little more slowly?", "Bạn có thể nói chậm hơn một chút không?"},
        {"Reading books helps me expand my vocabulary.", "Đọc sách giúp tôi mở rộng vốn từ vựng."},
        {"I have a reservation for two tonight.", "Tôi có đặt bàn cho hai người tối nay."},
        {"Consistent effort leads to great success.", "Nỗ lực bền bỉ dẫn đến thành công lớn."}
    };

    private int currentIndex = 0;
    private int score = 0;
    private final String[] userAnswers = new String[PROMPTS.length];
    private final String[] correctAnswers = new String[PROMPTS.length];
    private final String[] questionLabels = new String[PROMPTS.length];
    private final boolean[] scoredCurrent = new boolean[PROMPTS.length];

    private TextToSpeech tts;
    private boolean ttsReady;
    private TextView tvCounter, tvSentence, tvMeaning, tvStatus, tvResult;
    private ProgressBar progressBar;
    private Button btnNext;

    private ActivityResultLauncher<String> micPermissionLauncher;
    private ActivityResultLauncher<Intent> speechLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_speaking);
        EdgeToEdgeHelper.apply(findViewById(R.id.speakingRoot));

        tvCounter = findViewById(R.id.tvSpeakCounter);
        tvSentence = findViewById(R.id.tvSpeakSentence);
        tvMeaning = findViewById(R.id.tvSpeakMeaning);
        tvStatus = findViewById(R.id.tvSpeakStatus);
        tvResult = findViewById(R.id.tvSpeakResult);
        progressBar = findViewById(R.id.speakProgressBar);
        btnNext = findViewById(R.id.btnSpeakNext);

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(Locale.ENGLISH);
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });

        micPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> {
                    if (granted) {
                        launchSpeechRecognizer();
                    } else {
                        Toast.makeText(this, "Cần quyền micro để luyện nói.", Toast.LENGTH_SHORT).show();
                    }
                });

        speechLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        ArrayList<String> matches = result.getData()
                                .getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                        if (matches != null && !matches.isEmpty()) {
                            handleSpokenText(matches.get(0));
                        }
                    }
                });

        findViewById(R.id.btnSpeakBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnSpeakSample).setOnClickListener(v -> {
            if (ttsReady) {
                tts.speak(PROMPTS[currentIndex][0], TextToSpeech.QUEUE_FLUSH, null, "speak_sample");
            }
        });
        findViewById(R.id.btnStartMic).setOnClickListener(v -> startSpeaking());
        btnNext.setOnClickListener(v -> nextPrompt());

        loadPrompt(0);
    }

    private void loadPrompt(int index) {
        String[] item = PROMPTS[index];
        tvCounter.setText((index + 1) + " / " + PROMPTS.length);
        progressBar.setProgress((int) (((index + 1) / (float) PROMPTS.length) * 100));
        tvSentence.setText(item[0]);
        tvMeaning.setText(item[1]);
        tvStatus.setText("Nhấn nút micro và đọc rõ câu phía trên.");
        tvResult.setVisibility(View.GONE);
        questionLabels[index] = item[0];
        correctAnswers[index] = item[0];
        btnNext.setText(index >= PROMPTS.length - 1 ? "XEM KẾT QUẢ 🏆" : "CÂU TIẾP THEO ▶");
    }

    private void startSpeaking() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO);
            return;
        }
        launchSpeechRecognizer();
    }

    private void launchSpeechRecognizer() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Đọc: " + PROMPTS[currentIndex][0]);
        try {
            speechLauncher.launch(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Thiết bị chưa hỗ trợ nhận diện giọng nói.", Toast.LENGTH_LONG).show();
        }
    }

    private void handleSpokenText(String spoken) {
        String target = PROMPTS[currentIndex][0];
        int accuracy = evaluateSpokenWords(target, spoken);
        userAnswers[currentIndex] = spoken;
        if (accuracy >= 60 && !scoredCurrent[currentIndex]) {
            score++;
            scoredCurrent[currentIndex] = true;
        }
        tvStatus.setText("Độ khớp: " + accuracy + "%  ·  Bạn nói: \"" + spoken + "\"");
        tvResult.setText(highlightComparison(target, spoken));
        tvResult.setVisibility(View.VISIBLE);
    }

    static int evaluateSpokenWords(String target, String spoken) {
        String[] targetTokens = normalizeTokens(target);
        if (targetTokens.length == 0) return 0;
        Set<String> spokenSet = new HashSet<>();
        for (String w : normalizeTokens(spoken)) {
            spokenSet.add(w);
        }
        int matched = 0;
        for (String word : targetTokens) {
            if (spokenSet.contains(word)) {
                matched++;
            }
        }
        return (int) Math.round((matched * 100.0) / targetTokens.length);
    }

    private CharSequence highlightComparison(String target, String spoken) {
        Set<String> spokenSet = new HashSet<>();
        for (String w : normalizeTokens(spoken)) {
            spokenSet.add(w);
        }
        SpannableStringBuilder ssb = new SpannableStringBuilder();
        int green = Color.parseColor("#16A34A");
        int red = Color.parseColor("#DC2626");
        for (String raw : target.split("\\s+")) {
            if (ssb.length() > 0) ssb.append(" ");
            String clean = raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
            int s = ssb.length();
            ssb.append(raw);
            int e = ssb.length();
            ssb.setSpan(new ForegroundColorSpan(spokenSet.contains(clean) ? green : red),
                    s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return ssb;
    }

    private static String[] normalizeTokens(String text) {
        if (text == null || text.trim().isEmpty()) return new String[0];
        String cleaned = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ").trim();
        if (cleaned.isEmpty()) return new String[0];
        return cleaned.split("\\s+");
    }

    private void nextPrompt() {
        if (currentIndex >= PROMPTS.length - 1) {
            Intent intent = new Intent(this, ResultActivity.class);
            intent.putExtras(getIntent());
            intent.putExtra(ResultActivity.EXTRA_TYPE, "Luyện Nói");
            intent.putExtra(ResultActivity.EXTRA_SCORE, score);
            intent.putExtra(ResultActivity.EXTRA_TOTAL, PROMPTS.length);
            intent.putExtra(ResultActivity.EXTRA_QUESTIONS, questionLabels);
            intent.putExtra(ResultActivity.EXTRA_USER_ANS, userAnswers);
            intent.putExtra(ResultActivity.EXTRA_CORRECT, correctAnswers);
            startActivity(intent);
            finish();
        } else {
            currentIndex++;
            loadPrompt(currentIndex);
        }
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
}
