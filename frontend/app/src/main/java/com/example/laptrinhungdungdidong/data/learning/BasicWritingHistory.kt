package com.example.laptrinhungdungdidong.data.learning

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Rule-based checks remain on this device and are never mixed with the AI server's history. */
class BasicWritingHistory(context: Context) {
    private val context = context.applicationContext
    private val account = LearningStore.accountKey(this.context)
    private val prefs = this.context.getSharedPreferences("basic_writing_$account", Context.MODE_PRIVATE)

    private fun currentAccount() = LearningStore.accountKey(context) == account

    fun items(): List<JSONObject> {
        if (!currentAccount()) return emptyList()
        return try {
            val rows = JSONArray(prefs.getString("items", "[]") ?: "[]")
            (0 until minOf(rows.length(), 20)).mapNotNull { rows.optJSONObject(it) }
        } catch (_: Exception) { emptyList() }
    }

    fun save(result: JSONObject) {
        check(currentAccount()) { "Tài khoản đã thay đổi. Hãy mở lại màn hình để kiểm tra bài viết." }
        val rows = JSONArray()
        rows.put(JSONObject(result.toString()).put("savedAt", System.currentTimeMillis()))
        items().take(19).forEach { rows.put(it) }
        prefs.edit().putString("items", rows.toString()).apply()
    }
}
