package com.example.englishlearningsoftware;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONObject;

import java.util.Calendar;

public class HomeActivity extends AppCompatActivity {
    public static final String EXTRA_FIRST_NAME = "firstName";
    public static final String EXTRA_LAST_NAME  = "lastName";
    public static final String EXTRA_ACCOUNT_ID = "accountId";
    public static final String EXTRA_PREVIEW    = "preview";

    private TextView welcome;
    private boolean  preview;
    private String selectedSkill = "";
    private EditText exerciseSearch;
    private LinearLayout exerciseList;
    private Button[] skillFilters;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);

        preview = getIntent().getBooleanExtra(EXTRA_PREVIEW, false);
        welcome = findViewById(R.id.tvWelcome);
        Button btnLogout = findViewById(R.id.btnLogout);

        if (preview) {
            welcome.setText(R.string.preview_welcome);
            btnLogout.setText(R.string.back_to_login);
        }

        findViewById(R.id.btnOpenProfile).setOnClickListener(view -> {
            Intent intent = new Intent(HomeActivity.this, ProfileActivity.class);
            intent.putExtras(getIntent());
            startActivity(intent);
        });
        findViewById(R.id.homeAvatarContainer).setOnClickListener(
                view -> findViewById(R.id.btnOpenProfile).performClick());

        findViewById(R.id.btnOpenFlashcards).setOnClickListener(
                view -> openIfInstalled("FlashcardActivity"));
        findViewById(R.id.btnViewAllVocab).setOnClickListener(
                view -> openIfInstalled("FlashcardActivity"));
        findViewById(R.id.cardTopicSport).setOnClickListener(view -> {
            Intent intent = new Intent(HomeActivity.this, FlashcardActivity.class);
            intent.putExtras(getIntent());
            intent.putExtra(FlashcardActivity.EXTRA_DECK_NAME, VocabularyDecks.DECK_PLAY_SPORT);
            startActivity(intent);
        });
        findViewById(R.id.cardTopicRestaurant).setOnClickListener(view -> {
            Intent intent = new Intent(HomeActivity.this, FlashcardActivity.class);
            intent.putExtras(getIntent());
            intent.putExtra(FlashcardActivity.EXTRA_DECK_NAME, VocabularyDecks.DECK_RESTAURANT);
            startActivity(intent);
        });
        findViewById(R.id.btnOpenCamera).setOnClickListener(
                view -> openIfInstalled("ScannerActivity"));

        setupExercises(savedInstanceState);

        findViewById(R.id.btnOpenPractice).setOnClickListener(view -> {
            selectedSkill = "";
            filterExercises();
            ScrollView scroll = findViewById(R.id.homeScrollView);
            View filters = findViewById(R.id.exerciseFilters);
            scroll.post(() -> scroll.smoothScrollTo(0, Math.max(0, filters.getTop() - 32)));
        });

        findViewById(R.id.cardWeeklyProgress).setOnClickListener(view -> {
            Intent intent = new Intent(HomeActivity.this, AnalyticsActivity.class);
            intent.putExtras(getIntent());
            startActivity(intent);
        });

        btnLogout.setOnClickListener(view -> {
            if (!preview) {
                SessionStore.clear(HomeActivity.this);
                Intent intent = new Intent(HomeActivity.this, MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
            }
            finish();
        });

        View root = findViewById(R.id.homeRoot);
        final int padding = root.getPaddingLeft();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(padding + bars.left, padding + bars.top,
                    padding + bars.right, padding + bars.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ProfileAvatar.bind(this, getIntent(), findViewById(R.id.ivHomeAvatar),
                findViewById(R.id.tvHomeAvatar));
        if (!preview && welcome != null) {
            String name = ProfileStore.getName(this, getIntent());
            welcome.setText(name.trim().isEmpty()
                    ? getString(R.string.welcome_back)
                    : getString(R.string.welcome_name, name));
            syncProfileAndStatsFromCloud();
        }
        TextView greeting = findViewById(R.id.tvGreeting);
        if (greeting != null) {
            int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            greeting.setText(hour < 12 ? "Chào buổi sáng" : (hour < 18 ? "Chào buổi chiều" : "Chào buổi tối"));
        }
    }

    private void syncProfileAndStatsFromCloud() {
        SessionStore.withFreshToken(this, idToken -> new CloudApi().getMe(idToken, new CloudApi.JsonCallback() {
            @Override
            public void onSuccess(JSONObject body) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    String displayName = body.optString("displayName", "").trim();
                    String goal = body.optString("learningGoal", getString(R.string.profile_goal));
                    int minutes = body.optInt("dailyMinutes", 20);
                    String avatarUrl = body.optString("avatarUrl", "");
                    if (!displayName.isEmpty()) {
                        ProfileStore.save(HomeActivity.this, getIntent(), displayName, goal, minutes);
                        welcome.setText(getString(R.string.welcome_name, displayName));
                    }
                    if (!avatarUrl.isEmpty()) {
                        ProfileStore.setAvatarUrl(HomeActivity.this, getIntent(), avatarUrl);
                        ProfileAvatar.bind(HomeActivity.this, getIntent(),
                                findViewById(R.id.ivHomeAvatar), findViewById(R.id.tvHomeAvatar));
                    }
                    JSONObject stats = body.optJSONObject("stats");
                    if (stats != null) {
                        int weeklyProgress = stats.optInt("weeklyProgress", 0);
                        int sessionsCount = stats.optInt("sessionsCount", 0);
                        int wordsLearned = stats.optInt("wordsLearned", 0);
                        ((TextView) findViewById(R.id.tvWeeklyProgressPercent)).setText(weeklyProgress + "%");
                        ((ProgressBar) findViewById(R.id.pbWeeklyProgress)).setProgress(weeklyProgress);
                        ((TextView) findViewById(R.id.tvWeeklySessions)).setText(sessionsCount + " buổi học");
                        ((TextView) findViewById(R.id.tvWeeklyWords)).setText(wordsLearned + " từ vựng đã học");
                    }
                });
            }

            @Override
            public void onError(int code, String message) {
            }
        }));
    }

    private void setupExercises(Bundle savedInstanceState) {
        // Keep the filter list aligned with the implemented exercise screens.
        exerciseList = findViewById(R.id.exerciseList);
        exerciseSearch = findViewById(R.id.etExerciseSearch);
        setupExercise(R.id.btnOpenQuiz, "Trắc nghiệm từ vựng", "Đọc", "5 câu hỏi", QuizActivity.class, null);
        setupExercise(R.id.btnOpenListening, "Nghe và chọn từ", "Nghe", "5 câu hỏi", ListeningActivity.class, null);
        setupExercise(R.id.btnOpenFillBlank, "Điền từ vào câu", "Đọc", "5 câu hỏi", FillBlankActivity.class, null);
        setupExercise(R.id.btnOpenWriting, "Viết từ tiếng Anh", "Viết", "5 câu hỏi", WritingActivity.class,
                intent -> intent.putExtra(WritingActivity.EXTRA_AI_MODE, false));
        setupExercise(R.id.btnOpenAiWriting, "Luyện viết câu AI", "Viết", "Chấm ngữ pháp & chính tả AI", WritingActivity.class,
                intent -> intent.putExtra(WritingActivity.EXTRA_AI_MODE, true));
        setupExercise(R.id.btnOpenSpeaking, "Luyện nói tiếng Anh", "Nói", "5 câu luyện phát âm", SpeakingActivity.class, null);
        skillFilters = new Button[]{findViewById(R.id.filterAll), findViewById(R.id.filterListening),
                findViewById(R.id.filterSpeaking), findViewById(R.id.filterReading),
                findViewById(R.id.filterWriting)};
        if (savedInstanceState != null) {
            selectedSkill = savedInstanceState.getString("exercise_skill", "");
        }
        for (Button filter : skillFilters) {
            filter.setOnClickListener(view -> {
                selectedSkill = filter == skillFilters[0] ? "" : filter.getText().toString();
                filterExercises();
            });
        }
        exerciseSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterExercises();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        filterExercises();
    }

    private void setupExercise(int id, String title, String skill, String subtitle,
                               Class<?> activityClass,
                               java.util.function.Consumer<Intent> customizer) {
        View card = findViewById(id);
        card.setTag(skill);
        ((TextView) card.findViewById(R.id.exerciseTitle)).setText(title);
        ((TextView) card.findViewById(R.id.exerciseSkill)).setText(skill);
        ((TextView) card.findViewById(R.id.exerciseSubtitle)).setText(subtitle);
        View.OnClickListener start = view -> {
            Intent target = new Intent(this, activityClass).putExtras(getIntent());
            if (customizer != null) {
                customizer.accept(target);
            }
            startActivity(target);
        };
        card.setOnClickListener(start);
        card.setFocusable(true);
        View button = card.findViewById(R.id.btnStartExercise);
        button.setContentDescription("Bắt đầu: " + title);
        button.setOnClickListener(start);
    }

    private void filterExercises() {
        String query = exerciseSearch.getText().toString();
        int count = 0;
        for (int i = 0; i < exerciseList.getChildCount(); i++) {
            View card = exerciseList.getChildAt(i);
            String title = ((TextView) card.findViewById(R.id.exerciseTitle)).getText().toString();
            boolean matches = ExerciseFilter.matches((String) card.getTag(), selectedSkill, title, query);
            card.setVisibility(matches ? View.VISIBLE : View.GONE);
            if (matches) count++;
        }
        for (Button filter : skillFilters) {
            boolean selected = filter == skillFilters[0]
                    ? selectedSkill.isEmpty() : selectedSkill.contentEquals(filter.getText());
            filter.setSelected(selected);
            filter.setBackgroundResource(selected ? R.drawable.bg_primary_red : R.drawable.bg_btn_outline);
            filter.setTextColor(Color.parseColor(selected ? "#FFFFFF" : "#616873"));
        }
        TextView empty = findViewById(R.id.tvExerciseEmpty);
        empty.setText(selectedSkill.equals("Nói")
                ? "Chưa có bài luyện nói. Bạn có thể chọn kỹ năng khác."
                : "Không tìm thấy bài tập phù hợp. Thử từ khóa hoặc kỹ năng khác.");
        empty.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putString("exercise_skill", selectedSkill);
        super.onSaveInstanceState(outState);
    }

    private void openIfInstalled(String... classNames) {
        for (String name : classNames) {
            try {
                Class<?> activityClass = Class.forName(getPackageName() + "." + name);
                Intent intent = new Intent(this, activityClass);
                intent.putExtras(getIntent());
                startActivity(intent);
                return;
            } catch (ClassNotFoundException | ActivityNotFoundException ignored) {

            }
        }
        Toast.makeText(this, R.string.home_feature_pending, Toast.LENGTH_SHORT).show();
    }
}
