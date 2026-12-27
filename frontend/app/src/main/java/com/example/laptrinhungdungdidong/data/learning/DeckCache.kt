package com.example.laptrinhungdungdidong.data.learning

import android.content.Context
import com.example.laptrinhungdungdidong.data.api.ApiClient
import com.example.laptrinhungdungdidong.data.models.CardResponse
import com.example.laptrinhungdungdidong.data.models.CardProgressResponse
import com.example.laptrinhungdungdidong.data.models.DeckResponse
import com.example.laptrinhungdungdidong.data.session.SessionManager
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/** User-scoped download cache; downloaded cards can be read while the network is unavailable. */
class DeckCache(context: Context) {
    private val context = context.applicationContext
    private val prefs = context.getSharedPreferences("deck_cache_${LearningStore.accountKey(context)}", Context.MODE_PRIVATE)
    private val gson = Gson()
    fun enabled() = prefs.getBoolean("enabled", false)
    fun disable() { prefs.edit().clear().apply() }
    fun decks(): List<DeckResponse> = decode("decks", object : TypeToken<List<DeckResponse>>() {})
    fun cards(deckId: Long): List<CardResponse> = decode("cards_$deckId", object : TypeToken<List<CardResponse>>() {})
    fun progress(deckId: Long): List<CardProgressResponse> = decode("progress_$deckId", object : TypeToken<List<CardProgressResponse>>() {})
    private fun <T> decode(key: String, type: TypeToken<List<T>>): List<T> = try {
        if (!enabled()) emptyList() else gson.fromJson(prefs.getString(key, "[]"), type.type) ?: emptyList()
    } catch (_: Exception) { emptyList() }
    suspend fun download(): Int {
        val user = SessionManager(context).getUser() ?: error("Vui lòng đăng nhập")
        val response = ApiClient.service.getDecksByUserId(user.id)
        check(response.isSuccessful) { "Không tải được danh sách bộ thẻ" }
        val decks = response.body().orEmpty()
        val editor = prefs.edit().clear()
        var total = 0
        for (deck in decks) {
            val cards = ApiClient.service.getCardsByDeckId(deck.id)
            check(cards.isSuccessful) { "Chưa tải được bộ ${deck.title}" }
            val rows = cards.body().orEmpty()
            total += rows.size
            editor.putString("cards_${deck.id}", gson.toJson(rows))
            val progress = ApiClient.service.getCardProgress(user.id, deck.id)
            if (progress.isSuccessful) editor.putString("progress_${deck.id}", gson.toJson(progress.body().orEmpty()))
        }
        editor.putString("decks", gson.toJson(decks)).putBoolean("enabled", true).apply()
        return total
    }
}
