package com.example.demo;

import com.example.demo.controller.LearningController;
import com.example.demo.entity.LearningRecord;
import com.example.demo.entity.studySessions;
import com.example.demo.repository.LearningRecordRepository;
import com.example.demo.repository.StudySessionRepository;
import com.example.demo.service.LearningAiService;
import com.example.demo.service.LearningFeatureService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LearningFeatureServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private LearningRecordRepository records;
    private LearningAiService ai;
    private StudySessionRepository legacySessions;
    private LearningFeatureService service;
    @BeforeEach void setup() {
        records = mock(LearningRecordRepository.class); ai = mock(LearningAiService.class);
        legacySessions = mock(StudySessionRepository.class);
        service = new LearningFeatureService(records, ai, mapper, legacySessions);
        when(records.findByUserIdAndKindAndEventId(anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
    }
    private JsonNode json(String value) throws Exception { return mapper.readTree(value); }

    @Test void attemptRejectsInvalidScoreAndUnknownTypeBeforePersistence() throws Exception {
        assertThrows(ResponseStatusException.class, () -> service.attempt(7L,
                json("{\"exerciseType\":\"Quiz\",\"score\":6,\"total\":5}")));
        assertThrows(ResponseStatusException.class, () -> service.attempt(7L,
                json("{\"exerciseType\":\"unknown\",\"score\":1,\"total\":5}")));
        verify(records, never()).saveAndFlush(any());
    }
    @Test void retriesReturnExistingResultWithinAuthenticatedUserScope() throws Exception {
        LearningRecord saved = new LearningRecord(); saved.setPayloadJson("{\"id\":\"saved\",\"score\":3}");
        when(records.findByUserIdAndKindAndEventId(7L,"attempt","same-event")).thenReturn(Optional.of(saved));
        JsonNode result = service.attempt(7L, json("{\"eventId\":\"same-event\",\"userId\":9,\"exerciseType\":\"Quiz\",\"score\":3,\"total\":5}"));
        assertEquals("saved", result.path("attempt").path("id").asText());
        verify(records).findByUserIdAndKindAndEventId(7L,"attempt","same-event");
        verify(records, never()).saveAndFlush(any());
    }
    @Test void flashcardSessionValidatesEveryReviewAndUsesServerTime() throws Exception {
        var captured = org.mockito.ArgumentCaptor.forClass(LearningRecord.class);
        service.flashcardSession(7L, json("{\"eventId\":\"review-1\",\"createdAt\":1,\"items\":[{\"word\":\"apple\",\"isCorrect\":false,\"responseTimeMs\":750}]}"));
        verify(records).saveAndFlush(captured.capture());
        assertEquals(7L,captured.getValue().getUserId());
        assertEquals("flashcard",captured.getValue().getKind());
        assertTrue(captured.getValue().getCreatedAt().isAfter(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1)));
        assertThrows(ResponseStatusException.class, () -> service.flashcardSession(7L,
                json("{\"items\":[{\"word\":\"a\",\"isCorrect\":\"false\",\"responseTimeMs\":750}]}")));
    }
    @Test void analyticsUsesLastTwentyAndCountsActualWeakAndSlowWords() throws Exception {
        JsonNode session=json("{\"items\":[{\"word\":\"Apple\",\"isCorrect\":true,\"responseTimeMs\":500},{\"word\":\"apple\",\"isCorrect\":false,\"responseTimeMs\":1500},{\"word\":\"pear\",\"isCorrect\":true,\"responseTimeMs\":3000}]}");
        List<JsonNode> sessions=new ArrayList<>(); for(int i=0;i<21;i++)sessions.add(session);
        JsonNode result=service.aggregate(sessions);
        assertEquals(20,result.path("sessionsCount").asInt());
        assertEquals(60,result.path("totalReviews").asInt());
        assertEquals(66.7,result.path("overallAccuracy").asDouble());
        assertEquals(20,result.path("mostMissedWords").get(0).path("wrongCount").asInt());
        assertEquals("pear",result.path("slowestWords").get(0).path("word").asText());
        assertEquals(1667,result.path("avgDecisionMs").asInt());
    }
    @Test void writingHistoryCannotReadAnotherUsersRecords() {
        when(records.findByUserIdAndKindOrderByCreatedAtDesc(eq(7L),eq("writing"),any(Pageable.class))).thenReturn(List.of());
        assertEquals(0,service.writingHistory(7L).path("items").size());
        verify(records).findByUserIdAndKindOrderByCreatedAtDesc(eq(7L),eq("writing"),any(Pageable.class));
    }
    @Test void noLearningDaysHasZeroStreakAndReminderDoesNotCreateActivity() {
        LearningRecord reminder=new LearningRecord();reminder.setKind("reminder");
        reminder.setPayloadJson("{\"enabled\":true,\"hour\":20,\"minute\":30,\"timezone\":\"Asia/Ho_Chi_Minh\"}");
        when(records.findLearningTimesByUserId(7L)).thenReturn(List.of());
        when(records.findByUserIdAndKindOrderByCreatedAtDesc(eq(7L),eq("reminder"),any(Pageable.class)))
                .thenReturn(List.of(reminder));
        JsonNode result=service.streaks(7L);
        assertEquals(0,result.path("currentStreak").asInt());
        assertFalse(result.path("learnedToday").asBoolean());
        assertEquals(7,result.path("last7Days").size());
        assertTrue(result.path("reminder").path("enabled").asBoolean());
    }
    @Test void reminderSurvivesMoreThanFiveHundredNewerLearningEvents() {
        LearningRecord reminder = new LearningRecord(); reminder.setKind("reminder");
        reminder.setPayloadJson("{\"enabled\":true,\"hour\":7,\"minute\":15,\"timezone\":\"Asia/Ho_Chi_Minh\"}");
        List<LocalDateTime> newer = new ArrayList<>();
        for (int i = 0; i < 501; i++) {
            newer.add(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(i));
        }
        when(records.findLearningTimesByUserId(7L)).thenReturn(newer);
        when(records.findByUserIdAndKindOrderByCreatedAtDesc(eq(7L), eq("reminder"), any(Pageable.class)))
                .thenReturn(List.of(reminder));
        JsonNode result = service.streaks(7L);
        assertTrue(result.path("reminder").path("enabled").asBoolean());
        assertEquals(7, result.path("reminder").path("hour").asInt());
        assertEquals(15, result.path("reminder").path("minute").asInt());
        var page = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(records).findByUserIdAndKindOrderByCreatedAtDesc(eq(7L), eq("reminder"), page.capture());
        assertEquals(1, page.getValue().getPageSize());
    }
    @Test void streakIncludesOlderLearningDaysAfterMoreThanFiveHundredRecentEvents() {
        ZoneId learnerZone = ZoneId.of("Asia/Ho_Chi_Minh");
        LocalDate today = LocalDate.now(learnerZone);
        List<LocalDateTime> learningTimes = new ArrayList<>();
        LocalDateTime todayAtNoonUtc = today.atTime(12, 0).atZone(learnerZone)
                .withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        for (int i = 0; i < 501; i++) learningTimes.add(todayAtNoonUtc.plusSeconds(i));
        for (int offset = 1; offset <= 8; offset++) {
            learningTimes.add(todayAtNoonUtc.minusDays(offset));
        }
        when(records.findLearningTimesByUserId(7L)).thenReturn(learningTimes);
        JsonNode result = service.streaks(7L);
        assertEquals(9, result.path("currentStreak").asInt());
        assertEquals(9, result.path("longestStreak").asInt());
        assertTrue(result.path("learnedToday").asBoolean());
        assertEquals(501, result.path("last7Days").get(6).path("activitiesCount").asInt());
        for (int day = 0; day < 6; day++) {
            assertEquals(1, result.path("last7Days").get(day).path("activitiesCount").asInt());
        }
        verify(records).findLearningTimesByUserId(7L);
    }
    @Test void existingSrsSessionsPreserveStreakAcrossFeatureUpgrade() {
        ZoneId learnerZone = ZoneId.of("Asia/Ho_Chi_Minh");
        LocalDate today = LocalDate.now(learnerZone);
        List<studySessions> existing = new ArrayList<>();
        for (int offset : new int[]{0, 1, 2, 4}) {
            studySessions session = new studySessions();
            session.setStudiedAt(today.minusDays(offset).atTime(12, 0).atZone(learnerZone)
                    .withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime());
            existing.add(session);
        }
        when(records.findLearningTimesByUserId(7L)).thenReturn(List.of());
        when(legacySessions.findByUserIdOrderByStudiedAtDesc(7L)).thenReturn(existing);
        JsonNode result = service.streaks(7L);
        assertEquals(3, result.path("currentStreak").asInt());
        assertEquals(3, result.path("longestStreak").asInt());
        assertTrue(result.path("learnedToday").asBoolean());
        assertEquals(1, result.path("last7Days").get(6).path("activitiesCount").asInt());
        verify(legacySessions).findByUserIdOrderByStudiedAtDesc(7L);
    }
    @Test void controllerRejectsMissingOrInvalidSubjectBeforeAnyServiceCall() {
        var features=mock(LearningFeatureService.class);var controller=new LearningController(features);
        assertEquals(HttpStatus.FORBIDDEN,assertThrows(ResponseStatusException.class,()->controller.history(null)).getStatusCode());
        Jwt invalid=Jwt.withTokenValue("test").header("alg","test").subject("not-user-id").build();
        assertThrows(ResponseStatusException.class,()->controller.history(invalid));
        Jwt user=Jwt.withTokenValue("test").header("alg","test").subject("7").build();
        controller.history(user);verify(features).writingHistory(7L);verifyNoMoreInteractions(features);
    }
    @Test void reminderRejectsInvalidClockOrTimezone() throws Exception {
        assertThrows(ResponseStatusException.class,()->service.reminder(7L,json("{\"enabled\":true,\"hour\":24,\"minute\":0,\"timezone\":\"UTC\"}")));
        assertThrows(ResponseStatusException.class,()->service.reminder(7L,json("{\"enabled\":true,\"hour\":20,\"minute\":0,\"timezone\":\"invalid\"}")));
        verify(records,never()).saveAndFlush(any());
    }
}
