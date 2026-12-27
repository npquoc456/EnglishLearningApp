package com.example.englishlearningsoftware;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class WritingActivity extends AppCompatActivity {
    public static final String EXTRA_AI_MODE = "ai_mode";

    private static final String[][] QUESTIONS = {
        {"Từ vựng",        "vocabulary",    "danh từ",      "She has a large ___ of English words."},
        {"Thành thạo",     "fluent",        "tính từ",      "He speaks ___ English after 2 years."},
        {"Phát âm",        "pronunciation", "danh từ",      "Good ___ helps communication greatly."},
        {"Ngữ pháp",       "grammar",       "danh từ",      "English ___ can be tricky for beginners."},
        {"Sự lĩnh hội",    "comprehension", "danh từ",      "Reading ___ is a key IELTS skill."}
    };

    private int     currentIndex = 0;
    private boolean answered     = false;
    private int     score        = 0;
    private boolean hintShown    = false;

    private final String[] userAnswers    = new String[QUESTIONS.length];
    private final String[] correctAnswers = new String[QUESTIONS.length];
    private final String[] questionLabels = new String[QUESTIONS.length];

    private TextView    tvCounter, tvScore, tvMeaning, tvPartOfSpeech, tvExample, tvHint;
    private ProgressBar progressBar;

    private EditText     etAnswer;
    private TextView     btnShowHint;

    private static final String[] AI_PROMPTS = {
        "Describe your favorite daily habit and why it helps you.",
        "Write about a memorable trip you took with friends or family.",
        "What are the benefits of learning English every day?",
        "Describe your ideal study environment and how you stay focused.",
        "Write a short paragraph introducing yourself for a job interview."
    };
    private int aiPromptIndex = 0;

    private LinearLayout layoutFeedback;
    private TextView     tvFeedbackIcon, tvFeedbackText;
    private Button       btnCheck, btnNext;
    private Button       btnModeWord, btnModeAi, btnChangeAiPrompt, btnAiEvaluate, btnSpeakCorrected;
    private View         layoutWordWriting, layoutWordFooter, layoutAiWriting, layoutAiResult;
    private LinearLayout layoutWritingHistoryList;
    private TextView     tvAiPrompt, tvAiScore, tvAiOriginalMarked, tvAiCorrected, tvAiGrammarErrors, tvAiSpellingErrors, tvAiFeedbackVi;
    private EditText     etAiParagraph;
    private ProgressBar  pbAiLoading;
    private TextToSpeech tts;
    private boolean      ttsReady;
    private String       lastCorrectedText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_writing);
        EdgeToEdgeHelper.apply(findViewById(R.id.writingRoot));

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(Locale.ENGLISH);
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });

        bindViews();
        setupTextWatcher();
        setupImeAction();

        findViewById(R.id.btnWriteBack).setOnClickListener(v -> finish());
        btnShowHint.setOnClickListener(v -> showHint());
        btnCheck.setOnClickListener(v -> checkAnswer());
        btnNext.setOnClickListener(v -> nextQuestion());
        setupAiMode();

        loadQuestion(currentIndex);
    }

    private void setupAiMode() {
        btnModeWord = findViewById(R.id.btnModeWord);
        btnModeAi = findViewById(R.id.btnModeAi);
        layoutWordWriting = findViewById(R.id.layoutWordWriting);
        layoutWordFooter = findViewById(R.id.layoutWordFooter);
        layoutAiWriting = findViewById(R.id.layoutAiWriting);
        layoutAiResult = findViewById(R.id.layoutAiResult);
        tvAiPrompt = findViewById(R.id.tvAiPrompt);
        btnChangeAiPrompt = findViewById(R.id.btnChangeAiPrompt);
        etAiParagraph = findViewById(R.id.etAiParagraph);
        btnAiEvaluate = findViewById(R.id.btnAiEvaluate);
        btnSpeakCorrected = findViewById(R.id.btnSpeakCorrected);
        layoutWritingHistoryList = findViewById(R.id.layoutWritingHistoryList);
        pbAiLoading = findViewById(R.id.pbAiLoading);
        tvAiScore = findViewById(R.id.tvAiScore);
        tvAiOriginalMarked = findViewById(R.id.tvAiOriginalMarked);
        tvAiCorrected = findViewById(R.id.tvAiCorrected);
        tvAiGrammarErrors = findViewById(R.id.tvAiGrammarErrors);
        tvAiSpellingErrors = findViewById(R.id.tvAiSpellingErrors);
        tvAiFeedbackVi = findViewById(R.id.tvAiFeedbackVi);

        tvAiPrompt.setText(AI_PROMPTS[aiPromptIndex]);
        btnModeWord.setOnClickListener(v -> setAiMode(false));
        btnModeAi.setOnClickListener(v -> setAiMode(true));
        btnChangeAiPrompt.setOnClickListener(v -> {
            aiPromptIndex = (aiPromptIndex + 1) % AI_PROMPTS.length;
            tvAiPrompt.setText(AI_PROMPTS[aiPromptIndex]);
            layoutAiResult.setVisibility(View.GONE);
        });
        btnAiEvaluate.setOnClickListener(v -> evaluateWithAi());
        btnSpeakCorrected.setOnClickListener(v -> {
            if (ttsReady && !lastCorrectedText.isEmpty()) {
                tts.speak(lastCorrectedText, TextToSpeech.QUEUE_FLUSH, null, "writing_corrected");
            }
        });
        setAiMode(getIntent().getBooleanExtra(EXTRA_AI_MODE, false));
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }

    private void setAiMode(boolean aiMode) {
        layoutWordWriting.setVisibility(aiMode ? View.GONE : View.VISIBLE);
        layoutWordFooter.setVisibility(aiMode ? View.GONE : View.VISIBLE);
        layoutAiWriting.setVisibility(aiMode ? View.VISIBLE : View.GONE);
        btnModeWord.setBackground(getDrawable(aiMode ? R.drawable.bg_btn_outline : R.drawable.bg_primary_red));
        btnModeWord.setTextColor(Color.parseColor(aiMode ? "#374151" : "#FFFFFF"));
        btnModeAi.setBackground(getDrawable(aiMode ? R.drawable.bg_primary_red : R.drawable.bg_btn_outline));
        btnModeAi.setTextColor(Color.parseColor(aiMode ? "#FFFFFF" : "#374151"));
        if (aiMode) {
            loadWritingHistory();
        }
    }

    private void loadWritingHistory() {
        boolean isPreview = getIntent().getBooleanExtra(HomeActivity.EXTRA_PREVIEW, false);
        if (isPreview || !SessionStore.isSignedIn(this)) {
            layoutWritingHistoryList.removeAllViews();
            TextView tv = new TextView(this);
            tv.setText("Đăng nhập AWS để xem lại lịch sử chấm bài AI.");
            tv.setTextColor(Color.parseColor("#6B7280"));
            tv.setTextSize(12f);
            layoutWritingHistoryList.addView(tv);
            return;
        }
        SessionStore.withFreshToken(this, idToken -> new CloudApi().getWritingHistory(idToken, new CloudApi.JsonCallback() {
            @Override
            public void onSuccess(JSONObject body) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    layoutWritingHistoryList.removeAllViews();
                    JSONArray items = body.optJSONArray("items");
                    if (items == null || items.length() == 0) {
                        TextView tv = new TextView(WritingActivity.this);
                        tv.setText("Chưa có bài viết nào được chấm.");
                        tv.setTextColor(Color.parseColor("#6B7280"));
                        tv.setTextSize(12f);
                        layoutWritingHistoryList.addView(tv);
                        return;
                    }
                    int limit = Math.min(items.length(), 8);
                    for (int i = 0; i < limit; i++) {
                        JSONObject item = items.optJSONObject(i);
                        if (item == null) continue;
                        String userText = item.optString("userText", "");
                        int s = item.optInt("score", 0);
                        String preview = userText.length() > 55 ? userText.substring(0, 55) + "…" : userText;
                        TextView row = new TextView(WritingActivity.this);
                        row.setText(s + "/100  ·  " + preview);
                        row.setTextColor(Color.parseColor("#374151"));
                        row.setTextSize(13f);
                        row.setPadding(6, 12, 6, 12);
                        row.setOnClickListener(v -> renderAiEvaluation(item, userText));
                        layoutWritingHistoryList.addView(row);
                    }
                });
            }

            @Override
            public void onError(int code, String message) {
            }
        }));
    }

    private void renderAiEvaluation(JSONObject body, String fallbackOriginalText) {
        layoutAiResult.setVisibility(View.VISIBLE);
        int s = body.optInt("score", 0);
        tvAiScore.setText("Điểm: " + s + "/100");
        tvAiScore.setTextColor(Color.parseColor(s >= 80 ? "#16A34A" : s >= 60 ? "#D97706" : "#DC2626"));

        JSONArray grammarDetails = body.optJSONArray("grammarDetails");
        JSONArray spellingDetails = body.optJSONArray("spellingDetails");
        String correctedText = body.optString("correctedText", fallbackOriginalText);
        lastCorrectedText = correctedText;

        List<String> originals = new ArrayList<>();
        List<String> corrections = new ArrayList<>();
        collectTerms(grammarDetails, originals, corrections);
        collectTerms(spellingDetails, originals, corrections);

        tvAiOriginalMarked.setText(highlightTerms(
                fallbackOriginalText, originals,
                Color.parseColor("#DC2626"),
                Color.parseColor("#FEE2E2"),
                true, false));
        tvAiCorrected.setText(highlightTerms(
                correctedText, corrections,
                Color.parseColor("#166534"),
                Color.parseColor("#DCFCE7"),
                false, true));
        tvAiGrammarErrors.setText(formatDetailedErrors(
                grammarDetails, body.optJSONArray("grammarErrors")));
        tvAiSpellingErrors.setText(formatDetailedErrors(
                spellingDetails, body.optJSONArray("spellingErrors")));
        tvAiFeedbackVi.setText(body.optString("overallFeedbackVi", ""));
    }

    private void evaluateWithAi() {
        boolean isPreview = getIntent().getBooleanExtra(HomeActivity.EXTRA_PREVIEW, false);
        if (isPreview || !SessionStore.isSignedIn(this)) {
            Toast.makeText(this, "Vui lòng đăng nhập AWS để chấm bài bằng AI.", Toast.LENGTH_SHORT).show();
            return;
        }
        String text = etAiParagraph.getText().toString().trim();
        if (text.length() < 5) {
            Toast.makeText(this, "Vui lòng nhập ít nhất 5 ký tự tiếng Anh.", Toast.LENGTH_SHORT).show();
            return;
        }
        btnAiEvaluate.setEnabled(false);
        pbAiLoading.setVisibility(View.VISIBLE);
        layoutAiResult.setVisibility(View.GONE);

        SessionStore.withFreshToken(this, idToken -> new CloudApi().evaluateWriting(idToken,
                AI_PROMPTS[aiPromptIndex], text, new CloudApi.JsonCallback() {
                    @Override
                    public void onSuccess(JSONObject body) {
                        runOnUiThread(() -> {
                            if (isDestroyed() || isFinishing()) return;
                            btnAiEvaluate.setEnabled(true);
                            pbAiLoading.setVisibility(View.GONE);
                            renderAiEvaluation(body, text);
                            loadWritingHistory();
                        });
                    }

                    @Override
                    public void onError(int code, String message) {
                        runOnUiThread(() -> {
                            if (isDestroyed() || isFinishing()) return;
                            btnAiEvaluate.setEnabled(true);
                            pbAiLoading.setVisibility(View.GONE);
                            Toast.makeText(WritingActivity.this, "Lỗi chấm AI: " + message, Toast.LENGTH_LONG).show();
                        });
                    }
                }));
    }

    private void collectTerms(JSONArray details, List<String> originals, List<String> corrections) {
        if (details == null) return;
        for (int i = 0; i < details.length(); i++) {
            JSONObject obj = details.optJSONObject(i);
            if (obj == null) continue;
            String orig = obj.optString("original", "").trim();
            String corr = obj.optString("correction", "").trim();
            if (!orig.isEmpty()) originals.add(orig);
            if (!corr.isEmpty()) corrections.add(corr);
        }
    }

    private CharSequence highlightTerms(String fullText, List<String> terms,
                                        int textColor, int bgColor,
                                        boolean strike, boolean bold) {
        SpannableStringBuilder ssb = new SpannableStringBuilder(fullText);
        if (terms == null || terms.isEmpty()) {
            return ssb;
        }
        List<String> sorted = new ArrayList<>(terms);
        sorted.sort((a, b) -> Integer.compare(b.length(), a.length()));
        boolean[] used = new boolean[fullText.length()];

        for (String term : sorted) {
            String escaped = Pattern.quote(term);
            Pattern pattern = Pattern.compile("(?i)(?<![A-Za-z0-9])" + escaped + "(?![A-Za-z0-9])");
            Matcher matcher = pattern.matcher(fullText);
            while (matcher.find()) {
                int start = matcher.start();
                int end = matcher.end();
                boolean overlap = false;
                for (int i = start; i < end; i++) {
                    if (used[i]) {
                        overlap = true;
                        break;
                    }
                }
                if (overlap) continue;
                for (int i = start; i < end; i++) used[i] = true;
                ssb.setSpan(new ForegroundColorSpan(textColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ssb.setSpan(new BackgroundColorSpan(bgColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (strike) {
                    ssb.setSpan(new StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (bold) {
                    ssb.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }
        return ssb;
    }

    private CharSequence formatDetailedErrors(JSONArray details, JSONArray fallbackStrings) {
        SpannableStringBuilder ssb = new SpannableStringBuilder();
        int red = Color.parseColor("#DC2626");
        int green = Color.parseColor("#166534");
        int gray = Color.parseColor("#374151");

        if (details != null && details.length() > 0) {
            for (int i = 0; i < details.length(); i++) {
                JSONObject obj = details.optJSONObject(i);
                if (obj == null) continue;
                if (ssb.length() > 0) ssb.append("\n");
                String orig = obj.optString("original", "").trim();
                String corr = obj.optString("correction", "").trim();
                String expl = obj.optString("explanationVi", "").trim();

                ssb.append("• ");
                if (!orig.isEmpty()) {
                    int s = ssb.length();
                    ssb.append(orig);
                    int e = ssb.length();
                    ssb.setSpan(new ForegroundColorSpan(red), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new StrikethroughSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (!orig.isEmpty() && !corr.isEmpty()) {
                    ssb.append(" → ");
                }
                if (!corr.isEmpty()) {
                    int s = ssb.length();
                    ssb.append(corr);
                    int e = ssb.length();
                    ssb.setSpan(new ForegroundColorSpan(green), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (!expl.isEmpty()) {
                    if (!orig.isEmpty() || !corr.isEmpty()) {
                        ssb.append(": ");
                    }
                    int s = ssb.length();
                    ssb.append(expl);
                    int e = ssb.length();
                    ssb.setSpan(new ForegroundColorSpan(gray), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            if (ssb.length() > 0) {
                return ssb;
            }
        }
        return formatErrorList(fallbackStrings);
    }

    private String formatErrorList(JSONArray arr) {
        if (arr == null || arr.length() == 0) {
            return "Không phát hiện lỗi.";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            if (i > 0) sb.append("\n");
            sb.append("• ").append(arr.optString(i, ""));
        }
        return sb.toString();
    }

    private void bindViews() {
        tvCounter       = findViewById(R.id.tvWriteCounter);
        tvScore         = findViewById(R.id.tvWriteScore);
        tvMeaning       = findViewById(R.id.tvWriteMeaning);
        tvPartOfSpeech  = findViewById(R.id.tvWritePartOfSpeech);
        tvExample       = findViewById(R.id.tvWriteExample);
        tvHint          = findViewById(R.id.tvWriteHint);
        progressBar     = findViewById(R.id.writeProgressBar);
        etAnswer        = findViewById(R.id.etWriteAnswer);
        btnShowHint     = (TextView) findViewById(R.id.btnShowHint);
        layoutFeedback  = findViewById(R.id.layoutWriteFeedback);
        tvFeedbackIcon  = (TextView) findViewById(R.id.tvWriteFeedbackIcon);
        tvFeedbackText  = (TextView) findViewById(R.id.tvWriteFeedbackText);
        btnCheck        = findViewById(R.id.btnWriteCheck);
        btnNext         = findViewById(R.id.btnWriteNext);
    }

    private void setupTextWatcher() {
        etAnswer.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (!answered) {
                    boolean hasText = s.toString().trim().length() > 0;
                    btnCheck.setEnabled(hasText);
                    btnCheck.setBackground(getDrawable(
                        hasText ? R.drawable.bg_primary_red : R.drawable.bg_btn_disabled));
                }
            }
        });
    }

    private void setupImeAction() {
        etAnswer.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE && !answered) {
                if (etAnswer.getText().toString().trim().length() > 0) checkAnswer();
                return true;
            }
            return false;
        });
    }

    private void loadQuestion(int index) {
        answered  = false;
        hintShown = false;

        String[] q = QUESTIONS[index];
        int total  = QUESTIONS.length;

        tvCounter.setText((index + 1) + " / " + total);
        progressBar.setProgress((int) (((index + 1) / (float) total) * 100));

        tvMeaning.setText(q[0]);
        tvPartOfSpeech.setText(q[2]);
        tvExample.setText("Ví dụ: " + q[3]);

        questionLabels[index] = q[0] + " → " + q[1];
        correctAnswers[index] = q[1];

        etAnswer.setText("");
        etAnswer.setBackground(getDrawable(R.drawable.bg_writing_input));
        etAnswer.setEnabled(true);
        etAnswer.setHint("Nhập từ tiếng Anh...");

        tvHint.setVisibility(View.INVISIBLE);
        btnShowHint.setEnabled(true);
        btnShowHint.setAlpha(1f);

        layoutFeedback.setVisibility(View.GONE);
        btnCheck.setEnabled(false);
        btnCheck.setBackground(getDrawable(R.drawable.bg_btn_disabled));
        btnCheck.setVisibility(View.VISIBLE);
        btnNext.setVisibility(View.GONE);
    }

    private void showHint() {
        if (hintShown || answered) return;
        hintShown = true;
        String word = QUESTIONS[currentIndex][1];

        StringBuilder sb = new StringBuilder();
        sb.append(Character.toUpperCase(word.charAt(0)));
        for (int i = 1; i < word.length(); i++) {
            sb.append(word.charAt(i) == ' ' ? "  " : " _");
        }
        tvHint.setText(sb.toString());
        tvHint.setVisibility(View.VISIBLE);
        btnShowHint.setEnabled(false);
        btnShowHint.setAlpha(0.5f);
    }

    private void checkAnswer() {
        if (answered) return;
        String userInput = etAnswer.getText().toString().trim();
        if (userInput.isEmpty()) return;

        answered = true;
        userAnswers[currentIndex] = userInput;

        String correct    = QUESTIONS[currentIndex][1];
        boolean isCorrect = correct.equalsIgnoreCase(userInput);

        if (isCorrect) score++;
        tvScore.setText(score + " điểm");

        etAnswer.setEnabled(false);
        if (isCorrect) {
            etAnswer.setBackground(getDrawable(R.drawable.bg_writing_input_correct));
            etAnswer.setTextColor(Color.parseColor("#16A34A"));
        } else {
            etAnswer.setBackground(getDrawable(R.drawable.bg_writing_input_wrong));
            etAnswer.setTextColor(Color.parseColor("#DC2626"));
        }

        layoutFeedback.setVisibility(View.VISIBLE);
        if (isCorrect) {
            layoutFeedback.setBackgroundColor(Color.parseColor("#DCFCE7"));
            tvFeedbackIcon.setText("🎉");
            tvFeedbackText.setText("Chính xác! Câu trả lời: \"" + correct + "\"");
            tvFeedbackText.setTextColor(Color.parseColor("#16A34A"));

            if (!hintShown) { hintShown = true; tvHint.setVisibility(View.INVISIBLE); }
        } else {
            layoutFeedback.setBackgroundColor(Color.parseColor("#FEE2E2"));
            tvFeedbackIcon.setText("❌");
            tvFeedbackText.setText("Chưa đúng! Đáp án: \"" + correct + "\"");
            tvFeedbackText.setTextColor(Color.parseColor("#DC2626"));

            tvHint.setText(correct);
            tvHint.setVisibility(View.VISIBLE);
        }

        btnCheck.setVisibility(View.GONE);
        btnNext.setVisibility(View.VISIBLE);
        boolean isLast = (currentIndex >= QUESTIONS.length - 1);
        btnNext.setText(isLast ? "XEM KẾT QUẢ 🏆" : "CÂU TIẾP THEO ▶");
    }

    private void nextQuestion() {
        if (currentIndex >= QUESTIONS.length - 1) {
            launchResult();
        } else {
            currentIndex++;
            loadQuestion(currentIndex);
        }
    }

    private void launchResult() {
        Intent intent = new Intent(this, ResultActivity.class);
        intent.putExtra(ResultActivity.EXTRA_TYPE,      "Luyện Viết");
        intent.putExtra(ResultActivity.EXTRA_SCORE,     score);
        intent.putExtra(ResultActivity.EXTRA_TOTAL,     QUESTIONS.length);
        intent.putExtra(ResultActivity.EXTRA_QUESTIONS, questionLabels);
        intent.putExtra(ResultActivity.EXTRA_USER_ANS,  userAnswers);
        intent.putExtra(ResultActivity.EXTRA_CORRECT,   correctAnswers);
        startActivity(intent);
        finish();
    }
}
