package com.example.demo;

import com.example.demo.controller.LearningController;
import com.example.demo.entity.LearningRecord;
import com.example.demo.repository.LearningRecordRepository;
import com.example.demo.repository.StudySessionRepository;
import com.example.demo.service.LearningAiService;
import com.example.demo.service.LearningFeatureService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LearningExerciseServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private LearningRecordRepository records;
    private LearningAiService ai;
    private StudySessionRepository srs;
    private LearningFeatureService service;

    @BeforeEach void prepareService() {
        records = mock(LearningRecordRepository.class);
        ai = mock(LearningAiService.class);
        srs = mock(StudySessionRepository.class);
        service = new LearningFeatureService(records, ai, mapper, srs);
    }

    @Test void invalidSettingsFailBeforeProviderOrPersistence() throws Exception {
        List<String> invalidRequests = List.of(
                "{}",
                "{\"mode\":\"essay\",\"difficulty\":\"easy\",\"questionCount\":3}",
                "{\"mode\":\"quiz\",\"difficulty\":\"expert\",\"questionCount\":3}",
                "{\"mode\":\"quiz\",\"difficulty\":\"easy\",\"questionCount\":2}",
                "{\"mode\":\"quiz\",\"difficulty\":\"easy\",\"questionCount\":11}",
                "{\"mode\":\"quiz\",\"difficulty\":\"easy\",\"questionCount\":3.5}",
                "{\"mode\":\"quiz\",\"difficulty\":\"easy\",\"questionCount\":\"3\"}",
                "{\"mode\":\"quiz\",\"difficulty\":\"easy\",\"questionCount\":true}",
                "{\"mode\":\"quiz\",\"difficulty\":\"easy\",\"questionCount\":3,\"topic\":[]}",
                "{\"mode\":\"quiz\",\"difficulty\":\"easy\",\"questionCount\":3,\"eventId\":\"invalid.event\"}"
        );
        for (String raw : invalidRequests) {
            JsonNode body = mapper.readTree(raw);
            assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                    () -> service.generateExercises(7L, body)).getStatusCode());
        }
        ObjectNode longTopic = request().put("topic", "x".repeat(201));
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.generateExercises(7L, longTopic)).getStatusCode());
        verifyNoInteractions(ai, records, srs);
    }

    @Test void generatedSetUsesAuthenticatedOwnerServerTimeAndChosenMetadata() throws Exception {
        ObjectNode modelOutput = generated().put("source", "sample").put("mode", "speaking")
                .put("difficulty", "easy").put("questionCount", 99);
        when(ai.generateExercises("quiz", "hard", "Travel", 3)).thenReturn(modelOutput);
        ObjectNode body = request().put("difficulty", "hard").put("topic", "  Travel  ")
                .put("userId", 999).put("createdAt", 1).put("source", "sample");
        JsonNode result = service.generateExercises(7L, body);
        assertEquals("ai", result.path("source").asText());
        assertEquals("quiz", result.path("mode").asText());
        assertEquals("hard", result.path("difficulty").asText());
        assertEquals("Travel", result.path("topic").asText());
        assertEquals(3, result.path("questionCount").asInt());
        assertNotNull(UUID.fromString(result.path("id").asText()));
        var saved = ArgumentCaptor.forClass(LearningRecord.class);
        verify(records).saveAndFlush(saved.capture());
        assertEquals(7L, saved.getValue().getUserId());
        assertEquals("exercise", saved.getValue().getKind());
        assertTrue(saved.getValue().getCreatedAt().isAfter(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1)));
        assertEquals(result, mapper.readTree(saved.getValue().getPayloadJson()));
        verify(ai).generateExercises("quiz", "hard", "Travel", 3);
        verifyNoInteractions(srs);
        // Merely requesting questions creates no attempt, flashcard session, or learning-day event.
        verify(records, never()).findLearningTimesByUserId(anyLong());
    }

    @Test void blankTopicGetsDefaultAndRetryDoesNotChargeProviderAgain() {
        when(ai.generateExercises("quiz", "easy", "Tiếng Anh tổng hợp", 3)).thenReturn(generated());
        JsonNode result = service.generateExercises(7L, request().put("topic", " "));
        assertEquals("Tiếng Anh tổng hợp", result.path("topic").asText());
        LearningRecord existing = new LearningRecord();
        existing.setPayloadJson(result.toString());
        when(records.findByUserIdAndKindAndEventId(7L, "exercise", "same-request")).thenReturn(Optional.of(existing));
        clearInvocations(ai, records);
        JsonNode retried = service.generateExercises(7L, request().put("eventId", "same-request").put("userId", 99));
        assertEquals(result, retried);
        verifyNoInteractions(ai);
        verify(records, never()).saveAndFlush(any());
        verify(records).findByUserIdAndKindAndEventId(7L, "exercise", "same-request");
    }

    @Test void historySelectsOnlyCurrentUsersLatestTwentyExerciseSets() {
        LearningRecord first = new LearningRecord(); first.setPayloadJson("{\"id\":\"first\",\"questions\":[{\"answer\":\"apple\"}]}");
        LearningRecord second = new LearningRecord(); second.setPayloadJson("{\"id\":\"second\",\"questions\":[]}");
        when(records.findByUserIdAndKindOrderByCreatedAtDesc(eq(7L), eq("exercise"), any(Pageable.class)))
                .thenReturn(List.of(first, second));
        JsonNode result = service.exerciseHistory(7L);
        assertEquals(2, result.path("items").size());
        assertEquals("first", result.path("items").get(0).path("id").asText());
        assertEquals("apple", result.path("items").get(0).path("questions").get(0).path("answer").asText());
        var page = ArgumentCaptor.forClass(Pageable.class);
        verify(records).findByUserIdAndKindOrderByCreatedAtDesc(eq(7L), eq("exercise"), page.capture());
        assertEquals(0, page.getValue().getPageNumber());
        assertEquals(20, page.getValue().getPageSize());
        verifyNoMoreInteractions(records);
        verifyNoInteractions(ai, srs);
    }

    @Test void providerFailureSavesNothingAndKeepsServiceUnavailableStatus() {
        when(ai.generateExercises(anyString(), anyString(), anyString(), anyInt()))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "AI unavailable"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertThrows(ResponseStatusException.class,
                () -> service.generateExercises(7L, request())).getStatusCode());
        verify(records, never()).saveAndFlush(any());
        verifyNoInteractions(srs);
    }

    @Test void bothControllerEndpointsRejectInvalidPrincipalsAndIgnoreBodyOwner() {
        LearningFeatureService features = mock(LearningFeatureService.class);
        LearningController controller = new LearningController(features);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> controller.generateExercises(null, request())).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> controller.exerciseHistory(null)).getStatusCode());
        for (String invalidId : List.of("invalid", "0", "-1")) {
            Jwt invalid = jwt(invalidId);
            assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                    () -> controller.generateExercises(invalid, request())).getStatusCode());
            assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                    () -> controller.exerciseHistory(invalid)).getStatusCode());
        }
        verifyNoInteractions(features);
        ObjectNode body = request().put("userId", 99);
        controller.generateExercises(jwt("7"), body);
        controller.exerciseHistory(jwt("7"));
        verify(features).generateExercises(7L, body);
        verify(features).exerciseHistory(7L);
        verifyNoMoreInteractions(features);
    }

    private Jwt jwt(String subject) { return Jwt.withTokenValue("test").header("alg", "test").subject(subject).build(); }
    private ObjectNode request() { return mapper.createObjectNode().put("mode", "quiz").put("difficulty", "easy").put("questionCount", 3); }
    private ObjectNode generated() {
        ObjectNode result = mapper.createObjectNode().put("title", "Bài tập AI");
        result.putArray("questions").addObject().put("prompt", "Choose a word.").put("answer", "apple");
        return result;
    }
}
