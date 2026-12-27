package com.example.englishlearningsoftware;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class CloudApi {
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final HttpUrl baseUrl;
    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build();

    public interface JsonCallback {
        void onSuccess(JSONObject body);
        void onError(int code, String message);
    }

    public interface SimpleCallback {
        void onSuccess();
        void onError(int code, String message);
    }

    public CloudApi() {
        this(BuildConfig.API_BASE_URL);
    }

    public CloudApi(String baseUrl) {
        this.baseUrl = HttpUrl.get(baseUrl);
    }

    public Call getMe(String idToken, JsonCallback callback) {
        Request request = authBuilder("me", idToken).get().build();
        return enqueueJson(request, callback);
    }

    public Call updateMe(String idToken,
                         String displayName,
                         String learningGoal,
                         int dailyMinutes,
                         String phoneNumber,
                         JsonCallback callback) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("displayName", displayName);
            payload.put("learningGoal", learningGoal);
            payload.put("dailyMinutes", dailyMinutes);
            payload.put("phoneNumber", phoneNumber == null ? "" : phoneNumber);
            Request request = authBuilder("me", idToken)
                    .put(RequestBody.create(payload.toString(), JSON))
                    .build();
            return enqueueJson(request, callback);
        } catch (JSONException e) {
            callback.onError(0, "Không thể tạo dữ liệu cập nhật hồ sơ.");
            return null;
        }
    }

    public Call requestAvatarUploadUrl(String idToken, String contentType, JsonCallback callback) {
        try {
            JSONObject payload = new JSONObject().put("contentType", contentType);
            Request request = authBuilder("me/avatar/upload-url", idToken)
                    .post(RequestBody.create(payload.toString(), JSON))
                    .build();
            return enqueueJson(request, callback);
        } catch (JSONException e) {
            callback.onError(0, "Không thể tạo yêu cầu tải ảnh.");
            return null;
        }
    }

    public Call uploadToPresignedUrl(String uploadUrl,
                                     String contentType,
                                     byte[] data,
                                     SimpleCallback callback) {
        Request request = new Request.Builder()
                .url(uploadUrl)
                .put(RequestBody.create(data, MediaType.get(contentType)))
                .build();
        Call call = client.newCall(request);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (!call.isCanceled()) {
                    callback.onError(0, "Lỗi mạng khi tải ảnh lên S3.");
                }
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response res = response) {
                    if (call.isCanceled()) return;
                    if (res.isSuccessful()) {
                        callback.onSuccess();
                    } else {
                        callback.onError(res.code(), "Tải ảnh lên S3 thất bại (HTTP " + res.code() + ").");
                    }
                }
            }
        });
        return call;
    }

    public Call getFlashcards(String idToken, JsonCallback callback) {
        Request request = authBuilder("flashcards", idToken).get().build();
        return enqueueJson(request, callback);
    }

    public Call createFlashcard(String idToken,
                                String word,
                                String type,
                                String meaning,
                                String example,
                                JsonCallback callback) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("word", word);
            payload.put("type", type == null ? "" : type);
            payload.put("meaning", meaning);
            payload.put("example", example == null ? "" : example);
            Request request = authBuilder("flashcards", idToken)
                    .post(RequestBody.create(payload.toString(), JSON))
                    .build();
            return enqueueJson(request, callback);
        } catch (JSONException e) {
            callback.onError(0, "Không thể tạo dữ liệu từ vựng.");
            return null;
        }
    }

    public Call deleteFlashcard(String idToken, String cloudId, SimpleCallback callback) {
        HttpUrl url = baseUrl.newBuilder()
                .addPathSegment("flashcards")
                .addPathSegment(cloudId)
                .build();
        Request request = new Request.Builder()
                .url(url)
                .header("Authorization", "Bearer " + idToken)
                .delete()
                .build();
        Call call = client.newCall(request);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (!call.isCanceled()) {
                    callback.onError(0, "Không thể kết nối máy chủ khi xóa từ.");
                }
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response res = response) {
                    if (call.isCanceled()) return;
                    if (res.isSuccessful() || res.code() == 404) {
                        callback.onSuccess();
                    } else {
                        callback.onError(res.code(), "Xóa trên cloud thất bại (HTTP " + res.code() + ").");
                    }
                }
            }
        });
        return call;
    }

    public Call recordAttempt(String idToken,
                              String exerciseType,
                              int score,
                              int total,
                              JsonCallback callback) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("exerciseType", exerciseType);
            payload.put("score", score);
            payload.put("total", total);
            Request request = authBuilder("attempts", idToken)
                    .post(RequestBody.create(payload.toString(), JSON))
                    .build();
            return enqueueJson(request, callback);
        } catch (JSONException e) {
            callback.onError(0, "Không thể tạo dữ liệu kết quả bài tập.");
            return null;
        }
    }

    public Call submitFlashcardSession(String idToken,
                                       org.json.JSONArray items,
                                       JsonCallback callback) {
        try {
            JSONObject payload = new JSONObject().put("items", items);
            Request request = authBuilder("analytics/flashcard-sessions", idToken)
                    .post(RequestBody.create(payload.toString(), JSON))
                    .build();
            return enqueueJson(request, callback);
        } catch (JSONException e) {
            callback.onError(0, "Không thể tạo dữ liệu phiên luyện Flashcard.");
            return null;
        }
    }

    public Call getFlashcardAnalytics(String idToken, JsonCallback callback) {
        Request request = authBuilder("analytics/flashcard-summary", idToken).get().build();
        return enqueueJson(request, callback);
    }

    public Call evaluateWriting(String idToken,
                                String prompt,
                                String userText,
                                JsonCallback callback) {
        try {
            JSONObject payload = new JSONObject()
                    .put("prompt", prompt == null ? "" : prompt)
                    .put("userText", userText);
            Request request = authBuilder("writing/evaluate", idToken)
                    .post(RequestBody.create(payload.toString(), JSON))
                    .build();
            return enqueueJson(request, callback);
        } catch (JSONException e) {
            callback.onError(0, "Không thể tạo yêu cầu chấm bài viết.");
            return null;
        }
    }

    public Call getWritingHistory(String idToken, JsonCallback callback) {
        Request request = authBuilder("writing/history", idToken).get().build();
        return enqueueJson(request, callback);
    }

    public Call enrichFlashcard(String idToken, String word, JsonCallback callback) {
        try {
            JSONObject payload = new JSONObject().put("word", word);
            Request request = authBuilder("flashcards/enrich", idToken)
                    .post(RequestBody.create(payload.toString(), JSON))
                    .build();
            return enqueueJson(request, callback);
        } catch (JSONException e) {
            callback.onError(0, "Không thể tạo yêu cầu điền tự động.");
            return null;
        }
    }

    public Call getStreaks(String idToken, JsonCallback callback) {
        Request request = authBuilder("streaks", idToken).get().build();
        return enqueueJson(request, callback);
    }

    public Call updateReminder(String idToken,
                               boolean enabled,
                               int hour,
                               int minute,
                               String timezone,
                               JsonCallback callback) {
        try {
            JSONObject payload = new JSONObject()
                    .put("enabled", enabled)
                    .put("hour", hour)
                    .put("minute", minute)
                    .put("timezone", timezone == null ? "Asia/Ho_Chi_Minh" : timezone);
            Request request = authBuilder("streaks/reminder", idToken)
                    .put(RequestBody.create(payload.toString(), JSON))
                    .build();
            return enqueueJson(request, callback);
        } catch (JSONException e) {
            callback.onError(0, "Không thể tạo dữ liệu cài đặt nhắc nhở.");
            return null;
        }
    }

    private Request.Builder authBuilder(String pathSegments, String idToken) {
        HttpUrl url = baseUrl.newBuilder().addPathSegments(pathSegments).build();
        return new Request.Builder()
                .url(url)
                .header("Authorization", "Bearer " + idToken);
    }

    private Call enqueueJson(Request request, JsonCallback callback) {
        Call call = client.newCall(request);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (!call.isCanceled()) {
                    callback.onError(0, "Không thể kết nối máy chủ AWS API.");
                }
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response res = response) {
                    ResponseBody body = res.body();
                    String text = body == null ? "" : body.string();
                    if (call.isCanceled()) return;
                    if (!res.isSuccessful()) {
                        callback.onError(res.code(), parseApiError(res.code(), text));
                        return;
                    }
                    JSONObject json = text.isEmpty() ? new JSONObject() : new JSONObject(text);
                    callback.onSuccess(json);
                } catch (IOException | JSONException e) {
                    if (!call.isCanceled()) {
                        callback.onError(0, "Phản hồi từ máy chủ AWS không hợp lệ.");
                    }
                }
            }
        });
        return call;
    }

    private static String parseApiError(int code, String text) {
        try {
            JSONObject json = new JSONObject(text);
            String error = json.optString("error", json.optString("message", ""));
            if (!error.isEmpty()) {
                return error;
            }
        } catch (JSONException ignored) {
        }
        return "Lỗi máy chủ (HTTP " + code + ").";
    }
}
