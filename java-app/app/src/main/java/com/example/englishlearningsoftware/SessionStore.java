package com.example.englishlearningsoftware;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

public final class SessionStore {
    private static final String PREFS_NAME = "aws_auth_session";
    private static final String KEY_ID_TOKEN = "id_token";
    private static final String KEY_ACCESS_TOKEN = "access_token";
    private static final String KEY_REFRESH_TOKEN = "refresh_token";
    private static final String KEY_EXPIRES_AT_MS = "expires_at_ms";
    private static final String KEY_USER_SUB = "user_sub";
    private static final String KEY_USER_EMAIL = "user_email";
    private static final String KEY_DISPLAY_NAME = "display_name";
    private static final String KEY_KEEP_SIGNED_IN = "keep_signed_in";
    private static final String KEY_PKCE_VERIFIER = "pkce_verifier";
    private static final String KEY_PKCE_STATE = "pkce_state";
    private static final long REFRESH_BUFFER_MS = 120_000L;

    private SessionStore() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static void saveTokens(Context context,
                                  String idToken,
                                  String accessToken,
                                  String refreshToken,
                                  int expiresInSeconds,
                                  boolean keepSignedIn) {
        long expiresAtMs = System.currentTimeMillis() + Math.max(60, expiresInSeconds) * 1000L;
        SharedPreferences.Editor editor = prefs(context).edit()
                .putString(KEY_ID_TOKEN, idToken)
                .putString(KEY_ACCESS_TOKEN, accessToken == null ? "" : accessToken)
                .putLong(KEY_EXPIRES_AT_MS, expiresAtMs)
                .putBoolean(KEY_KEEP_SIGNED_IN, keepSignedIn);

        if (refreshToken != null && !refreshToken.isEmpty()) {
            editor.putString(KEY_REFRESH_TOKEN, refreshToken);
        }

        JSONObject claims = decodeJwtPayload(idToken);
        if (claims != null) {
            String sub = claims.optString("sub", "").trim();
            String email = claims.optString("email", "").trim();
            String name = claims.optString("name", "").trim();
            if (name.isEmpty()) {
                String given = claims.optString("given_name", "").trim();
                String family = claims.optString("family_name", "").trim();
                name = (given + " " + family).trim();
            }
            if (name.isEmpty() && email.contains("@")) {
                name = email.substring(0, email.indexOf('@'));
            }
            if (!sub.isEmpty()) {
                editor.putString(KEY_USER_SUB, sub);
            }
            if (!email.isEmpty()) {
                editor.putString(KEY_USER_EMAIL, email);
            }
            if (!name.isEmpty()) {
                editor.putString(KEY_DISPLAY_NAME, name);
            }
        }
        editor.apply();
    }

    public static String getIdToken(Context context) {
        return prefs(context).getString(KEY_ID_TOKEN, "");
    }

    public static String getRefreshToken(Context context) {
        return prefs(context).getString(KEY_REFRESH_TOKEN, "");
    }

    public static String getUserSub(Context context) {
        return prefs(context).getString(KEY_USER_SUB, "");
    }

    public static String getEmail(Context context) {
        return prefs(context).getString(KEY_USER_EMAIL, "");
    }

    public static String getDisplayName(Context context) {
        return prefs(context).getString(KEY_DISPLAY_NAME, "");
    }

    public static boolean isSignedIn(Context context) {
        return !getIdToken(context).isEmpty() && !getUserSub(context).isEmpty();
    }

    public static boolean isTokenExpiringSoon(Context context) {
        long expiresAt = prefs(context).getLong(KEY_EXPIRES_AT_MS, 0L);
        return System.currentTimeMillis() + REFRESH_BUFFER_MS >= expiresAt;
    }

    public static boolean shouldAutoSignIn(Context context) {
        SharedPreferences p = prefs(context);
        boolean keep = p.getBoolean(KEY_KEEP_SIGNED_IN, false);
        if (!keep || !isSignedIn(context)) {
            return false;
        }
        return !isTokenExpiringSoon(context) || !getRefreshToken(context).isEmpty();
    }

    public static void savePkce(Context context, String verifier, String state) {
        prefs(context).edit()
                .putString(KEY_PKCE_VERIFIER, verifier)
                .putString(KEY_PKCE_STATE, state)
                .apply();
    }

    public static String getPkceVerifier(Context context) {
        return prefs(context).getString(KEY_PKCE_VERIFIER, "");
    }

    public static String getPkceState(Context context) {
        return prefs(context).getString(KEY_PKCE_STATE, "");
    }

    public static void clearPkce(Context context) {
        prefs(context).edit()
                .remove(KEY_PKCE_VERIFIER)
                .remove(KEY_PKCE_STATE)
                .apply();
    }

    public static void clear(Context context) {
        prefs(context).edit().clear().apply();
    }

    public static void withFreshToken(Context context, java.util.function.Consumer<String> onToken) {
        if (!isSignedIn(context)) {
            return;
        }
        String currentToken = getIdToken(context);
        if (!isTokenExpiringSoon(context)) {
            onToken.accept(currentToken);
            return;
        }
        String refreshToken = getRefreshToken(context);
        if (refreshToken.isEmpty()) {
            onToken.accept(currentToken);
            return;
        }
        final Context appContext = context.getApplicationContext();
        new CognitoAuthApi().refreshTokens(refreshToken, new CognitoAuthApi.AuthCallback() {
            @Override
            public void onSuccess(CognitoAuthApi.TokenResult tokens) {
                boolean keep = prefs(appContext).getBoolean(KEY_KEEP_SIGNED_IN, true);
                saveTokens(appContext, tokens.idToken, tokens.accessToken,
                        tokens.refreshToken, tokens.expiresInSeconds, keep);
                onToken.accept(tokens.idToken);
            }

            @Override
            public void onError(String errorType, String message) {
                onToken.accept(currentToken);
            }
        });
    }

    private static JSONObject decodeJwtPayload(String jwt) {
        if (jwt == null) {
            return null;
        }
        String[] parts = jwt.split("\\.");
        if (parts.length < 2) {
            return null;
        }
        try {
            byte[] decoded = Base64.decode(parts[1], Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
            return new JSONObject(new String(decoded, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException | JSONException ignored) {
            return null;
        }
    }
}
