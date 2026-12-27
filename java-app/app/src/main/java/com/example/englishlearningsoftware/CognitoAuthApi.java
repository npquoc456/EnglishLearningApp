package com.example.englishlearningsoftware;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class CognitoAuthApi {
    private static final MediaType AMZ_JSON = MediaType.get("application/x-amz-json-1.1; charset=utf-8");
    private static final char[] BASE64_URL_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build();

    public static final class TokenResult {
        public final String idToken;
        public final String accessToken;
        public final String refreshToken;
        public final int expiresInSeconds;

        public TokenResult(String idToken, String accessToken, String refreshToken, int expiresInSeconds) {
            this.idToken = idToken;
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.expiresInSeconds = expiresInSeconds;
        }
    }

    public interface AuthCallback {
        void onSuccess(TokenResult tokens);
        void onError(String errorType, String message);
    }

    public interface SimpleCallback {
        void onSuccess();
        void onError(String errorType, String message);
    }

    static String base64UrlNoPadding(byte[] input) {
        StringBuilder out = new StringBuilder((input.length * 4 + 2) / 3);
        int i = 0;
        while (i < input.length) {
            int b0 = input[i++] & 0xFF;
            int b1 = i < input.length ? (input[i++] & 0xFF) : -1;
            int b2 = i < input.length ? (input[i++] & 0xFF) : -1;

            out.append(BASE64_URL_ALPHABET[b0 >>> 2]);
            out.append(BASE64_URL_ALPHABET[((b0 & 0x03) << 4) | (b1 >= 0 ? (b1 >>> 4) : 0)]);
            if (b1 >= 0) {
                out.append(BASE64_URL_ALPHABET[((b1 & 0x0F) << 2) | (b2 >= 0 ? (b2 >>> 6) : 0)]);
            }
            if (b2 >= 0) {
                out.append(BASE64_URL_ALPHABET[b2 & 0x3F]);
            }
        }
        return out.toString();
    }

    static String generateCodeVerifier() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return base64UrlNoPadding(bytes);
    }

    static String generateState() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return base64UrlNoPadding(bytes);
    }

    static String generateCodeChallenge(String verifier) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return base64UrlNoPadding(hash);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 not available", error);
        }
    }

    static String buildGoogleAuthorizeUrl(String domain,
                                          String clientId,
                                          String redirectUri,
                                          String codeChallenge,
                                          String state) {
        HttpUrl base = HttpUrl.get(domain);
        return base.newBuilder()
                .addPathSegments("oauth2/authorize")
                .addQueryParameter("identity_provider", "Google")
                .addQueryParameter("response_type", "code")
                .addQueryParameter("client_id", clientId)
                .addQueryParameter("redirect_uri", redirectUri)
                .addQueryParameter("scope", "openid email profile")
                .addQueryParameter("code_challenge_method", "S256")
                .addQueryParameter("code_challenge", codeChallenge)
                .addQueryParameter("state", state)
                .build()
                .toString();
    }

    static boolean isValidCognitoPassword(String password) {
        if (password == null || password.length() < 12) {
            return false;
        }
        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;
        boolean hasSymbol = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (Character.isUpperCase(c)) {
                hasUpper = true;
            } else if (Character.isLowerCase(c)) {
                hasLower = true;
            } else if (Character.isDigit(c)) {
                hasDigit = true;
            } else if (!Character.isWhitespace(c)) {
                hasSymbol = true;
            }
        }
        return hasUpper && hasLower && hasDigit && hasSymbol;
    }

    static Request buildTokenExchangeRequest(String domain,
                                             String clientId,
                                             String redirectUri,
                                             String code,
                                             String codeVerifier) {
        HttpUrl url = HttpUrl.get(domain).newBuilder().addPathSegments("oauth2/token").build();
        FormBody body = new FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("client_id", clientId)
                .add("code", code)
                .add("redirect_uri", redirectUri)
                .add("code_verifier", codeVerifier)
                .build();
        return new Request.Builder()
                .url(url)
                .post(body)
                .build();
    }

    static Request buildSignInRequest(String region, String clientId, String email, String password)
            throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put("AuthFlow", "USER_PASSWORD_AUTH");
        payload.put("ClientId", clientId);
        JSONObject params = new JSONObject();
        params.put("USERNAME", email);
        params.put("PASSWORD", password);
        payload.put("AuthParameters", params);
        return buildIdpRequest(region, "InitiateAuth", payload);
    }

    static Request buildRefreshRequest(String region, String clientId, String refreshToken)
            throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put("AuthFlow", "REFRESH_TOKEN_AUTH");
        payload.put("ClientId", clientId);
        JSONObject params = new JSONObject();
        params.put("REFRESH_TOKEN", refreshToken);
        payload.put("AuthParameters", params);
        return buildIdpRequest(region, "InitiateAuth", payload);
    }

    static Request buildSignUpRequest(String region,
                                      String clientId,
                                      String email,
                                      String password,
                                      String fullName) throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put("ClientId", clientId);
        payload.put("Username", email);
        payload.put("Password", password);
        JSONArray attributes = new JSONArray();
        attributes.put(new JSONObject().put("Name", "email").put("Value", email));
        if (fullName != null && !fullName.trim().isEmpty()) {
            attributes.put(new JSONObject().put("Name", "name").put("Value", fullName.trim()));
        }
        payload.put("UserAttributes", attributes);
        return buildIdpRequest(region, "SignUp", payload);
    }

    static Request buildConfirmSignUpRequest(String region,
                                             String clientId,
                                             String email,
                                             String code) throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put("ClientId", clientId);
        payload.put("Username", email);
        payload.put("ConfirmationCode", code);
        return buildIdpRequest(region, "ConfirmSignUp", payload);
    }

    static Request buildResendCodeRequest(String region, String clientId, String email)
            throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put("ClientId", clientId);
        payload.put("Username", email);
        return buildIdpRequest(region, "ResendConfirmationCode", payload);
    }

    static Request buildForgotPasswordRequest(String region, String clientId, String email)
            throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put("ClientId", clientId);
        payload.put("Username", email);
        return buildIdpRequest(region, "ForgotPassword", payload);
    }

    static Request buildConfirmForgotPasswordRequest(String region,
                                                     String clientId,
                                                     String email,
                                                     String code,
                                                     String newPassword) throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put("ClientId", clientId);
        payload.put("Username", email);
        payload.put("ConfirmationCode", code);
        payload.put("Password", newPassword);
        return buildIdpRequest(region, "ConfirmForgotPassword", payload);
    }

    private static Request buildIdpRequest(String region, String action, JSONObject payload) {
        String endpoint = "https://cognito-idp." + region + ".amazonaws.com/";
        return new Request.Builder()
                .url(endpoint)
                .header("X-Amz-Target", "AWSCognitoIdentityProviderService." + action)
                .post(RequestBody.create(payload.toString(), AMZ_JSON))
                .build();
    }

    public Call exchangeCodeForTokens(String code, String codeVerifier, AuthCallback callback) {
        Request request = buildTokenExchangeRequest(
                BuildConfig.COGNITO_DOMAIN,
                BuildConfig.COGNITO_CLIENT_ID,
                BuildConfig.COGNITO_REDIRECT_URI,
                code,
                codeVerifier);
        Call call = client.newCall(request);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (!call.isCanceled()) {
                    callback.onError("NetworkError", "Không thể kết nối Cognito để đổi token.");
                }
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response res = response) {
                    ResponseBody body = res.body();
                    String text = body == null ? "" : body.string();
                    if (call.isCanceled()) return;
                    if (!res.isSuccessful()) {
                        String msg = parseOAuthError(text);
                        callback.onError("OAuthError", msg);
                        return;
                    }
                    JSONObject json = new JSONObject(text);
                    String idToken = json.optString("id_token", "");
                    if (idToken.isEmpty()) {
                        callback.onError("InvalidResponse", "Cognito không trả về id_token.");
                        return;
                    }
                    callback.onSuccess(new TokenResult(
                            idToken,
                            json.optString("access_token", ""),
                            json.optString("refresh_token", ""),
                            json.optInt("expires_in", 3600)));
                } catch (IOException | JSONException e) {
                    if (!call.isCanceled()) {
                        callback.onError("ParseError", "Phản hồi token từ Cognito không hợp lệ.");
                    }
                }
            }
        });
        return call;
    }

    public Call signIn(String email, String password, AuthCallback callback) {
        try {
            Request request = buildSignInRequest(
                    BuildConfig.COGNITO_REGION, BuildConfig.COGNITO_CLIENT_ID, email, password);
            return enqueueAuthRequest(request, callback);
        } catch (JSONException e) {
            callback.onError("ClientError", "Không thể tạo yêu cầu đăng nhập.");
            return null;
        }
    }

    public Call refreshTokens(String refreshToken, AuthCallback callback) {
        try {
            Request request = buildRefreshRequest(
                    BuildConfig.COGNITO_REGION, BuildConfig.COGNITO_CLIENT_ID, refreshToken);
            return enqueueAuthRequest(request, callback);
        } catch (JSONException e) {
            callback.onError("ClientError", "Không thể tạo yêu cầu làm mới phiên.");
            return null;
        }
    }

    public Call signUp(String email, String password, String fullName, SimpleCallback callback) {
        try {
            Request request = buildSignUpRequest(
                    BuildConfig.COGNITO_REGION, BuildConfig.COGNITO_CLIENT_ID, email, password, fullName);
            return enqueueSimpleRequest(request, callback);
        } catch (JSONException e) {
            callback.onError("ClientError", "Không thể tạo yêu cầu đăng ký.");
            return null;
        }
    }

    public Call confirmSignUp(String email, String code, SimpleCallback callback) {
        try {
            Request request = buildConfirmSignUpRequest(
                    BuildConfig.COGNITO_REGION, BuildConfig.COGNITO_CLIENT_ID, email, code);
            return enqueueSimpleRequest(request, callback);
        } catch (JSONException e) {
            callback.onError("ClientError", "Không thể tạo yêu cầu xác thực OTP.");
            return null;
        }
    }

    public Call resendConfirmationCode(String email, SimpleCallback callback) {
        try {
            Request request = buildResendCodeRequest(
                    BuildConfig.COGNITO_REGION, BuildConfig.COGNITO_CLIENT_ID, email);
            return enqueueSimpleRequest(request, callback);
        } catch (JSONException e) {
            callback.onError("ClientError", "Không thể gửi lại mã xác thực.");
            return null;
        }
    }

    public Call forgotPassword(String email, SimpleCallback callback) {
        try {
            Request request = buildForgotPasswordRequest(
                    BuildConfig.COGNITO_REGION, BuildConfig.COGNITO_CLIENT_ID, email);
            return enqueueSimpleRequest(request, callback);
        } catch (JSONException e) {
            callback.onError("ClientError", "Không thể tạo yêu cầu quên mật khẩu.");
            return null;
        }
    }

    public Call confirmForgotPassword(String email, String code, String newPassword, SimpleCallback callback) {
        try {
            Request request = buildConfirmForgotPasswordRequest(
                    BuildConfig.COGNITO_REGION, BuildConfig.COGNITO_CLIENT_ID, email, code, newPassword);
            return enqueueSimpleRequest(request, callback);
        } catch (JSONException e) {
            callback.onError("ClientError", "Không thể tạo yêu cầu đặt lại mật khẩu.");
            return null;
        }
    }

    private Call enqueueAuthRequest(Request request, AuthCallback callback) {
        Call call = client.newCall(request);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (!call.isCanceled()) {
                    callback.onError("NetworkError", "Không thể kết nối máy chủ AWS Cognito.");
                }
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response res = response) {
                    ResponseBody body = res.body();
                    String text = body == null ? "" : body.string();
                    if (call.isCanceled()) return;
                    if (!res.isSuccessful()) {
                        String[] err = parseCognitoError(text);
                        callback.onError(err[0], err[1]);
                        return;
                    }
                    JSONObject json = new JSONObject(text);
                    JSONObject result = json.optJSONObject("AuthenticationResult");
                    if (result == null) {
                        callback.onError("ChallengeRequired", "Tài khoản yêu cầu bước xác thực bổ sung.");
                        return;
                    }
                    String idToken = result.optString("IdToken", "");
                    if (idToken.isEmpty()) {
                        callback.onError("InvalidResponse", "Cognito không trả về IdToken.");
                        return;
                    }
                    callback.onSuccess(new TokenResult(
                            idToken,
                            result.optString("AccessToken", ""),
                            result.optString("RefreshToken", ""),
                            result.optInt("ExpiresIn", 3600)));
                } catch (IOException | JSONException e) {
                    if (!call.isCanceled()) {
                        callback.onError("ParseError", "Phản hồi từ Cognito không hợp lệ.");
                    }
                }
            }
        });
        return call;
    }

    private Call enqueueSimpleRequest(Request request, SimpleCallback callback) {
        Call call = client.newCall(request);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (!call.isCanceled()) {
                    callback.onError("NetworkError", "Không thể kết nối máy chủ AWS Cognito.");
                }
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response res = response) {
                    ResponseBody body = res.body();
                    String text = body == null ? "" : body.string();
                    if (call.isCanceled()) return;
                    if (!res.isSuccessful()) {
                        String[] err = parseCognitoError(text);
                        callback.onError(err[0], err[1]);
                        return;
                    }
                    callback.onSuccess();
                } catch (IOException e) {
                    if (!call.isCanceled()) {
                        callback.onError("NetworkError", "Lỗi đọc phản hồi từ AWS Cognito.");
                    }
                }
            }
        });
        return call;
    }

    private static String parseOAuthError(String text) {
        try {
            JSONObject json = new JSONObject(text);
            String desc = json.optString("error_description", "");
            if (!desc.isEmpty()) return desc;
            String err = json.optString("error", "");
            if (!err.isEmpty()) return err;
        } catch (JSONException ignored) {
        }
        return "Đăng nhập Google thất bại.";
    }

    private static String[] parseCognitoError(String text) {
        try {
            JSONObject json = new JSONObject(text);
            String rawType = json.optString("__type", "CognitoError");
            int hashIdx = rawType.indexOf('#');
            String type = hashIdx >= 0 ? rawType.substring(hashIdx + 1) : rawType;
            String message = json.optString("message", json.optString("Message", type));
            return new String[]{type, message};
        } catch (JSONException ignored) {
            return new String[]{"CognitoError", "Yêu cầu xác thực thất bại."};
        }
    }
}
