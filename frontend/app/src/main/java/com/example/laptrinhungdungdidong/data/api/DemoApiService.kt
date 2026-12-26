package com.example.laptrinhungdungdidong.data.api

import com.example.laptrinhungdungdidong.data.models.CardCreateRequest
import com.example.laptrinhungdungdidong.data.models.CardProgressResponse
import com.example.laptrinhungdungdidong.data.models.CardResponse
import com.example.laptrinhungdungdidong.data.models.CardReviewRequest
import com.example.laptrinhungdungdidong.data.models.DeckCreateRequest
import com.example.laptrinhungdungdidong.data.models.DeckResponse
import com.example.laptrinhungdungdidong.data.models.DeckUpdateRequest
import com.example.laptrinhungdungdidong.data.models.DueCountResponse
import com.example.laptrinhungdungdidong.data.models.StudySessionCreateRequest
import com.example.laptrinhungdungdidong.data.models.StudySessionResponse
import com.example.laptrinhungdungdidong.data.models.StudySummaryResponse
import com.example.laptrinhungdungdidong.data.models.UserLoginRequest
import com.example.laptrinhungdungdidong.data.models.UserRegisterRequest
import com.example.laptrinhungdungdidong.data.models.UserResponse
import com.example.laptrinhungdungdidong.data.models.UserUpdateRequest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import retrofit2.Response
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

/**
 * In-memory mock implementation of [ApiService] for offline Demo Mode.
 */
object DemoApiService : ApiService {

    const val DEMO_USER_ID = -1L

    private var demoUser: UserResponse = defaultDemoUser()
    private val decks = mutableListOf<DeckResponse>()
    private val cards = mutableListOf<CardResponse>()
    private val progressMap = mutableMapOf<Long, CardProgressResponse>()
    private val sessions = mutableListOf<StudySessionResponse>()
    private var demoAvatarBytes: ByteArray? = null
    private var nextDeckId = 100L
    private var nextCardId = 1000L
    private var nextSessionId = 5000L

    init {
        reset()
    }

    fun defaultDemoUser(): UserResponse = UserResponse(
        id = DEMO_USER_ID,
        fullName = "Khách Demo",
        email = "demo@flashcard.vn (Chế độ Demo)",
        avatarUrl = null,
        currentStreak = 3,
        lastStudyDate = dateStringOffset(0).substring(0, 10),
        defaultStudyDirection = null,
        dailyNewCardsLimit = 20,
        autoPlayAudio = true,
        reminderTime = null,
        createdAt = dateStringOffset(-7),
        accessToken = null
    )

    fun reset() {
        synchronized(this) {
            demoUser = defaultDemoUser()
            decks.clear()
            cards.clear()
            progressMap.clear()
            sessions.clear()
            demoAvatarBytes = null
            nextDeckId = 100L
            nextCardId = 1000L
            nextSessionId = 5000L

            val deck1Id = 1L
            val deck2Id = 2L
            val nowStr = dateStringOffset(0)

            decks.add(
                DeckResponse(
                    id = deck1Id,
                    userId = DEMO_USER_ID,
                    title = "IELTS Essential Vocabulary",
                    categoryTag = "IELTS",
                    visibility = "PUBLIC",
                    totalCards = 6,
                    lastStudiedAt = dateStringOffset(-1),
                    createdAt = dateStringOffset(-5),
                    updatedAt = nowStr
                )
            )
            decks.add(
                DeckResponse(
                    id = deck2Id,
                    userId = DEMO_USER_ID,
                    title = "Giao tiếp hàng ngày",
                    categoryTag = "Giao tiếp",
                    visibility = "PUBLIC",
                    totalCards = 5,
                    lastStudiedAt = dateStringOffset(-2),
                    createdAt = dateStringOffset(-6),
                    updatedAt = nowStr
                )
            )

            val sampleCards = listOf(
                CardResponse(101L, deck1Id, "resilient", "Kiên cường, mau phục hồi", "adj", "/rɪˈzɪl.i.ənt/", null, 1, nowStr),
                CardResponse(102L, deck1Id, "ubiquitous", "Có mặt ở khắp mọi nơi", "adj", "/juːˈbɪk.wɪ.təs/", null, 2, nowStr),
                CardResponse(103L, deck1Id, "meticulous", "Tỉ mỉ, kỹ lưỡng", "adj", "/məˈtɪk.jə.ləs/", null, 3, nowStr),
                CardResponse(104L, deck1Id, "pragmatic", "Thực tế, thực dụng", "adj", "/præɡˈmæt.ɪk/", null, 4, nowStr),
                CardResponse(105L, deck1Id, "eloquent", "Hùng biện, lưu loát", "adj", "/ˈel.ə.kwənt/", null, 5, nowStr),
                CardResponse(106L, deck1Id, "ephemeral", "Phù du, ngắn ngủi", "adj", "/ɪˈfem.ər.əl/", null, 6, nowStr),
                CardResponse(201L, deck2Id, "schedule", "Lịch trình, lên lịch", "noun", "/ˈʃed.juːl/", null, 1, nowStr),
                CardResponse(202L, deck2Id, "recommend", "Gợi ý, đề xuất", "verb", "/ˌrek.əˈmend/", null, 2, nowStr),
                CardResponse(203L, deck2Id, "available", "Có sẵn, rảnh rỗi", "adj", "/əˈveɪ.lə.bəl/", null, 3, nowStr),
                CardResponse(204L, deck2Id, "appreciate", "Trân trọng, cảm kích", "verb", "/əˈpriː.ʃi.eɪt/", null, 4, nowStr),
                CardResponse(205L, deck2Id, "deadline", "Hạn chót", "noun", "/ˈded.laɪn/", null, 5, nowStr)
            )
            cards.addAll(sampleCards)

            // 2 MASTERED cards (scheduled 5 days ahead), 2 LEARNING cards (due now), rest NEW
            progressMap[101L] = CardProgressResponse(101L, "MASTERED", 3, 5, dateStringOffset(5))
            progressMap[201L] = CardProgressResponse(201L, "MASTERED", 3, 5, dateStringOffset(5))
            progressMap[102L] = CardProgressResponse(102L, "LEARNING", 1, 1, dateStringOffset(-1))
            progressMap[202L] = CardProgressResponse(202L, "LEARNING", 1, 1, dateStringOffset(-1))

            sessions.add(
                StudySessionResponse(
                    id = 1L,
                    userId = DEMO_USER_ID,
                    deckId = deck1Id,
                    deckTitle = "IELTS Essential Vocabulary",
                    studyMode = "REVIEW",
                    totalCards = 6,
                    correctCards = 5,
                    durationSeconds = 185,
                    studiedAt = dateStringOffset(-1)
                )
            )
            sessions.add(
                StudySessionResponse(
                    id = 2L,
                    userId = DEMO_USER_ID,
                    deckId = deck2Id,
                    deckTitle = "Giao tiếp hàng ngày",
                    studyMode = "LEARN",
                    totalCards = 5,
                    correctCards = 4,
                    durationSeconds = 140,
                    studiedAt = dateStringOffset(-2)
                )
            )
        }
    }

    private fun dateStringOffset(daysOffset: Int, minutesOffset: Int = 0): String {
        val cal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, daysOffset)
            add(Calendar.MINUTE, minutesOffset)
        }
        return SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(cal.time)
    }

    private fun nowFormatted(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())

    private fun isDue(cardId: Long, now: String): Boolean {
        val next = progressMap[cardId]?.nextReviewAt ?: return true
        return next.take(19) <= now
    }

    private fun notFound(): Response<Nothing> =
        Response.error(404, "".toResponseBody(null))

    override suspend fun getCardProgress(userId: Long, deckId: Long): Response<List<CardProgressResponse>> =
        synchronized(this) {
            val deckCardIds = cards.filter { it.deckId == deckId }.map { it.id }.toSet()
            Response.success(progressMap.values.filter { it.cardId in deckCardIds })
        }

    override suspend fun getStudySummary(userId: Long): Response<StudySummaryResponse> =
        synchronized(this) {
            val now = nowFormatted()
            val total = cards.size.toLong()
            val mastered = cards.count { progressMap[it.id]?.status == "MASTERED" }.toLong()
            val learning = cards.count { progressMap[it.id]?.status == "LEARNING" }.toLong()
            val newCards = cards.count { progressMap[it.id] == null }.toLong()
            val due = cards.count { isDue(it.id, now) }.toLong()
            Response.success(StudySummaryResponse(total, mastered, learning, newCards, due))
        }

    override suspend fun getDueCount(userId: Long): Response<DueCountResponse> =
        synchronized(this) {
            val now = nowFormatted()
            val due = cards.count { isDue(it.id, now) }.toLong()
            Response.success(DueCountResponse(due))
        }

    override suspend fun reviewCard(request: CardReviewRequest): Response<CardProgressResponse> =
        synchronized(this) {
            val prev = progressMap[request.cardId]
            val prevReps = prev?.repetitionCount ?: 0
            val prevDays = prev?.intervalDays ?: 0

            val updated = when (request.rating.uppercase(Locale.US)) {
                "AGAIN" -> CardProgressResponse(
                    cardId = request.cardId,
                    status = "LEARNING",
                    repetitionCount = 0,
                    intervalDays = 0,
                    nextReviewAt = dateStringOffset(0, minutesOffset = 10)
                )
                "HARD" -> {
                    val days = maxOf(1, ceil(prevDays * 1.2).toInt())
                    CardProgressResponse(
                        cardId = request.cardId,
                        status = "LEARNING",
                        repetitionCount = prevReps + 1,
                        intervalDays = days,
                        nextReviewAt = dateStringOffset(days)
                    )
                }
                "GOOD" -> {
                    val days = when (prevReps) {
                        0 -> 1
                        1 -> 3
                        else -> maxOf(prevDays + 1, ceil(prevDays * 2.5).toInt())
                    }
                    val reps = prevReps + 1
                    CardProgressResponse(
                        cardId = request.cardId,
                        status = if (reps >= 3) "MASTERED" else "LEARNING",
                        repetitionCount = reps,
                        intervalDays = days,
                        nextReviewAt = dateStringOffset(days)
                    )
                }
                else -> { // EASY
                    val days = if (prevDays == 0) 4 else maxOf(4, ceil(prevDays * 2.8).toInt())
                    CardProgressResponse(
                        cardId = request.cardId,
                        status = "MASTERED",
                        repetitionCount = prevReps + 1,
                        intervalDays = days,
                        nextReviewAt = dateStringOffset(days)
                    )
                }
            }
            progressMap[request.cardId] = updated
            Response.success(updated)
        }

    override suspend fun uploadAvatar(id: Long, image: MultipartBody.Part): Response<Unit> =
        synchronized(this) {
            val buffer = Buffer()
            image.body.writeTo(buffer)
            demoAvatarBytes = buffer.readByteArray()
            Response.success(Unit)
        }

    override suspend fun getAvatar(id: Long): Response<ResponseBody> =
        synchronized(this) {
            val bytes = demoAvatarBytes
            if (bytes == null || bytes.isEmpty()) {
                Response.error(404, "".toResponseBody(null))
            } else {
                Response.success(bytes.toResponseBody("image/jpeg".toMediaType()))
            }
        }

    override suspend fun login(request: UserLoginRequest): Response<UserResponse> =
        synchronized(this) { Response.success(demoUser) }

    override suspend fun register(request: UserRegisterRequest): Response<UserResponse> =
        synchronized(this) { Response.success(demoUser) }

    override suspend fun getUserById(id: Long): Response<UserResponse> =
        synchronized(this) { Response.success(demoUser) }

    override suspend fun updateUser(id: Long, request: UserUpdateRequest): Response<UserResponse> =
        synchronized(this) {
            demoUser = demoUser.copy(
                fullName = request.fullName ?: demoUser.fullName,
                avatarUrl = request.avatarUrl ?: demoUser.avatarUrl,
                defaultStudyDirection = request.defaultStudyDirection ?: demoUser.defaultStudyDirection,
                dailyNewCardsLimit = request.dailyNewCardsLimit ?: demoUser.dailyNewCardsLimit,
                autoPlayAudio = request.autoPlayAudio ?: demoUser.autoPlayAudio,
                reminderTime = request.reminderTime ?: demoUser.reminderTime
            )
            Response.success(demoUser)
        }

    override suspend fun getAllDecks(): Response<List<DeckResponse>> =
        synchronized(this) { Response.success(decks.toList()) }

    override suspend fun searchDecks(keyword: String?): Response<List<DeckResponse>> =
        synchronized(this) {
            if (keyword.isNullOrBlank()) {
                Response.success(decks.toList())
            } else {
                val q = keyword.trim()
                Response.success(
                    decks.filter {
                        it.title.contains(q, ignoreCase = true) ||
                            (it.categoryTag?.contains(q, ignoreCase = true) == true)
                    }
                )
            }
        }

    override suspend fun getDeckById(id: Long): Response<DeckResponse> =
        synchronized(this) {
            val found = decks.find { it.id == id }
            if (found != null) Response.success(found)
            else Response.error(404, "".toResponseBody(null))
        }

    override suspend fun getDecksByUserId(userId: Long): Response<List<DeckResponse>> =
        synchronized(this) { Response.success(decks.toList()) }

    override suspend fun createDeck(request: DeckCreateRequest): Response<DeckResponse> =
        synchronized(this) {
            val now = nowFormatted()
            val created = DeckResponse(
                id = nextDeckId++,
                userId = DEMO_USER_ID,
                title = request.title,
                categoryTag = request.categoryTag,
                visibility = request.visibility,
                totalCards = 0,
                lastStudiedAt = null,
                createdAt = now,
                updatedAt = now
            )
            decks.add(0, created)
            Response.success(created)
        }

    override suspend fun updateDeck(id: Long, request: DeckUpdateRequest): Response<DeckResponse> =
        synchronized(this) {
            val idx = decks.indexOfFirst { it.id == id }
            if (idx < 0) return@synchronized Response.error(404, "".toResponseBody(null))
            val updated = decks[idx].copy(
                title = request.title,
                categoryTag = request.categoryTag ?: decks[idx].categoryTag,
                visibility = request.visibility ?: decks[idx].visibility,
                updatedAt = nowFormatted()
            )
            decks[idx] = updated
            Response.success(updated)
        }

    override suspend fun deleteDeck(id: Long): Response<Unit> =
        synchronized(this) {
            decks.removeAll { it.id == id }
            val removedIds = cards.filter { it.deckId == id }.map { it.id }
            cards.removeAll { it.deckId == id }
            removedIds.forEach { progressMap.remove(it) }
            Response.success(Unit)
        }

    override suspend fun getAllCards(): Response<List<CardResponse>> =
        synchronized(this) { Response.success(cards.toList()) }

    override suspend fun getCardsByDeckId(deckId: Long): Response<List<CardResponse>> =
        synchronized(this) {
            Response.success(
                cards.filter { it.deckId == deckId }.sortedBy { it.orderIndex ?: Int.MAX_VALUE }
            )
        }

    override suspend fun createCard(request: CardCreateRequest): Response<CardResponse> =
        synchronized(this) {
            val created = CardResponse(
                id = nextCardId++,
                deckId = request.deckId,
                term = request.term,
                definition = request.definition,
                wordType = request.wordType,
                ipaPronunciation = request.ipaPronunciation,
                audioUrl = request.audioUrl,
                orderIndex = request.orderIndex,
                createdAt = nowFormatted()
            )
            cards.add(created)
            val deckIdx = decks.indexOfFirst { it.id == request.deckId }
            if (deckIdx >= 0) {
                val count = cards.count { it.deckId == request.deckId }
                decks[deckIdx] = decks[deckIdx].copy(totalCards = count, updatedAt = nowFormatted())
            }
            Response.success(created)
        }

    override suspend fun deleteCard(id: Long): Response<Unit> =
        synchronized(this) {
            val target = cards.find { it.id == id }
            cards.removeAll { it.id == id }
            progressMap.remove(id)
            if (target != null) {
                val deckIdx = decks.indexOfFirst { it.id == target.deckId }
                if (deckIdx >= 0) {
                    val count = cards.count { it.deckId == target.deckId }
                    decks[deckIdx] = decks[deckIdx].copy(totalCards = count, updatedAt = nowFormatted())
                }
            }
            Response.success(Unit)
        }

    override suspend fun getAllSessions(): Response<List<StudySessionResponse>> =
        synchronized(this) { Response.success(sessions.toList()) }

    override suspend fun getSessionsByUserId(userId: Long): Response<List<StudySessionResponse>> =
        synchronized(this) { Response.success(sessions.toList()) }

    override suspend fun createSession(request: StudySessionCreateRequest): Response<StudySessionResponse> =
        synchronized(this) {
            val now = request.studiedAt ?: nowFormatted()
            val deckTitle = request.deckId?.let { id -> decks.find { it.id == id }?.title } ?: "Ôn tập tổng hợp"
            val created = StudySessionResponse(
                id = nextSessionId++,
                userId = DEMO_USER_ID,
                deckId = request.deckId,
                deckTitle = deckTitle,
                studyMode = request.studyMode,
                totalCards = request.totalCards,
                correctCards = request.correctCards,
                durationSeconds = request.durationSeconds,
                studiedAt = now
            )
            sessions.add(0, created)

            if (request.deckId != null) {
                val deckIdx = decks.indexOfFirst { it.id == request.deckId }
                if (deckIdx >= 0) {
                    decks[deckIdx] = decks[deckIdx].copy(lastStudiedAt = now)
                }
            }
            val today = now.take(10)
            val currentStreak = demoUser.currentStreak ?: 0
            val newStreak = if (demoUser.lastStudyDate == today) currentStreak.coerceAtLeast(1) else currentStreak + 1
            demoUser = demoUser.copy(currentStreak = newStreak, lastStudyDate = today)

            Response.success(created)
        }
}
