package com.example.englishlearningsoftware;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

public class EditProfileActivity extends AppCompatActivity {
    private EditText editName;
    private EditText editGoal;
    private EditText editMinutes;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_edit_profile);
        EdgeToEdgeHelper.apply(findViewById(R.id.editProfileRoot));

        editName = findViewById(R.id.etProfileName);
        editGoal = findViewById(R.id.etProfileGoal);
        editMinutes = findViewById(R.id.etProfileMinutes);

        editName.setText(ProfileStore.getName(this, getIntent()));
        editGoal.setText(ProfileStore.getGoal(this, getIntent()));
        editMinutes.setText(String.valueOf(ProfileStore.getMinutes(this, getIntent())));

        findViewById(R.id.btnCancelEditProfile).setOnClickListener(view -> finish());
        findViewById(R.id.btnSaveProfile).setOnClickListener(view -> saveProfile());
    }

    private void saveProfile() {
        String name = editName.getText().toString().trim();
        String goal = editGoal.getText().toString().trim();
        String rawMinutes = editMinutes.getText().toString().trim();

        if (name.isEmpty()) {
            editName.setError(getString(R.string.profile_name_required));
            editName.requestFocus();
            return;
        }
        if (goal.isEmpty()) {
            editGoal.setError(getString(R.string.profile_goal_required));
            editGoal.requestFocus();
            return;
        }

        int minutes;
        try {
            minutes = Integer.parseInt(rawMinutes);
        } catch (NumberFormatException exception) {
            editMinutes.setError(getString(R.string.profile_minutes_error));
            editMinutes.requestFocus();
            return;
        }
        if (minutes < 1 || minutes > 480) {
            editMinutes.setError(getString(R.string.profile_minutes_error));
            editMinutes.requestFocus();
            return;
        }

        ProfileStore.save(this, getIntent(), name, goal, minutes);
        boolean isPreview = getIntent().getBooleanExtra(HomeActivity.EXTRA_PREVIEW, false);
        if (!isPreview && SessionStore.isSignedIn(this)) {
            findViewById(R.id.btnSaveProfile).setEnabled(false);
            SessionStore.withFreshToken(this, idToken -> new CloudApi().updateMe(idToken, name, goal, minutes, "",
                    new CloudApi.JsonCallback() {
                        @Override
                        public void onSuccess(JSONObject body) {
                            runOnUiThread(() -> {
                                if (isDestroyed() || isFinishing()) return;
                                Toast.makeText(EditProfileActivity.this,
                                        "Đã lưu hồ sơ lên AWS Cloud.", Toast.LENGTH_SHORT).show();
                                setResult(RESULT_OK);
                                finish();
                            });
                        }

                        @Override
                        public void onError(int code, String message) {
                            runOnUiThread(() -> {
                                if (isDestroyed() || isFinishing()) return;
                                Toast.makeText(EditProfileActivity.this,
                                        "Đã lưu cục bộ (lỗi đồng bộ cloud: " + message + ")",
                                        Toast.LENGTH_SHORT).show();
                                setResult(RESULT_OK);
                                finish();
                            });
                        }
                    }));
            return;
        }
        Toast.makeText(this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }
}
