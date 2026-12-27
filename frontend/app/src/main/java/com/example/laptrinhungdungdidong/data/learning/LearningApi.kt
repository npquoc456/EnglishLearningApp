package com.example.laptrinhungdungdidong.data.learning

import android.content.Context
import android.os.Build
import com.example.laptrinhungdungdidong.BuildConfig
import com.example.laptrinhungdungdidong.data.session.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Learning features use the same Spring server and login as FLASHCARD VN. */
object LearningApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(65, TimeUnit.SECONDS)
        .build()

    suspend fun request(context: Context, method: String, path: String, body: JSONObject? = null,
                        expectedAccount: String? = null): JSONObject {
        // Capture before dispatch. A later account change must never replace this request's token.
        val account = expectedAccount ?: LearningStore.accountKey(context)
        val tokenSnapshot = SessionManager(context.applicationContext).getAuthToken()
        return withContext(Dispatchers.IO) {
            val session = SessionManager(context.applicationContext)
            if (session.isDemoMode() || !session.isLoggedIn()) {
                throw IOException("Vui lòng đăng nhập tài khoản thật để sử dụng tính năng trực tuyến.")
            }
            if (LearningStore.accountKey(context) != account) throw LearningAccountChangedException()
            val boundToken = LearningAccountBinding.tokenForAccount(tokenSnapshot, account)
            require(path.matches(Regex("[a-zA-Z0-9/_-]+")) && !path.startsWith('/'))
            val base = when {
                BuildConfig.PUBLIC_API_BASE_URL.isNotBlank() -> BuildConfig.PUBLIC_API_BASE_URL
                Build.FINGERPRINT.startsWith("generic") || Build.FINGERPRINT.contains("emulator", true) ||
                    Build.MODEL.contains("sdk_gphone", true) -> "http://10.0.2.2:8080/"
                else -> BuildConfig.PHONE_API_BASE_URL
            }
            val url = base.toHttpUrl().newBuilder().addPathSegments("api/learning/$path").build()
            val verb = method.uppercase(java.util.Locale.ROOT)
            val payload = if (verb in setOf("POST", "PUT", "PATCH")) {
                (body ?: JSONObject()).toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            } else null
            val request = Request.Builder().url(url)
                .header("Authorization", "Bearer $boundToken")
                .header("Accept", "application/json").method(verb, payload).build()
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val message = when (response.code) {
                            401, 403 -> "Phiên đăng nhập hết hạn. Vui lòng đăng nhập lại."
                            404 -> "Máy chủ chưa cập nhật tính năng học tập này."
                            429 -> "Có quá nhiều yêu cầu. Vui lòng thử lại sau."
                            502, 503, 504 -> "Dịch vụ AI tạm thời chưa sẵn sàng. Vui lòng thử lại sau."
                            else -> "Không hoàn thành yêu cầu (HTTP ${response.code})."
                        }
                        throw LearningRequestException(message)
                    }
                    val raw = response.body?.string().orEmpty()
                    if (raw.isBlank()) JSONObject() else try {
                        JSONObject(raw)
                    } catch (_: Exception) {
                        throw LearningRequestException("Phản hồi từ máy chủ không hợp lệ.")
                    }
                }
            } catch (error: LearningRequestException) {
                throw error
            } catch (_: IOException) {
                throw IOException("Không kết nối được máy chủ. Kiểm tra mạng và thử lại.")
            }
        }
    }

    private class LearningRequestException(message: String) : IOException(message)
}
