package com.example.englishlearningsoftware;

import android.Manifest;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

public class ProfileActivity extends AppCompatActivity {
    private TextView nameView;
    private TextView avatarView;
    private ImageView avatarPhoto;
    private TextView goalView;
    private TextView minutesView;
    private boolean avatarSelectionPending;
    private TextView tvStreakCurrent;
    private TextView tvStreakLongest;
    private LinearLayout layoutStreakDays;
    private SwitchCompat switchDailyReminder;
    private Button btnReminderTime;
    private boolean updatingReminderUi;
    private boolean pendingTestNotification;
    private ActivityResultLauncher<String> notificationPermissionLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);

        nameView = findViewById(R.id.tvProfileName);
        avatarView = findViewById(R.id.tvProfileAvatar);
        avatarPhoto = findViewById(R.id.ivProfileAvatar);
        goalView = findViewById(R.id.tvProfileGoal);
        minutesView = findViewById(R.id.tvProfileMinutes);
        tvStreakCurrent = findViewById(R.id.tvStreakCurrent);
        tvStreakLongest = findViewById(R.id.tvStreakLongest);
        layoutStreakDays = findViewById(R.id.layoutStreakDays);
        switchDailyReminder = findViewById(R.id.switchDailyReminder);
        btnReminderTime = findViewById(R.id.btnReminderTime);

        notificationPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> {
                    if (pendingTestNotification) {
                        pendingTestNotification = false;
                        if (granted) {
                            sendTestNotification();
                        } else {
                            Toast.makeText(this, "Cần cấp quyền thông báo để gửi thử.",
                                    Toast.LENGTH_SHORT).show();
                        }
                        return;
                    }
                    if (granted) {
                        saveReminderSetting(true,
                                DailyReminderScheduler.getHour(this),
                                DailyReminderScheduler.getMinute(this));
                    } else {
                        updatingReminderUi = true;
                        switchDailyReminder.setChecked(false);
                        updatingReminderUi = false;
                        Toast.makeText(this, "Cần cấp quyền thông báo để bật nhắc học hằng ngày.",
                                Toast.LENGTH_SHORT).show();
                    }
                });

        updateReminderViews(
                DailyReminderScheduler.isEnabled(this),
                DailyReminderScheduler.getHour(this),
                DailyReminderScheduler.getMinute(this));

        switchDailyReminder.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingReminderUi) return;
            if (isChecked && Build.VERSION.SDK_INT >= 33
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
                return;
            }
            saveReminderSetting(isChecked,
                    DailyReminderScheduler.getHour(this),
                    DailyReminderScheduler.getMinute(this));
        });

        btnReminderTime.setOnClickListener(view -> {
            int curHour = DailyReminderScheduler.getHour(this);
            int curMinute = DailyReminderScheduler.getMinute(this);
            new TimePickerDialog(this, (picker, hourOfDay, minute) -> {
                saveReminderSetting(switchDailyReminder.isChecked(), hourOfDay, minute);
            }, curHour, curMinute, true).show();
        });

        findViewById(R.id.btnTestReminder).setOnClickListener(view -> {
            if (Build.VERSION.SDK_INT >= 33
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                pendingTestNotification = true;
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
                return;
            }
            sendTestNotification();
        });

        ActivityResultLauncher<String[]> avatarPicker = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), uri -> {
                    if (uri != null) {
                        avatarSelectionPending = true;
                        ProfileAvatar.select(this, getIntent(), uri, avatarPhoto, avatarView,
                                () -> avatarSelectionPending = false);
                    }
                });
        findViewById(R.id.btnChangeAvatar).setOnClickListener(
                view -> avatarPicker.launch(new String[]{"image/*"}));
        findViewById(R.id.profileAvatarContainer).setOnClickListener(
                view -> avatarPicker.launch(new String[]{"image/*"}));

        findViewById(R.id.btnProfileBack).setOnClickListener(view -> finish());
        findViewById(R.id.btnEditProfile).setOnClickListener(view -> {
            Intent editIntent = new Intent(ProfileActivity.this, EditProfileActivity.class);
            editIntent.putExtras(getIntent());
            startActivity(editIntent);
        });

        View root = findViewById(R.id.profileRoot);
        final int topPadding = root.getPaddingTop();
        final int bottomPadding = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(bars.left, topPadding + bars.top, bars.right,
                    bottomPadding + bars.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        String name = ProfileStore.getName(this, getIntent());
        nameView.setText(name);
        if (!avatarSelectionPending) {
            ProfileAvatar.bind(this, getIntent(), avatarPhoto, avatarView);
        }
        goalView.setText(ProfileStore.getGoal(this, getIntent()));
        minutesView.setText(ProfileStore.getMinutes(this, getIntent()) + " phút mỗi ngày");

        boolean isPreview = getIntent().getBooleanExtra(HomeActivity.EXTRA_PREVIEW, false);
        if (!isPreview && SessionStore.isSignedIn(this)) {
            refreshFromCloud();
            refreshStreaksFromCloud();
        }
    }

    private void updateReminderViews(boolean enabled, int hour, int minute) {
        updatingReminderUi = true;
        switchDailyReminder.setChecked(enabled);
        updatingReminderUi = false;
        btnReminderTime.setText(String.format(Locale.US, "Giờ nhắc: %02d:%02d", hour, minute));
    }

    private void sendTestNotification() {
        new ReminderReceiver().onReceive(this, new Intent(this, ReminderReceiver.class));
        Toast.makeText(this, "Đã gửi thông báo thử! Kéo thanh trạng thái xuống để xem.",
                Toast.LENGTH_SHORT).show();
    }

    private void saveReminderSetting(boolean enabled, int hour, int minute) {
        DailyReminderScheduler.save(this, enabled, hour, minute);
        updateReminderViews(enabled, hour, minute);
        boolean isPreview = getIntent().getBooleanExtra(HomeActivity.EXTRA_PREVIEW, false);
        if (!isPreview && SessionStore.isSignedIn(this)) {
            SessionStore.withFreshToken(this, idToken -> new CloudApi().updateReminder(idToken,
                    enabled, hour, minute, "Asia/Ho_Chi_Minh",
                    new CloudApi.JsonCallback() {
                        @Override
                        public void onSuccess(JSONObject body) {
                            runOnUiThread(() -> {
                                if (!isDestroyed() && !isFinishing()) {
                                    Toast.makeText(ProfileActivity.this,
                                            enabled ? "Đã bật nhắc học hằng ngày." : "Đã tắt nhắc học.",
                                            Toast.LENGTH_SHORT).show();
                                }
                            });
                        }

                        @Override
                        public void onError(int code, String message) {
                        }
                    }));
        } else {
            Toast.makeText(this,
                    enabled ? "Đã đặt lịch nhắc học trên thiết bị." : "Đã tắt nhắc học.",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshStreaksFromCloud() {
        SessionStore.withFreshToken(this, idToken -> new CloudApi().getStreaks(idToken, new CloudApi.JsonCallback() {
            @Override
            public void onSuccess(JSONObject body) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    int current = body.optInt("currentStreak", 0);
                    int longest = body.optInt("longestStreak", 0);
                    tvStreakCurrent.setText("Hiện tại: " + current + " ngày");
                    tvStreakLongest.setText("Kỷ lục: " + longest + " ngày");
                    renderStreakDays(body.optJSONArray("last7Days"));

                    JSONObject reminder = body.optJSONObject("reminder");
                    if (reminder != null) {
                        boolean enabled = reminder.optBoolean("enabled", false);
                        int hour = reminder.optInt("hour", 20);
                        int minute = reminder.optInt("minute", 0);
                        DailyReminderScheduler.save(ProfileActivity.this, enabled, hour, minute);
                        updateReminderViews(enabled, hour, minute);
                    }
                });
            }

            @Override
            public void onError(int code, String message) {
            }
        }));
    }

    private void renderStreakDays(JSONArray days) {
        layoutStreakDays.removeAllViews();
        if (days == null) return;
        float d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < days.length(); i++) {
            JSONObject obj = days.optJSONObject(i);
            if (obj == null) continue;
            boolean active = obj.optBoolean("active", false);
            String dateStr = obj.optString("date", "");
            String label = dateStr.length() >= 10 ? dateStr.substring(8, 10) : String.valueOf(i + 1);

            TextView badge = new TextView(this);
            badge.setText(label);
            badge.setTextSize(11f);
            badge.setGravity(Gravity.CENTER);
            badge.setTextColor(active ? Color.WHITE : Color.parseColor("#6B7280"));
            badge.setBackgroundResource(active ? R.drawable.bg_primary_red : R.drawable.bg_btn_outline);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    (int) (34 * d), (int) (34 * d));
            lp.setMargins((int) (3 * d), 0, (int) (3 * d), 0);
            badge.setLayoutParams(lp);
            layoutStreakDays.addView(badge);
        }
    }

    private void refreshFromCloud() {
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
                        ProfileStore.save(ProfileActivity.this, getIntent(), displayName, goal, minutes);
                        nameView.setText(displayName);
                        goalView.setText(goal);
                        minutesView.setText(minutes + " phút mỗi ngày");
                    }
                    if (!avatarUrl.isEmpty()) {
                        ProfileStore.setAvatarUrl(ProfileActivity.this, getIntent(), avatarUrl);
                        if (!avatarSelectionPending) {
                            ProfileAvatar.bind(ProfileActivity.this, getIntent(), avatarPhoto, avatarView);
                        }
                    }
                    JSONObject stats = body.optJSONObject("stats");
                    if (stats != null) {
                        int streak = stats.optInt("dayStreak", 0);
                        int words = stats.optInt("wordsLearned", 0);
                        int progress = stats.optInt("weeklyProgress", 0);
                        ((TextView) findViewById(R.id.tvProfileStreak)).setText(streak + "\nChuỗi ngày");
                        ((TextView) findViewById(R.id.tvProfileWords)).setText(words + "\nTừ đã học");
                        ((TextView) findViewById(R.id.tvProfileProgress)).setText(progress + "%\nTiến độ");
                        ((TextView) findViewById(R.id.tvProfileStatsNote)).setText("Đồng bộ trực tiếp từ AWS Cloud");
                    }
                });
            }

            @Override
            public void onError(int code, String message) {
            }
        }));
    }
}
