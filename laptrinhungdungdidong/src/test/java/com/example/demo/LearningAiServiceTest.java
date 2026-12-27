package com.example.demo;

import com.example.demo.service.LearningAiService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class LearningAiServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;
    private String baseUrl;
    private final AtomicInteger responsesCalls = new AtomicInteger();
    private final AtomicInteger chatCalls = new AtomicInteger();
    private final AtomicInteger responsesStatus = new AtomicInteger(200);
    private final AtomicReference<String> responsesBody = new AtomicReference<>();
    private final AtomicReference<String> chatBody = new AtomicReference<>();
    private final AtomicReference<String> sentAuthorization = new AtomicReference<>();
    private final AtomicReference<String> sentResponsesPayload = new AtomicReference<>();
    private final AtomicReference<String> sentChatPayload = new AtomicReference<>();

    @BeforeEach
    void startProvider() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/responses", exchange -> {
            responsesCalls.incrementAndGet();
            sentAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            sentResponsesPayload.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            reply(exchange, responsesStatus.get(), responsesBody.get());
        });
        server.createContext("/v1/chat/completions", exchange -> {
            chatCalls.incrementAndGet();
            sentChatPayload.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            reply(exchange, 200, chatBody.get());
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/";
        responsesBody.set("{\"output_text\":\"{\\\"score\\\":80,\\\"correctedText\\\":\\\"I study English.\\\"}\"}");
        chatBody.set("{\"choices\":[{\"message\":{\"content\":\"{\\\"score\\\":90,\\\"correctedText\\\":\\\"I study English.\\\"}\"}}]}");
    }

    @AfterEach
    void stopProvider() {
        server.stop(0);
    }

    private LearningAiService service() {
        return new LearningAiService(mapper, baseUrl, "test-model", "test-provider-key");
    }

    @Test
    void fencedEvaluationClampsScoreAndNormalizesSourceErrorAliases() {
        String raw = """
                ```json
                {"score":120.5,"correctedText":"He went to school yesterday.",
                 "grammarErrors":[{"word":"go","fix":"went","reason":"Dùng thì quá khứ với yesterday."}, "Cần viết hoa đầu câu."],
                 "spellingErrors":[{"mistake":"yestrday","suggested":"yesterday","explanationVi":"Thiếu chữ e."}],
                 "overallFeedbackVi":"Hãy chú ý thì quá khứ."}
                ```
                """;
        JsonNode result = service().parseEvaluation(raw, "He go to school yestrday.");
        assertEquals(100, result.path("score").asInt());
        assertEquals("went", result.path("grammarDetails").get(0).path("correction").asText());
        assertEquals("Cần viết hoa đầu câu.", result.path("grammarDetails").get(1).path("explanationVi").asText());
        assertEquals("\"yestrday\" → \"yesterday\": Thiếu chữ e.", result.path("spellingErrors").get(0).asText());
        assertEquals("Hãy chú ý thì quá khứ.", result.path("overallFeedbackVi").asText());
    }

    @Test
    void parserPreservesCorrectedFallbackAndPrefersStructuredDetails() {
        JsonNode result = service().parseEvaluation("""
                {"score":-3,"correctedText":" ","grammarDetails":[{"original":"is","correction":"are","explanationVi":"Chủ ngữ số nhiều."}],
                 "grammarErrors":["legacy"],"spellingErrors":null}
                """, "They is happy.");
        assertEquals(0, result.path("score").asInt());
        assertEquals("They is happy.", result.path("correctedText").asText());
        assertEquals("is", result.path("grammarDetails").get(0).path("original").asText());
        assertTrue(result.path("spellingDetails").isArray());
        assertEquals(0, result.path("spellingDetails").size());
        assertEquals("AI đã kiểm tra bài viết của bạn.", result.path("overallFeedbackVi").asText());
        assertEquals(0, service().parseEvaluation("{\"score\":\"NaN\"}", "text").path("score").asInt());
    }

    @Test
    void enrichmentKeepsOptionalFieldsHonestAndAcceptsSynonymArray() {
        JsonNode result = service().parseEnrichment("Here is the result: {\"meaning\":\"kiên cường\",\"synonyms\":[\"strong\",\"robust\"]}", "resilient");
        assertEquals("resilient", result.path("word").asText());
        assertEquals("kiên cường", result.path("meaning").asText());
        assertEquals("strong, robust", result.path("synonyms").asText());
        assertEquals("", result.path("ipa").asText());
        assertEquals("", result.path("example").asText());
        assertEquals(HttpStatus.BAD_GATEWAY, assertThrows(ResponseStatusException.class,
                () -> service().parseEnrichment("{\"type\":\"noun\"}", "word")).getStatusCode());
    }

    @Test
    void responsesEnvelopeEnrichmentUsesServerKeyAndVietnamesePrompt() throws Exception {
        String result = "{\"type\":\"Noun\",\"meaning\":\"quả táo\",\"example\":\"I ate an apple.\",\"ipa\":\"/ˈæp.əl/\",\"synonyms\":\"\"}";
        var envelope = mapper.createObjectNode();
        var item = mapper.createObjectNode();
        item.putArray("content").addObject().put("type", "output_text").put("text", result);
        envelope.putArray("output").add(item);
        responsesBody.set(envelope.toString());
        JsonNode enriched = service().enrich(" apple ");
        assertEquals("quả táo", enriched.path("meaning").asText());
        assertEquals("/ˈæp.əl/", enriched.path("ipa").asText());
        assertEquals("Bearer test-provider-key", sentAuthorization.get());
        JsonNode payload = mapper.readTree(sentResponsesPayload.get());
        assertEquals("test-model", payload.path("model").asText());
        assertEquals("Từ vựng: apple", payload.path("input").asText());
        assertTrue(payload.path("instructions").asText().contains("tiếng Việt"));
        assertEquals(0, chatCalls.get());
    }

    @Test
    void fallsBackToChatOnlyForUnsupportedResponsesEndpoints() throws Exception {
        for (int unsupportedStatus : new int[]{404, 405}) {
            responsesStatus.set(unsupportedStatus);
            JsonNode result = service().evaluate("Daily habits", "I study English.");
            assertEquals(90, result.path("score").asInt());
        }
        assertEquals(2, responsesCalls.get());
        assertEquals(2, chatCalls.get());
        JsonNode responses = mapper.readTree(sentResponsesPayload.get());
        assertEquals(1200, responses.path("max_output_tokens").asInt());
        JsonNode chat = mapper.readTree(sentChatPayload.get());
        assertEquals("test-model", chat.path("model").asText());
        assertEquals(1200, chat.path("max_tokens").asInt());
        assertTrue(chat.path("messages").get(0).path("content").asText().contains("tiếng Việt"));
        assertTrue(chat.path("messages").get(1).path("content").asText().contains("I study English."));
    }

    @Test
    void providerAuthErrorsAreSanitizedAndDoNotFallBack() {
        responsesStatus.set(401);
        responsesBody.set("private provider response containing test-provider-key");
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service().evaluate("", "I study English."));
        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertFalse(error.getMessage().contains("test-provider-key"));
        assertFalse(error.getMessage().contains("private provider response"));
        assertEquals(0, chatCalls.get());
    }

    @Test
    void missingKeyIsUnavailableWithoutMakingProviderRequest() {
        LearningAiService missingKey = new LearningAiService(mapper, baseUrl, "model", "");
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> missingKey.evaluate("", "I study English."));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatusCode());
        assertTrue(error.getReason().contains("chưa cấu hình"));
        assertEquals(0, responsesCalls.get());
    }

    @Test
    void malformedAndEmptyProviderResultsFailSafely() {
        responsesBody.set("not-json with test-provider-key");
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service().evaluate("", "I study English."));
        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertFalse(error.getMessage().contains("test-provider-key"));
        responsesBody.set("{\"output\":[]}");
        assertEquals(HttpStatus.BAD_GATEWAY, assertThrows(ResponseStatusException.class,
                () -> service().enrich("word")).getStatusCode());
        assertEquals(HttpStatus.BAD_GATEWAY, assertThrows(ResponseStatusException.class,
                () -> service().parseEvaluation("[{\"score\":90}]", "text")).getStatusCode());
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
