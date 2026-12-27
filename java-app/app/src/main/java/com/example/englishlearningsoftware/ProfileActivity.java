package com.example.englishlearningsoftware;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONObject;

public class ProfileActivity extends AppCompatActivity {
    private TextView nameView;
    private TextView avatarView;
    private ImageView avatarPhoto;
    private TextView goalView;
    private TextView minutesView;
    private boolean avatarSelectionPending;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);

        nameView = findViewById(R.id.tvProfileName);
        avatarView = findViewById(R.id.tvProfileAvatar);
        avatarPhoto = findViewById(R.id.ivProfileAvatar);
        goalView = findViewById(R.id.tvProfileGoal);
        minutesView = findViewById(R.id.tvProfileMinutes);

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
        minutesView.setText(getString(R.string.profile_minutes_format,
                ProfileStore.getMinutes(this, getIntent())));

        boolean isPreview = getIntent().getBooleanExtra(HomeActivity.EXTRA_PREVIEW, false);
        if (!isPreview && SessionStore.isSignedIn(this)) {
            refreshFromCloud();
        }
    }

    private void refreshFromCloud() {
        new CloudApi().getMe(SessionStore.getIdToken(this), new CloudApi.JsonCallback() {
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
                        minutesView.setText(getString(R.string.profile_minutes_format, minutes));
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
                        ((TextView) findViewById(R.id.tvProfileStreak)).setText(streak + "\nDay streak");
                        ((TextView) findViewById(R.id.tvProfileWords)).setText(words + "\nWords learned");
                        ((TextView) findViewById(R.id.tvProfileProgress)).setText(progress + "%\nProgress");
                        ((TextView) findViewById(R.id.tvProfileStatsNote)).setText("Đồng bộ trực tiếp từ AWS Cloud");
                    }
                });
            }

            @Override
            public void onError(int code, String message) {
            }
        });
    }
}
