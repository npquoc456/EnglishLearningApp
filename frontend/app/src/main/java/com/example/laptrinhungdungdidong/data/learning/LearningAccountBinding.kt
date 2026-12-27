package com.example.laptrinhungdungdidong.data.learning

import com.google.gson.Gson
import com.google.gson.JsonObject
import okio.ByteString.Companion.decodeBase64
import java.io.IOException

/** Associates queued data with one immutable token; the server still verifies the JWT. */
internal object LearningAccountBinding {
    fun tokenForAccount(token: String?, expectedAccount: String, nowSeconds: Long = System.currentTimeMillis() / 1000): String {
        val snapshot = token?.takeIf { it.isNotBlank() }
            ?: throw IOException("Vui lòng đăng nhập tài khoản thật để đồng bộ kết quả.")
        val claims = try {
            val parts = snapshot.split('.')
            if (parts.size != 3) throw IllegalArgumentException()
            val payload = parts[1].decodeBase64()?.utf8() ?: throw IllegalArgumentException()
            Gson().fromJson(payload, JsonObject::class.java)
        } catch (_: Exception) {
            throw IOException("Phiên đăng nhập không hợp lệ. Vui lòng đăng nhập lại.")
        }
        val subject = try { claims.get("sub")?.asString?.toLongOrNull()?.takeIf { it > 0 } }
        catch (_: Exception) { null }
        val expires = try { claims.get("exp")?.asLong ?: 0L } catch (_: Exception) { 0L }
        if (subject == null || expires <= nowSeconds + 30) {
            throw IOException("Phiên đăng nhập hết hạn hoặc không hợp lệ. Vui lòng đăng nhập lại.")
        }
        if (expectedAccount != "user_$subject") throw LearningAccountChangedException()
        return snapshot
    }
}

internal class LearningAccountChangedException : IOException(
    "Tài khoản đã thay đổi. Kết quả vẫn được lưu cho tài khoản ban đầu."
)
