package com.example.englishlearningsoftware;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

public class AnalyticsActivity extends AppCompatActivity {
    private TextView tvStatus;
    private TextView tvSessions;
    private TextView tvAccuracy;
    private TextView tvAvgTime;
    private LinearLayout layoutMostMissed;
    private LinearLayout layoutSlowestWords;
    private Button btnPracticeWeakWords;
    private final ArrayList<String> weakWords = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_analytics);

        tvStatus = findViewById(R.id.tvAnalyticsStatus);
        tvSessions = findViewById(R.id.tvAnalyticsSessions);
        tvAccuracy = findViewById(R.id.tvAnalyticsAccuracy);
        tvAvgTime = findViewById(R.id.tvAnalyticsAvgTime);
        layoutMostMissed = findViewById(R.id.layoutMostMissed);
        layoutSlowestWords = findViewById(R.id.layoutSlowestWords);
        btnPracticeWeakWords = findViewById(R.id.btnPracticeWeakWords);

        btnPracticeWeakWords.setOnClickListener(v -> {
            Intent intent = new Intent(this, FlashcardActivity.class);
            intent.putExtras(getIntent());
            intent.putStringArrayListExtra(FlashcardActivity.EXTRA_FOCUS_WORDS, weakWords);
            startActivity(intent);
        });

        findViewById(R.id.btnAnalyticsBack).setOnClickListener(v -> finish());

        View root = findViewById(R.id.analyticsRoot);
        final int pad = root.getPaddingLeft();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);

        loadAnalytics();
    }

    private void loadAnalytics() {
        boolean isPreview = getIntent().getBooleanExtra(HomeActivity.EXTRA_PREVIEW, false);
        if (isPreview || !SessionStore.isSignedIn(this)) {
            tvStatus.setText("Đăng nhập AWS để xem phân tích 20 phiên luyện tập Flashcard.");
            renderEmpty(layoutMostMissed, "Chưa có dữ liệu (chế độ xem trước).");
            renderEmpty(layoutSlowestWords, "Chưa có dữ liệu (chế độ xem trước).");
            return;
        }

        SessionStore.withFreshToken(this, idToken -> new CloudApi().getFlashcardAnalytics(idToken, new CloudApi.JsonCallback() {
            @Override
            public void onSuccess(JSONObject body) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    int totalSessions = body.optInt("totalSessions", 0);
                    int totalReviews = body.optInt("totalReviews", 0);
                    double accuracy = body.optDouble("overallAccuracy", 0.0);
                    int avgDecisionMs = body.optInt("avgDecisionMs", 0);

                    tvSessions.setText(String.valueOf(totalSessions));
                    tvAccuracy.setText(String.format(Locale.US, "%.0f%%", accuracy));
                    tvAvgTime.setText(String.format(Locale.US, "%.1fs", avgDecisionMs / 1000.0));
                    tvStatus.setText("Tổng hợp từ " + totalSessions + " phiên (" + totalReviews + " lượt ôn thẻ).");

                    JSONArray missed = body.optJSONArray("mostMissedWords");
                    JSONArray slowest = body.optJSONArray("slowestWords");
                    renderMissedList(missed);
                    renderSlowestList(slowest);

                    Set<String> uniqueWeak = new LinkedHashSet<>();
                    if (missed != null) {
                        for (int i = 0; i < missed.length() && uniqueWeak.size() < 10; i++) {
                            JSONObject o = missed.optJSONObject(i);
                            if (o != null && !o.optString("word", "").isEmpty()) {
                                uniqueWeak.add(o.optString("word"));
                            }
                        }
                    }
                    if (slowest != null) {
                        for (int i = 0; i < slowest.length() && uniqueWeak.size() < 10; i++) {
                            JSONObject o = slowest.optJSONObject(i);
                            if (o != null && !o.optString("word", "").isEmpty()) {
                                uniqueWeak.add(o.optString("word"));
                            }
                        }
                    }
                    weakWords.clear();
                    weakWords.addAll(uniqueWeak);
                    btnPracticeWeakWords.setVisibility(weakWords.isEmpty() ? View.GONE : View.VISIBLE);
                });
            }

            @Override
            public void onError(int code, String message) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    tvStatus.setText("Không tải được phân tích: " + message);
                    renderEmpty(layoutMostMissed, "Chưa có dữ liệu.");
                    renderEmpty(layoutSlowestWords, "Chưa có dữ liệu.");
                });
            }
        }));
    }

    private void renderMissedList(JSONArray items) {
        layoutMostMissed.removeAllViews();
        if (items == null || items.length() == 0) {
            renderEmpty(layoutMostMissed, "Chưa có từ nào trả lời sai. Hãy tiếp tục luyện Flashcard!");
            return;
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject obj = items.optJSONObject(i);
            if (obj == null) continue;
            String word = obj.optString("word", "");
            String meaning = obj.optString("meaning", "");
            int wrong = obj.optInt("wrongCount", 0);
            int attempts = obj.optInt("attempts", 0);
            double errorRate = obj.optDouble("errorRate", 0.0);
            String badge = wrong + "/" + attempts + " sai (" + String.format(Locale.US, "%.0f%%", errorRate) + ")";
            addRow(layoutMostMissed, (i + 1) + ". " + word, meaning, badge, Color.parseColor("#DC2626"));
        }
    }

    private void renderSlowestList(JSONArray items) {
        layoutSlowestWords.removeAllViews();
        if (items == null || items.length() == 0) {
            renderEmpty(layoutSlowestWords, "Chưa có lượt ôn thẻ nào được ghi nhận.");
            return;
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject obj = items.optJSONObject(i);
            if (obj == null) continue;
            String word = obj.optString("word", "");
            String meaning = obj.optString("meaning", "");
            int avgMs = obj.optInt("avgResponseMs", 0);
            int maxMs = obj.optInt("maxResponseMs", 0);
            String badge = String.format(Locale.US, "TB %.1fs · Max %.1fs", avgMs / 1000.0, maxMs / 1000.0);
            addRow(layoutSlowestWords, (i + 1) + ". " + word, meaning, badge, Color.parseColor("#D97706"));
        }
    }

    private void renderEmpty(LinearLayout container, String message) {
        container.removeAllViews();
        TextView tv = new TextView(this);
        tv.setText(message);
        tv.setTextColor(Color.parseColor("#6B7280"));
        tv.setTextSize(13f);
        tv.setPadding(8, 12, 8, 12);
        container.addView(tv);
    }

    private void addRow(LinearLayout container, String title, String subtitle, String badge, int badgeColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(8, 14, 8, 14);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.parseColor("#111827"));
        tvTitle.setTextSize(14f);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        left.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(this);
            tvSub.setText(subtitle);
            tvSub.setTextColor(Color.parseColor("#6B7280"));
            tvSub.setTextSize(12f);
            left.addView(tvSub);
        }

        TextView tvBadge = new TextView(this);
        tvBadge.setText(badge);
        tvBadge.setTextColor(badgeColor);
        tvBadge.setTextSize(12f);
        tvBadge.setTypeface(null, android.graphics.Typeface.BOLD);

        row.addView(left);
        row.addView(tvBadge);
        container.addView(row);
    }
}
