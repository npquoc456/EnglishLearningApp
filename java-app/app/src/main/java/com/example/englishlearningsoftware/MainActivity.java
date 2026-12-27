package com.example.englishlearningsoftware;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.transition.AutoTransition;
import androidx.transition.TransitionManager;

import okhttp3.Call;

public class MainActivity extends AppCompatActivity implements View.OnClickListener {
    private static final String STATE_SIGN_UP = "sign_up";
    private ConstraintLayout rootLayout;
    private LinearLayout layoutSignIn;
    private LinearLayout layoutSignUp;
    private TextView btnToggleSignIn;
    private TextView btnToggleSignUp;
    private Button btnSubmit;
    private Button btnPreview;
    private TextView btnGoogleLogin;
    private TextView tvForgotPassword;
    private CheckBox cbKeepSignedIn;
    private EditText etLoginEmail;
    private EditText etLoginPassword;
    private EditText etSignUpFirstName;
    private EditText etSignUpLastName;
    private EditText etSignUpEmail;
    private EditText etSignUpPhone;
    private EditText etSignUpPassword;
    private EditText etSignUpConfirmPassword;
    private CognitoAuthApi authApi;
    private Call pendingCall;
    private boolean signUp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        authApi = new CognitoAuthApi();

        boolean hasOAuthCallback = isOAuthCallbackIntent(getIntent());
        if (!hasOAuthCallback && SessionStore.shouldAutoSignIn(this)) {
            if (SessionStore.isTokenExpiringSoon(this) && !SessionStore.getRefreshToken(this).isEmpty()) {
                refreshSessionAndOpenHome();
            } else {
                openHomeFromSession();
                return;
            }
        }

        setContentView(R.layout.activity_main);
        bindViews();
        btnToggleSignIn.setOnClickListener(this);
        btnToggleSignUp.setOnClickListener(this);
        btnSubmit.setOnClickListener(this);
        btnPreview.setOnClickListener(this);
        btnGoogleLogin.setOnClickListener(this);
        tvForgotPassword.setOnClickListener(this);
        showForm(savedInstanceState != null
                && savedInstanceState.getBoolean(STATE_SIGN_UP), false);

        ViewCompat.setOnApplyWindowInsetsListener(rootLayout, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets keyboard = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right,
                    Math.max(bars.bottom, keyboard.bottom));
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(rootLayout);

        if (hasOAuthCallback) {
            handleOAuthCallback(getIntent().getData());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (isOAuthCallbackIntent(intent)) {
            handleOAuthCallback(intent.getData());
        }
    }

    private void bindViews() {
        rootLayout = findViewById(R.id.rootLayout);
        layoutSignIn = findViewById(R.id.layoutSignIn);
        layoutSignUp = findViewById(R.id.layoutSignUp);
        btnToggleSignIn = findViewById(R.id.btnToggleSignIn);
        btnToggleSignUp = findViewById(R.id.btnToggleSignUp);
        btnSubmit = findViewById(R.id.btnSubmit);
        btnPreview = findViewById(R.id.btnPreview);
        btnGoogleLogin = findViewById(R.id.btnGoogleLogin);
        tvForgotPassword = findViewById(R.id.tvForgotPassword);
        cbKeepSignedIn = findViewById(R.id.cbKeepSignedIn);
        etLoginEmail = findViewById(R.id.etLoginEmail);
        etLoginPassword = findViewById(R.id.etLoginPassword);
        etSignUpFirstName = findViewById(R.id.etSignUpFirstName);
        etSignUpLastName = findViewById(R.id.etSignUpLastName);
        etSignUpEmail = findViewById(R.id.etSignUpEmail);
        etSignUpPhone = findViewById(R.id.etSignUpPhone);
        etSignUpPassword = findViewById(R.id.etSignUpPassword);
        etSignUpConfirmPassword = findViewById(R.id.etSignUpConfirmPassword);
    }

    @Override
    public void onClick(View view) {
        int id = view.getId();
        if (id == R.id.btnToggleSignIn) {
            showForm(false, true);
        } else if (id == R.id.btnToggleSignUp) {
            showForm(true, true);
        } else if (id == R.id.btnPreview) {
            openHome("", "", 0, true);
        } else if (id == R.id.btnGoogleLogin) {
            startGoogleLogin();
        } else if (id == R.id.tvForgotPassword) {
            showForgotPasswordDialog();
        } else if (id == R.id.btnSubmit) {
            if (signUp) {
                register();
            } else {
                login();
            }
        }
    }

    private void showForm(boolean showSignUp, boolean animate) {
        signUp = showSignUp;
        if (animate) {
            TransitionManager.beginDelayedTransition(rootLayout, new AutoTransition());
        }
        layoutSignIn.setVisibility(signUp ? View.GONE : View.VISIBLE);
        layoutSignUp.setVisibility(signUp ? View.VISIBLE : View.GONE);
        TextView active = signUp ? btnToggleSignUp : btnToggleSignIn;
        TextView inactive = signUp ? btnToggleSignIn : btnToggleSignUp;
        active.setBackgroundResource(R.drawable.bg_btn_primary);
        active.setBackgroundTintList(getColorStateList(android.R.color.black));
        active.setTextColor(Color.WHITE);
        inactive.setBackgroundResource(android.R.color.transparent);
        inactive.setBackgroundTintList(null);
        inactive.setTextColor(getColor(R.color.text_gray));
        setLoading(false);
    }

    private void startGoogleLogin() {
        String verifier = CognitoAuthApi.generateCodeVerifier();
        String challenge = CognitoAuthApi.generateCodeChallenge(verifier);
        String state = CognitoAuthApi.generateState();
        SessionStore.savePkce(this, verifier, state);
        String url = CognitoAuthApi.buildGoogleAuthorizeUrl(
                BuildConfig.COGNITO_DOMAIN,
                BuildConfig.COGNITO_CLIENT_ID,
                BuildConfig.COGNITO_REDIRECT_URI,
                challenge,
                state);
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception error) {
            showMessage("Không mở được trình duyệt để đăng nhập Google.");
        }
    }

    private boolean isOAuthCallbackIntent(Intent intent) {
        if (intent == null || intent.getData() == null) {
            return false;
        }
        Uri data = intent.getData();
        return "englishlearning".equals(data.getScheme()) && "auth".equals(data.getHost());
    }

    private void handleOAuthCallback(Uri data) {
        String error = data.getQueryParameter("error");
        if (error != null && !error.isEmpty()) {
            String desc = data.getQueryParameter("error_description");
            SessionStore.clearPkce(this);
            showMessage(desc != null && !desc.isEmpty() ? desc : "Đăng nhập Google bị hủy.");
            return;
        }
        String code = data.getQueryParameter("code");
        String returnedState = data.getQueryParameter("state");
        String expectedState = SessionStore.getPkceState(this);
        String verifier = SessionStore.getPkceVerifier(this);
        SessionStore.clearPkce(this);

        if (code == null || code.isEmpty() || verifier.isEmpty()) {
            showMessage("Thiếu mã xác thực từ Google. Vui lòng thử lại.");
            return;
        }
        if (expectedState.isEmpty() || !expectedState.equals(returnedState)) {
            showMessage("Trạng thái xác thực không hợp lệ. Vui lòng thử lại.");
            return;
        }
        setLoading(true);
        pendingCall = authApi.exchangeCodeForTokens(code, verifier, new CognitoAuthApi.AuthCallback() {
            @Override
            public void onSuccess(CognitoAuthApi.TokenResult tokens) {
                updateUi(() -> {
                    pendingCall = null;
                    setLoading(false);
                    boolean keep = cbKeepSignedIn == null || cbKeepSignedIn.isChecked();
                    SessionStore.saveTokens(MainActivity.this, tokens.idToken,
                            tokens.accessToken, tokens.refreshToken, tokens.expiresInSeconds, keep);
                    openHomeFromSession();
                });
            }

            @Override
            public void onError(String errorType, String message) {
                updateUi(() -> {
                    pendingCall = null;
                    setLoading(false);
                    showMessage(message);
                });
            }
        });
    }

    private void refreshSessionAndOpenHome() {
        String refreshToken = SessionStore.getRefreshToken(this);
        authApi.refreshTokens(refreshToken, new CognitoAuthApi.AuthCallback() {
            @Override
            public void onSuccess(CognitoAuthApi.TokenResult tokens) {
                updateUi(() -> {
                    SessionStore.saveTokens(MainActivity.this, tokens.idToken,
                            tokens.accessToken, tokens.refreshToken, tokens.expiresInSeconds, true);
                    openHomeFromSession();
                });
            }

            @Override
            public void onError(String errorType, String message) {
                updateUi(() -> SessionStore.clear(MainActivity.this));
            }
        });
    }

    private void login() {
        String email = etLoginEmail.getText().toString().trim();
        String password = etLoginPassword.getText().toString();
        if (email.isEmpty() || password.isEmpty()) {
            showMessage(R.string.enter_all_fields);
            return;
        }
        setLoading(true);
        pendingCall = authApi.signIn(email, password, new CognitoAuthApi.AuthCallback() {
            @Override
            public void onSuccess(CognitoAuthApi.TokenResult tokens) {
                updateUi(() -> {
                    pendingCall = null;
                    setLoading(false);
                    boolean keep = cbKeepSignedIn != null && cbKeepSignedIn.isChecked();
                    SessionStore.saveTokens(MainActivity.this, tokens.idToken,
                            tokens.accessToken, tokens.refreshToken, tokens.expiresInSeconds, keep);
                    openHomeFromSession();
                });
            }

            @Override
            public void onError(String errorType, String message) {
                updateUi(() -> {
                    pendingCall = null;
                    setLoading(false);
                    if ("UserNotConfirmedException".equals(errorType)) {
                        showConfirmOtpDialog(email);
                    } else if ("NotAuthorizedException".equals(errorType)) {
                        showMessage("Sai email hoặc mật khẩu.");
                    } else {
                        showMessage(message);
                    }
                });
            }
        });
    }

    private void register() {
        String firstName = etSignUpFirstName.getText().toString().trim();
        String lastName = etSignUpLastName.getText().toString().trim();
        String email = etSignUpEmail.getText().toString().trim();
        String password = etSignUpPassword.getText().toString();
        String confirmPassword = etSignUpConfirmPassword.getText().toString();
        if (firstName.isEmpty() || lastName.isEmpty() || email.isEmpty()
                || password.isEmpty() || confirmPassword.isEmpty()) {
            showMessage(R.string.enter_all_fields);
            return;
        }
        if (!password.equals(confirmPassword)) {
            showMessage(R.string.password_mismatch);
            return;
        }
        if (!CognitoAuthApi.isValidCognitoPassword(password)) {
            showMessage("Mật khẩu cần ít nhất 12 ký tự, gồm chữ hoa, chữ thường, số và ký tự đặc biệt.");
            return;
        }
        String fullName = (firstName + " " + lastName).trim();
        setLoading(true);
        pendingCall = authApi.signUp(email, password, fullName, new CognitoAuthApi.SimpleCallback() {
            @Override
            public void onSuccess() {
                updateUi(() -> {
                    pendingCall = null;
                    setLoading(false);
                    showMessage("Đã gửi mã xác thực OTP tới email của bạn.");
                    showConfirmOtpDialog(email);
                });
            }

            @Override
            public void onError(String errorType, String message) {
                updateUi(() -> {
                    pendingCall = null;
                    setLoading(false);
                    showMessage(message);
                });
            }
        });
    }

    private void showConfirmOtpDialog(String email) {
        EditText input = new EditText(this);
        input.setHint("Nhập mã OTP 6 số");
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        int pad = (int) (18 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle("Xác thực email")
                .setMessage("Nhập mã OTP Cognito đã gửi tới " + email)
                .setView(input)
                .setPositiveButton("Xác thực", (dialog, which) -> {
                    String code = input.getText().toString().trim();
                    if (code.isEmpty()) {
                        showMessage("Vui lòng nhập mã OTP.");
                        return;
                    }
                    setLoading(true);
                    pendingCall = authApi.confirmSignUp(email, code, new CognitoAuthApi.SimpleCallback() {
                        @Override
                        public void onSuccess() {
                            updateUi(() -> {
                                pendingCall = null;
                                setLoading(false);
                                showMessage("Xác thực thành công! Bạn có thể đăng nhập.");
                                etLoginEmail.setText(email);
                                etSignUpPassword.setText("");
                                etSignUpConfirmPassword.setText("");
                                showForm(false, true);
                            });
                        }

                        @Override
                        public void onError(String errorType, String message) {
                            updateUi(() -> {
                                pendingCall = null;
                                setLoading(false);
                                showMessage(message);
                            });
                        }
                    });
                })
                .setNeutralButton("Gửi lại mã", (dialog, which) -> authApi.resendConfirmationCode(
                        email, new CognitoAuthApi.SimpleCallback() {
                            @Override
                            public void onSuccess() {
                                updateUi(() -> showMessage("Đã gửi lại mã OTP."));
                            }

                            @Override
                            public void onError(String errorType, String message) {
                                updateUi(() -> showMessage(message));
                            }
                        }))
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void showForgotPasswordDialog() {
        EditText emailInput = new EditText(this);
        emailInput.setHint("Nhập email đã đăng ký");
        emailInput.setInputType(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailInput.setText(etLoginEmail.getText().toString().trim());
        int pad = (int) (18 * getResources().getDisplayMetrics().density);
        emailInput.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle("Quên mật khẩu")
                .setMessage("Cognito sẽ gửi mã OTP đặt lại mật khẩu tới email của bạn.")
                .setView(emailInput)
                .setPositiveButton("Gửi mã OTP", (dialog, which) -> {
                    String email = emailInput.getText().toString().trim();
                    if (email.isEmpty()) {
                        showMessage("Vui lòng nhập email.");
                        return;
                    }
                    setLoading(true);
                    pendingCall = authApi.forgotPassword(email, new CognitoAuthApi.SimpleCallback() {
                        @Override
                        public void onSuccess() {
                            updateUi(() -> {
                                pendingCall = null;
                                setLoading(false);
                                showConfirmForgotPasswordDialog(email);
                            });
                        }

                        @Override
                        public void onError(String errorType, String message) {
                            updateUi(() -> {
                                pendingCall = null;
                                setLoading(false);
                                showMessage(message);
                            });
                        }
                    });
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void showConfirmForgotPasswordDialog(String email) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad / 2, pad, 0);

        EditText codeInput = new EditText(this);
        codeInput.setHint("Mã OTP 6 số");
        codeInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        container.addView(codeInput);

        EditText passInput = new EditText(this);
        passInput.setHint("Mật khẩu mới (≥12 ký tự, hoa/thường/số/đặc biệt)");
        passInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        container.addView(passInput);

        new AlertDialog.Builder(this)
                .setTitle("Đặt lại mật khẩu")
                .setMessage("Nhập mã OTP đã gửi tới " + email)
                .setView(container)
                .setPositiveButton("Đổi mật khẩu", (dialog, which) -> {
                    String code = codeInput.getText().toString().trim();
                    String newPass = passInput.getText().toString();
                    if (code.isEmpty()) {
                        showMessage("Vui lòng nhập mã OTP.");
                        return;
                    }
                    if (!CognitoAuthApi.isValidCognitoPassword(newPass)) {
                        showMessage("Mật khẩu cần ≥12 ký tự, gồm chữ hoa, chữ thường, số và ký tự đặc biệt.");
                        return;
                    }
                    setLoading(true);
                    pendingCall = authApi.confirmForgotPassword(email, code, newPass,
                            new CognitoAuthApi.SimpleCallback() {
                                @Override
                                public void onSuccess() {
                                    updateUi(() -> {
                                        pendingCall = null;
                                        setLoading(false);
                                        etLoginEmail.setText(email);
                                        showMessage("Đổi mật khẩu thành công! Vui lòng đăng nhập lại.");
                                    });
                                }

                                @Override
                                public void onError(String errorType, String message) {
                                    updateUi(() -> {
                                        pendingCall = null;
                                        setLoading(false);
                                        showMessage(message);
                                    });
                                }
                            });
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void updateUi(final Runnable action) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                action.run();
            }
        });
    }

    private void setLoading(boolean loading) {
        btnSubmit.setEnabled(!loading);
        btnPreview.setEnabled(!loading);
        btnGoogleLogin.setEnabled(!loading);
        btnToggleSignIn.setEnabled(!loading);
        btnToggleSignUp.setEnabled(!loading);
        if (loading) {
            btnSubmit.setText(signUp ? R.string.register_loading : R.string.login_loading);
        } else {
            btnSubmit.setText(signUp ? R.string.create_account : R.string.login);
        }
    }

    private void showMessage(int message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void showMessage(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void openHomeFromSession() {
        String name = SessionStore.getDisplayName(this);
        openHome(name, "", 0, false);
    }

    private void openHome(String firstName, String lastName, int accountId, boolean preview) {
        Intent intent = new Intent(MainActivity.this, HomeActivity.class);
        intent.putExtra(HomeActivity.EXTRA_FIRST_NAME, firstName);
        intent.putExtra(HomeActivity.EXTRA_LAST_NAME, lastName);
        intent.putExtra(HomeActivity.EXTRA_ACCOUNT_ID, accountId);
        intent.putExtra(HomeActivity.EXTRA_PREVIEW, preview);
        startActivity(intent);
        if (!preview) {
            finish();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean(STATE_SIGN_UP, signUp);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        if (pendingCall != null) {
            pendingCall.cancel();
        }
        super.onDestroy();
    }
}
