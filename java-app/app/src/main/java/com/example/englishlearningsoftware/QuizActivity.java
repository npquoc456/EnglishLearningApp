package com.example.englishlearningsoftware;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public class QuizActivity extends AppCompatActivity {

    private static final String[][] DEFAULT_QUESTIONS = {
        {
            "What is the meaning of the word 'vocabulary'?",
            "Từ vựng", "Quyển sách", "Bảng đen", "Cái bàn", "0"
        },
        {
            "Choose the correct meaning of 'fluent':",
            "Lỏng lẻo", "Thành thạo, trôi chảy", "Khó hiểu", "Im lặng", "1"
        },
        {
            "What does 'pronunciation' mean?",
            "Ngữ pháp", "Giao tiếp", "Phát âm", "Chính tả", "2"
        },
        {
            "The word 'comprehension' means:",
            "Nghe", "Nói", "Viết", "Hiểu biết, sự lĩnh hội", "3"
        },
        {
            "What is the meaning of 'bilingual'?",
            "Nói được hai ngôn ngữ", "Học rất chăm", "Người mới học", "Dịch thuật", "0"
        }
    };

    private final String[][] questions = new String[5][];
    private int currentIndex   = 0;
    private int selectedOption = -1;
    private boolean answered   = false;
    private int score          = 0;
    private CountDownTimer countDownTimer;
    private static final long TIMER_MS = 30_000L;

    private final String[] userAnswers    = new String[5];
    private final String[] correctAnswers = new String[5];
    private final String[] questionLabels = new String[5];

    private TextView tvCounter, tvTimer, tvQuestion, tvTopic;
    private ProgressBar progressBar;

    private LinearLayout[] optionLayouts;
    private TextView[]     tvLetters, tvOptions, tvIcons;

    private LinearLayout layoutFeedback;
    private TextView     tvFeedbackIcon, tvFeedbackText;
    private Button       btnCheck, btnNext;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_quiz);
        EdgeToEdgeHelper.apply(findViewById(R.id.quizRoot));

        buildSessionQuestions();
        bindViews();
        setupOptionClickListeners();

        findViewById(R.id.btnQuizBack).setOnClickListener(v -> finish());
        btnCheck.setOnClickListener(v -> checkAnswer());
        btnNext.setOnClickListener(v -> nextQuestion());

        loadQuestion(currentIndex);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cancelTimer();
    }

    private void bindViews() {
        tvCounter    = findViewById(R.id.tvQuizCounter);
        tvTimer      = findViewById(R.id.tvQuizTimer);
        tvQuestion   = findViewById(R.id.tvQuizQuestion);
        tvTopic      = findViewById(R.id.tvQuizTopic);
        progressBar  = findViewById(R.id.quizProgressBar);

        optionLayouts = new LinearLayout[]{
            findViewById(R.id.optionA),
            findViewById(R.id.optionB),
            findViewById(R.id.optionC),
            findViewById(R.id.optionD)
        };
        tvLetters = new TextView[]{
            findViewById(R.id.tvLetterA),
            findViewById(R.id.tvLetterB),
            findViewById(R.id.tvLetterC),
            findViewById(R.id.tvLetterD)
        };
        tvOptions = new TextView[]{
            findViewById(R.id.tvOptionA),
            findViewById(R.id.tvOptionB),
            findViewById(R.id.tvOptionC),
            findViewById(R.id.tvOptionD)
        };
        tvIcons = new TextView[]{
            findViewById(R.id.tvIconA),
            findViewById(R.id.tvIconB),
            findViewById(R.id.tvIconC),
            findViewById(R.id.tvIconD)
        };

        layoutFeedback  = findViewById(R.id.layoutQuizFeedback);
        tvFeedbackIcon  = (TextView) findViewById(R.id.tvQuizFeedbackIcon);
        tvFeedbackText  = (TextView) findViewById(R.id.tvQuizFeedbackText);
        btnCheck        = findViewById(R.id.btnQuizCheck);
        btnNext         = findViewById(R.id.btnQuizNext);
    }

    private void setupOptionClickListeners() {
        for (int i = 0; i < optionLayouts.length; i++) {
            final int idx = i;
            optionLayouts[i].setOnClickListener(v -> {
                if (!answered) selectOption(idx);
            });
        }
    }

    private void selectOption(int idx) {
        selectedOption = idx;
        for (int i = 0; i < 4; i++) {
            optionLayouts[i].setBackground(getDrawable(R.drawable.bg_quiz_option));
            tvLetters[i].setBackground(getDrawable(R.drawable.bg_letter_badge));
            tvLetters[i].setTextColor(Color.parseColor("#374151"));
            tvOptions[i].setTextColor(Color.parseColor("#111827"));
        }
        optionLayouts[idx].setBackground(getDrawable(R.drawable.bg_quiz_option_selected));
        tvLetters[idx].setBackground(getDrawable(R.drawable.bg_letter_badge_selected));
        tvLetters[idx].setTextColor(Color.WHITE);
        tvOptions[idx].setTextColor(Color.parseColor("#4F46E5"));

        btnCheck.setEnabled(true);
        btnCheck.setBackground(getDrawable(R.drawable.bg_primary_red));
    }

    private void buildSessionQuestions() {
        List<String[]> pool = new ArrayList<>();
        List<Flashcard> cards = new FlashcardDbHelper(this).getAllFlashcards();
        if (cards.size() >= 4) {
            Collections.shuffle(cards, new Random());
            int count = Math.min(cards.size(), 3);
            for (int i = 0; i < count; i++) {
                Flashcard target = cards.get(i);
                List<String> distractors = new ArrayList<>();
                for (Flashcard other : cards) {
                    if (other != target && other.getMeaning() != null && !other.getMeaning().trim().isEmpty()) {
                        distractors.add(other.getMeaning().trim());
                    }
                }
                Collections.shuffle(distractors);
                if (distractors.size() >= 3) {
                    List<String> opts = new ArrayList<>();
                    opts.add(target.getMeaning().trim());
                    opts.add(distractors.get(0));
                    opts.add(distractors.get(1));
                    opts.add(distractors.get(2));
                    Collections.shuffle(opts);
                    int correctIdx = opts.indexOf(target.getMeaning().trim());
                    pool.add(new String[]{
                        "What is the meaning of '" + target.getWord() + "'?",
                        opts.get(0), opts.get(1), opts.get(2), opts.get(3),
                        String.valueOf(correctIdx)
                    });
                }
            }
        }
        for (String[] dq : DEFAULT_QUESTIONS) {
            if (pool.size() >= questions.length) break;
            pool.add(dq);
        }
        for (int i = 0; i < questions.length; i++) {
            questions[i] = pool.get(i);
        }
    }

    private void loadQuestion(int index) {
        cancelTimer();
        answered       = false;
        selectedOption = -1;

        String[] q = questions[index];
        int total  = questions.length;

        tvCounter.setText((index + 1) + " / " + total);
        progressBar.setProgress((int) (((index + 1) / (float) total) * 100));
        tvQuestion.setText(q[0]);

        questionLabels[index] = q[0];
        correctAnswers[index] = q[Integer.parseInt(q[5]) + 1];

        String[] labels = {"A", "B", "C", "D"};
        for (int i = 0; i < 4; i++) {
            tvLetters[i].setText(labels[i]);
            tvOptions[i].setText(q[i + 1]);
            tvIcons[i].setText("");
            tvIcons[i].setVisibility(View.INVISIBLE);
            optionLayouts[i].setBackground(getDrawable(R.drawable.bg_quiz_option));
            tvLetters[i].setBackground(getDrawable(R.drawable.bg_letter_badge));
            tvLetters[i].setTextColor(Color.parseColor("#374151"));
            tvOptions[i].setTextColor(Color.parseColor("#111827"));
            optionLayouts[i].setEnabled(true);
        }

        btnCheck.setEnabled(false);
        btnCheck.setBackground(getDrawable(R.drawable.bg_btn_disabled));
        btnCheck.setVisibility(View.VISIBLE);
        btnNext.setVisibility(View.GONE);
        layoutFeedback.setVisibility(View.GONE);

        startTimer();
    }

    private void checkAnswer() {
        if (answered || selectedOption < 0) return;
        answered = true;
        cancelTimer();

        int correctIdx = Integer.parseInt(questions[currentIndex][5]);
        boolean isCorrect = (selectedOption == correctIdx);
        if (isCorrect) score++;

        userAnswers[currentIndex] = questions[currentIndex][selectedOption + 1];

        for (int i = 0; i < 4; i++) {
            optionLayouts[i].setEnabled(false);
            tvIcons[i].setVisibility(View.VISIBLE);
            if (i == correctIdx) {
                optionLayouts[i].setBackground(getDrawable(R.drawable.bg_quiz_option_correct));
                tvLetters[i].setBackground(getDrawable(R.drawable.bg_letter_badge_correct));
                tvLetters[i].setTextColor(Color.WHITE);
                tvOptions[i].setTextColor(Color.parseColor("#16A34A"));
                tvIcons[i].setText("✓");
                tvIcons[i].setTextColor(Color.parseColor("#16A34A"));
            } else if (i == selectedOption) {
                optionLayouts[i].setBackground(getDrawable(R.drawable.bg_quiz_option_wrong));
                tvLetters[i].setBackground(getDrawable(R.drawable.bg_letter_badge_wrong));
                tvLetters[i].setTextColor(Color.WHITE);
                tvOptions[i].setTextColor(Color.parseColor("#DC2626"));
                tvIcons[i].setText("✗");
                tvIcons[i].setTextColor(Color.parseColor("#DC2626"));
            } else {
                tvIcons[i].setVisibility(View.INVISIBLE);
            }
        }

        layoutFeedback.setVisibility(View.VISIBLE);
        if (isCorrect) {
            layoutFeedback.setBackgroundColor(Color.parseColor("#DCFCE7"));
            tvFeedbackIcon.setText("🎉");
            tvFeedbackText.setText("Chính xác! Rất giỏi!");
            tvFeedbackText.setTextColor(Color.parseColor("#16A34A"));
        } else {
            layoutFeedback.setBackgroundColor(Color.parseColor("#FEE2E2"));
            tvFeedbackIcon.setText("❌");
            tvFeedbackText.setText("Chưa đúng! Đáp án: " + questions[currentIndex][correctIdx + 1]);
            tvFeedbackText.setTextColor(Color.parseColor("#DC2626"));
        }

        btnCheck.setVisibility(View.GONE);
        btnNext.setVisibility(View.VISIBLE);
        boolean isLast = (currentIndex >= questions.length - 1);
        btnNext.setText(isLast ? "XEM KẾT QUẢ 🏆" : "CÂU TIẾP THEO ▶");
    }

    private void nextQuestion() {
        if (currentIndex >= questions.length - 1) {
            launchResult();
        } else {
            currentIndex++;
            loadQuestion(currentIndex);
        }
    }

    private void startTimer() {
        countDownTimer = new CountDownTimer(TIMER_MS, 1000) {
            @Override
            public void onTick(long ms) {
                long s = ms / 1000;
                tvTimer.setText(String.format("%02d:%02d", s / 60, s % 60));
                tvTimer.setTextColor(s <= 10
                    ? Color.parseColor("#DC2626")
                    : Color.parseColor("#92400E"));
            }
            @Override
            public void onFinish() {
                tvTimer.setText("00:00");
                if (!answered) {
                    int correctIdx = Integer.parseInt(questions[currentIndex][5]);
                    userAnswers[currentIndex] = "(hết giờ)";
                    answered = true;
                    optionLayouts[correctIdx].setBackground(getDrawable(R.drawable.bg_quiz_option_correct));
                    tvLetters[correctIdx].setBackground(getDrawable(R.drawable.bg_letter_badge_correct));
                    tvLetters[correctIdx].setTextColor(Color.WHITE);
                    layoutFeedback.setVisibility(View.VISIBLE);
                    layoutFeedback.setBackgroundColor(Color.parseColor("#FFF7ED"));
                    tvFeedbackIcon.setText("⏰");
                    tvFeedbackText.setText("Hết giờ! Đáp án: " + questions[currentIndex][correctIdx + 1]);
                    tvFeedbackText.setTextColor(Color.parseColor("#92400E"));
                    for (LinearLayout lo : optionLayouts) lo.setEnabled(false);
                    btnCheck.setVisibility(View.GONE);
                    btnNext.setVisibility(View.VISIBLE);
                    boolean isLast = (currentIndex >= questions.length - 1);
                    btnNext.setText(isLast ? "XEM KẾT QUẢ 🏆" : "CÂU TIẾP THEO ▶");
                }
            }
        }.start();
    }

    private void cancelTimer() {
        if (countDownTimer != null) { countDownTimer.cancel(); countDownTimer = null; }
    }

    private void launchResult() {
        Intent intent = new Intent(this, ResultActivity.class);
        intent.putExtra(ResultActivity.EXTRA_TYPE,      "Trắc Nghiệm");
        intent.putExtra(ResultActivity.EXTRA_SCORE,     score);
        intent.putExtra(ResultActivity.EXTRA_TOTAL,     questions.length);
        intent.putExtra(ResultActivity.EXTRA_QUESTIONS, questionLabels);
        intent.putExtra(ResultActivity.EXTRA_USER_ANS,  userAnswers);
        intent.putExtra(ResultActivity.EXTRA_CORRECT,   correctAnswers);
        startActivity(intent);
        finish();
    }
}
