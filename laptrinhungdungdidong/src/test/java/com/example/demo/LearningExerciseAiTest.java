package com.example.demo;

import com.example.demo.service.LearningAiService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class LearningExerciseAiTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer provider;
    private String baseUrl;
    private final AtomicInteger responsesStatus = new AtomicInteger(200);
    private final AtomicInteger responsesCalls = new AtomicInteger();
    private final AtomicInteger chatCalls = new AtomicInteger();
    private final AtomicReference<String> providerResult = new AtomicReference<>();
    private final AtomicReference<String> sentAuthorization = new AtomicReference<>();
    private final AtomicReference<String> sentResponses = new AtomicReference<>();
    private final AtomicReference<String> sentChat = new AtomicReference<>();

    @BeforeEach void startProvider() throws IOException {
        provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/v1/responses", exchange -> {
            responsesCalls.incrementAndGet();
            sentAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            sentResponses.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            reply(exchange, responsesStatus.get(), mapper.createObjectNode().put("output_text", providerResult.get()).toString());
        });
        provider.createContext("/v1/chat/completions", exchange -> {
            chatCalls.incrementAndGet();
            sentChat.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            ObjectNode envelope = mapper.createObjectNode();
            envelope.putArray("choices").addObject().putObject("message").put("content", providerResult.get());
            reply(exchange, 200, envelope.toString());
        });
        provider.start();
        baseUrl = "http://127.0.0.1:" + provider.getAddress().getPort() + "/v1";
        providerResult.set(bank("quiz").toString());
    }

    @AfterEach void stopProvider() { provider.stop(0); }

    private LearningAiService service() { return new LearningAiService(mapper, baseUrl, "test-model", "test-provider-key"); }

    @Test void generationSendsChosenDifficultyAndCountAndKeepsCredentialsOnProviderRequest() throws Exception {
        ObjectNode upstream = bank("quiz").put("source", "sample").put("difficulty", "easy").put("questionCount", 99);
        providerResult.set(upstream.toString());
        JsonNode result = service().generateExercises("quiz", "hard", "  Work and travel  ", 3);
        assertEquals("ai", result.path("source").asText());
        assertEquals("hard", result.path("difficulty").asText());
        assertEquals("Work and travel", result.path("topic").asText());
        assertEquals(3, result.path("questions").size());
        assertEquals(3, result.path("questionCount").asInt());
        JsonNode payload = mapper.readTree(sentResponses.get());
        JsonNode settings = mapper.readTree(payload.path("input").asText());
        assertEquals("hard", settings.path("difficulty").asText());
        assertEquals(3, settings.path("questionCount").asInt());
        assertEquals("Work and travel", settings.path("topic").asText());
        assertEquals(6000, payload.path("max_output_tokens").asInt());
        assertTrue(payload.path("instructions").asText().contains("CEFR C1-C2"));
        assertTrue(payload.path("instructions").asText().contains("CEFR A1-A2"));
        assertEquals("Bearer test-provider-key", sentAuthorization.get());
        assertFalse(result.toString().contains("test-provider-key"));
        assertEquals(0, chatCalls.get());
    }

    @Test void unsupportedResponsesEndpointUsesChatWithSameExerciseRequest() throws Exception {
        for (int status : new int[]{404, 405}) {
            responsesStatus.set(status);
            assertEquals(3, service().generateExercises("quiz", "medium", "", 3).path("questions").size());
        }
        assertEquals(2, responsesCalls.get());
        assertEquals(2, chatCalls.get());
        JsonNode payload = mapper.readTree(sentChat.get());
        assertEquals(6000, payload.path("max_tokens").asInt());
        JsonNode settings = mapper.readTree(payload.path("messages").get(1).path("content").asText());
        assertEquals("medium", settings.path("difficulty").asText());
        assertEquals("Tiếng Anh tổng hợp", settings.path("topic").asText());
    }

    @Test void invalidSettingsAndMissingKeyNeverReachProvider() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service().generateExercises("essay", "easy", "", 3)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service().generateExercises("quiz", "expert", "", 3)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service().generateExercises("quiz", "easy", "", 11)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service().generateExercises("quiz", "easy", "x".repeat(201), 3)).getStatusCode());
        var noKey = new LearningAiService(mapper, baseUrl, "model", "");
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, assertThrows(ResponseStatusException.class,
                () -> noKey.generateExercises("quiz", "easy", "", 3)).getStatusCode());
        assertEquals(0, responsesCalls.get());
        assertEquals(0, chatCalls.get());
    }

    @Test void malformedOutputDoesNotBecomeSampleQuestionsAndDoesNotLeakProviderFailures() {
        providerResult.set("private malformed output containing test-provider-key");
        ResponseStatusException invalid = assertThrows(ResponseStatusException.class,
                () -> service().generateExercises("quiz", "easy", "", 3));
        assertEquals(HttpStatus.BAD_GATEWAY, invalid.getStatusCode());
        assertFalse(invalid.getReason().contains("test-provider-key"));
        responsesStatus.set(401);
        assertEquals(HttpStatus.BAD_GATEWAY, assertThrows(ResponseStatusException.class,
                () -> service().generateExercises("quiz", "easy", "", 3)).getStatusCode());
        assertEquals(0, chatCalls.get());
    }

    @Test void parserRequiresExactCountOneCorrectChoiceExplanationsAndUniquePrompts() {
        List<Consumer<ObjectNode>> invalidBanks = List.of(
                b -> ((ArrayNode) b.path("questions")).remove(0),
                b -> ((ObjectNode) b.path("questions").get(0)).remove("answer"),
                b -> ((ObjectNode) b.path("questions").get(0)).put("answer", "Not an option"),
                b -> ((ArrayNode) b.path("questions").get(0).path("choices")).add("extra"),
                b -> ((ArrayNode) b.path("questions").get(0).path("choices")).set(1, mapper.getNodeFactory().textNode("  APPLE  ")),
                b -> ((ObjectNode) b.path("questions").get(0)).put("explanationVi", ""),
                b -> ((ObjectNode) b.path("questions").get(0)).put("prompt", "x".repeat(601)),
                b -> ((ObjectNode) b.path("questions").get(1)).put("prompt", "  CHOOSE THE WORD NUMBER 1. ")
        );
        for (Consumer<ObjectNode> mutate : invalidBanks) {
            ObjectNode invalid = bank("quiz"); mutate.accept(invalid);
            assertProviderFailure(invalid.toString(), "quiz");
        }
        String valid = bank("quiz").toString();
        assertProviderFailure(valid + " unexpected trailing text", "quiz");
        assertProviderFailure("[" + valid + "]", "quiz");
        assertProviderFailure(" ".repeat(100_001), "quiz");
    }

    @Test void parserAcceptsFencedOutputAndCanonicalizesAnswerToExactOption() {
        ObjectNode upstream = bank("quiz");
        ((ObjectNode) upstream.path("questions").get(0)).put("answer", "  ApPlE ");
        JsonNode clean = parse("```json\n" + upstream + "\n```", "quiz");
        assertEquals("apple", clean.path("questions").get(0).path("answer").asText());
        assertEquals("", clean.path("questions").get(0).path("spokenText").asText());
    }

    @Test void fillBlankRequiresOneBlankAndWritingRejectsOpenEssayAnswers() {
        assertEquals(3, parse(bank("fill_blank").toString(), "fill_blank").path("questions").size());
        ObjectNode noGap = bank("fill_blank");
        ((ObjectNode) noGap.path("questions").get(0)).put("prompt", "There is no blank here.");
        assertProviderFailure(noGap.toString(), "fill_blank");
        ((ObjectNode) noGap.path("questions").get(0)).put("prompt", "There ___ ___ two blanks.");
        assertProviderFailure(noGap.toString(), "fill_blank");
        assertEquals(3, parse(bank("writing").toString(), "writing").path("questions").size());
        ObjectNode writing = bank("writing");
        ((ObjectNode) writing.path("questions").get(0)).put("answer", "x".repeat(81));
        assertProviderFailure(writing.toString(), "writing");
        writing = bank("writing");
        ((ArrayNode) writing.path("questions").get(0).path("choices")).add("visible answer");
        assertProviderFailure(writing.toString(), "writing");
    }

    @Test void listeningHidesAnswerCueAndRequiresDistinctMatchingAudio() {
        ObjectNode upstream = bank("listening");
        ((ObjectNode) upstream.path("questions").get(0)).put("prompt", "The correct answer is apple.");
        JsonNode clean = parse(upstream.toString(), "listening");
        assertEquals("Nghe và chọn đáp án đúng.", clean.path("questions").get(0).path("prompt").asText());
        assertEquals("apple", clean.path("questions").get(0).path("spokenText").asText());
        ObjectNode mismatch = bank("listening");
        ((ObjectNode) mismatch.path("questions").get(0)).put("spokenText", "different word");
        assertProviderFailure(mismatch.toString(), "listening");
        ObjectNode duplicate = bank("listening");
        ObjectNode first = ((ObjectNode) duplicate.path("questions").get(0)).deepCopy();
        ((ArrayNode) duplicate.path("questions")).set(1, first);
        assertProviderFailure(duplicate.toString(), "listening");
    }

    @Test void speakingUsesSameSentenceForDisplayPlaybackAndScoring() {
        ObjectNode upstream = bank("speaking");
        ((ObjectNode) upstream.path("questions").get(0)).put("prompt", "Read the following sentence.");
        JsonNode clean = parse(upstream.toString(), "speaking").path("questions").get(0);
        assertEquals(clean.path("answer"), clean.path("prompt"));
        assertEquals(clean.path("answer"), clean.path("spokenText"));
        ObjectNode mismatch = bank("speaking");
        ((ObjectNode) mismatch.path("questions").get(0)).put("spokenText", "Another sentence.");
        assertProviderFailure(mismatch.toString(), "speaking");
    }

    private ObjectNode parse(String raw, String mode) { return service().parseExercises(raw, mode, "easy", "Topic", 3); }
    private void assertProviderFailure(String raw, String mode) {
        assertEquals(HttpStatus.BAD_GATEWAY, assertThrows(ResponseStatusException.class, () -> parse(raw, mode)).getStatusCode());
    }

    private ObjectNode bank(String mode) {
        ObjectNode result = mapper.createObjectNode().put("title", "Bài luyện tập mới");
        ArrayNode questions = result.putArray("questions");
        List<String> words = List.of("apple", "umbrella", "photograph");
        List<String> sentences = List.of("I study English every morning.", "She travels by train.", "We live near the city.");
        for (int i = 0; i < 3; i++) {
            String answer = "speaking".equals(mode) ? sentences.get(i) : words.get(i);
            String prompt = switch (mode) {
                case "fill_blank" -> "Choose the word ___ in sentence " + (i + 1) + ".";
                case "listening" -> "Nghe và chọn từ đúng.";
                case "writing" -> "Viết từ tiếng Anh theo gợi ý số " + (i + 1) + ".";
                case "speaking" -> answer;
                default -> "Choose the word number " + (i + 1) + ".";
            };
            ObjectNode q = questions.addObject().put("prompt", prompt).put("answer", answer)
                    .put("hint", "Gợi ý bằng tiếng Việt.").put("explanationVi", "Đáp án phù hợp với ngữ cảnh của câu.")
                    .put("spokenText", audioMode(mode) ? answer : "");
            ArrayNode choices = q.putArray("choices");
            if (List.of("quiz", "fill_blank", "listening").contains(mode)) {
                choices.add(answer).add("garden").add("train").add("coffee");
            }
        }
        return result;
    }

    private boolean audioMode(String mode) { return "listening".equals(mode) || "speaking".equals(mode); }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) { output.write(bytes); }
    }
}
