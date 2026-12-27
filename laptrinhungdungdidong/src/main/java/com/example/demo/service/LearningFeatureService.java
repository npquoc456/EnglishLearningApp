package com.example.demo.service;

import com.example.demo.entity.LearningRecord;
import com.example.demo.repository.LearningRecordRepository;
import com.example.demo.repository.StudySessionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.util.*;

@Service
public class LearningFeatureService {
    private final LearningRecordRepository records;
    private final LearningAiService ai;
    private final ObjectMapper mapper;
    private final StudySessionRepository legacySessions;
    public LearningFeatureService(LearningRecordRepository records, LearningAiService ai, ObjectMapper mapper, StudySessionRepository legacySessions) {
        this.records = records; this.ai = ai; this.mapper = mapper; this.legacySessions = legacySessions;
    }

    @Transactional
    public ObjectNode evaluate(Long user, JsonNode body) {
        String prompt = text(body, "prompt", 400, false);
        String original = text(body, "userText", 1500, true);
        if (original.length() < 5) throw bad("Bài viết cần từ 5 đến 1500 ký tự.");
        ObjectNode result = ai.evaluate(prompt, original);
        result.put("prompt", prompt).put("userText", original);
        return save(user, "writing", eventId(body), result);
    }

    public ObjectNode writingHistory(Long user) {
        ObjectNode out = mapper.createObjectNode();
        ArrayNode items = out.putArray("items");
        history(user, "writing", 20).forEach(record -> items.add(read(record)));
        return out;
    }

    public ObjectNode enrich(JsonNode body) {
        return ai.enrich(text(body, "word", 255, true));
    }

    @Transactional
    public ObjectNode generateExercises(Long user, JsonNode body) {
        String mode = text(body, "mode", 20, true);
        String difficulty = text(body, "difficulty", 12, true);
        String topic = text(body, "topic", 200, false);
        int count = integer(body, "questionCount", 3, 10);
        LearningAiService.validateExerciseSettings(mode, difficulty, topic, count);
        if (topic.isEmpty()) topic = "Tiếng Anh tổng hợp";
        String event = eventId(body);
        Optional<LearningRecord> existing = records.findByUserIdAndKindAndEventId(user, "exercise", event);
        if (existing.isPresent()) return read(existing.get());
        ObjectNode generated = ai.generateExercises(mode, difficulty, topic, count);
        // Settings and account identity belong to the request/server, never to model output.
        generated.put("source", "ai").put("mode", mode).put("difficulty", difficulty)
                .put("topic", topic).put("questionCount", count);
        return save(user, "exercise", event, generated);
    }

    public ObjectNode exerciseHistory(Long user) {
        ObjectNode result = mapper.createObjectNode();
        ArrayNode items = result.putArray("items");
        history(user, "exercise", 20).forEach(record -> items.add(read(record)));
        return result;
    }

    @Transactional
    public ObjectNode attempt(Long user, JsonNode body) {
        String type = text(body, "exerciseType", 32, true);
        if (!Set.of("Quiz", "FillBlank", "Listening", "Writing", "Speaking",
                "quiz", "fill_blank", "listening", "writing", "speaking").contains(type))
            throw bad("Loại bài tập không hợp lệ.");
        int total = integer(body, "total", 1, 1000);
        int score = integer(body, "score", 0, total);
        int duration = body.has("durationSeconds") ? integer(body, "durationSeconds", 0, 86400) : 0;
        ObjectNode value = mapper.createObjectNode().put("exerciseType", type)
                .put("score", score).put("total", total).put("durationSeconds", duration);
        ObjectNode out = mapper.createObjectNode();
        out.set("attempt", save(user, "attempt", eventId(body), value));
        return out;
    }

    @Transactional
    public ObjectNode flashcardSession(Long user, JsonNode body) {
        JsonNode items = body.path("items");
        if (!items.isArray() || items.isEmpty() || items.size() > 100)
            throw bad("Một phiên học cần từ 1 đến 100 lượt ôn.");
        ObjectNode value = mapper.createObjectNode();
        ArrayNode clean = value.putArray("items");
        for (JsonNode item : items) {
            String word = text(item, "word", 255, true);
            if (!item.path("isCorrect").isBoolean()) throw bad("Kết quả ôn không hợp lệ.");
            int ms = integer(item, "responseTimeMs", 0, 300_000);
            clean.addObject().put("word", word).put("meaning", text(item, "meaning", 2000, false))
                    .put("isCorrect", item.get("isCorrect").asBoolean()).put("responseTimeMs", ms);
        }
        value.put("deckTitle", text(body, "deckTitle", 255, false));
        if (body.path("deckId").isIntegralNumber()) value.put("deckId", body.get("deckId").asLong());
        return save(user, "flashcard", eventId(body), value);
    }

    public ObjectNode analytics(Long user) {
        List<JsonNode> sessions = history(user, "flashcard", 20).stream().map(this::read).map(n -> (JsonNode)n).toList();
        return aggregate(sessions);
    }

    /** Shared with tests: statistics use only actual review decisions in the last 20 sessions. */
    public ObjectNode aggregate(List<JsonNode> input) {
        Map<String, Word> words = new LinkedHashMap<>();
        long ms = 0; int correct = 0; int total = 0;
        for (JsonNode session : input.stream().limit(20).toList()) {
            for (JsonNode item : session.path("items")) {
                String term = item.path("word").asText("").trim();
                if (term.isEmpty()) continue;
                Word word = words.computeIfAbsent(term.toLowerCase(Locale.ROOT), key -> new Word(term));
                long time = Math.max(0, item.path("responseTimeMs").asLong());
                boolean ok = item.path("isCorrect").asBoolean();
                word.attempts++; word.ms += time; if (!ok) word.wrong++;
                total++; ms += time; if (ok) correct++;
            }
        }
        ObjectNode out = mapper.createObjectNode().put("sessionsCount", Math.min(20, input.size()))
                .put("totalSessions", Math.min(20, input.size())).put("totalReviews", total)
                .put("overallAccuracy", total == 0 ? 0 : Math.round(correct * 1000.0 / total) / 10.0)
                .put("avgDecisionMs", total == 0 ? 0 : Math.round((double)ms / total));
        ArrayNode weak = out.putArray("mostMissedWords");
        words.values().stream().filter(w -> w.wrong > 0)
                .sorted(Comparator.comparingInt((Word w) -> w.wrong).reversed()).limit(10)
                .forEach(w -> weak.add(wordJson(w)));
        ArrayNode slow = out.putArray("slowestWords");
        words.values().stream().sorted(Comparator.comparingDouble((Word w) -> (double)w.ms / w.attempts).reversed())
                .limit(10).forEach(w -> slow.add(wordJson(w)));
        return out;
    }

    private ObjectNode wordJson(Word w) {
        return mapper.createObjectNode().put("word", w.word).put("wrongCount", w.wrong)
                .put("attempts", w.attempts).put("reviewCount", w.attempts)
                .put("avgResponseTimeMs", Math.round((double)w.ms / w.attempts));
    }
    private static class Word {
        final String word; int attempts; int wrong; long ms;
        Word(String word) { this.word = word; }
    }

    public ObjectNode streaks(Long user) {
        List<LocalDateTime> learningTimes = records.findLearningTimesByUserId(user);
        ObjectNode reminder = history(user, "reminder", 1).stream()
                .findFirst().map(this::read).orElseGet(() -> mapper.createObjectNode()
                        .put("enabled", false).put("hour", 20).put("minute", 30).put("timezone", "Asia/Ho_Chi_Minh"));
        ZoneId zone;
        try { zone = ZoneId.of(reminder.path("timezone").asText("Asia/Ho_Chi_Minh")); }
        catch (DateTimeException invalid) { zone = ZoneId.of("Asia/Ho_Chi_Minh"); }
        Map<LocalDate,Integer> days = new TreeMap<>();
        for (LocalDateTime learnedAt : learningTimes) {
            LocalDate date = learnedAt.atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDate();
            days.merge(date, 1, Integer::sum);
        }
        // Existing SRS history remains part of a learner's streak after this upgrade.
        for (var oldSession : legacySessions.findByUserIdOrderByStudiedAtDesc(user)) {
            if (oldSession.getStudiedAt() != null) {
                LocalDate date = oldSession.getStudiedAt().atZone(ZoneId.systemDefault()).withZoneSameInstant(zone).toLocalDate();
                days.putIfAbsent(date, 1);
            }
        }
        LocalDate today = LocalDate.now(zone), cursor = days.containsKey(today) ? today : today.minusDays(1);
        int current = 0;
        while (days.containsKey(cursor)) { current++; cursor = cursor.minusDays(1); }
        int longest = 0, run = 0; LocalDate previous = null;
        for (LocalDate date : days.keySet()) {
            run = previous != null && previous.plusDays(1).equals(date) ? run + 1 : 1;
            longest = Math.max(longest, run); previous = date;
        }
        ObjectNode out = mapper.createObjectNode().put("currentStreak", current).put("longestStreak", longest)
                .put("learnedToday", days.containsKey(today));
        out.set("reminder", reminder);
        ArrayNode last = out.putArray("last7Days");
        for (int offset = 6; offset >= 0; offset--) {
            LocalDate date = today.minusDays(offset);
            last.addObject().put("date", date.toString()).put("active", days.containsKey(date))
                    .put("activitiesCount", days.getOrDefault(date, 0));
        }
        return out;
    }

    @Transactional
    public ObjectNode reminder(Long user, JsonNode body) {
        if (!body.path("enabled").isBoolean()) throw bad("Trạng thái nhắc học không hợp lệ.");
        int hour = integer(body, "hour", 0, 23), minute = integer(body, "minute", 0, 59);
        String zone = text(body, "timezone", 64, true);
        try { ZoneId.of(zone); } catch (DateTimeException invalid) { throw bad("Múi giờ không hợp lệ."); }
        ObjectNode value = mapper.createObjectNode().put("enabled", body.get("enabled").asBoolean())
                .put("hour", hour).put("minute", minute).put("timezone", zone);
        return save(user, "reminder", UUID.randomUUID().toString(), value);
    }

    private List<LearningRecord> history(Long user, String kind, int count) {
        return records.findByUserIdAndKindOrderByCreatedAtDesc(user, kind, PageRequest.of(0, count));
    }
    private ObjectNode save(Long user, String kind, String event, ObjectNode body) {
        Optional<LearningRecord> existing = records.findByUserIdAndKindAndEventId(user, kind, event);
        if (existing.isPresent()) return read(existing.get());
        LearningRecord record = new LearningRecord();
        record.setId(UUID.randomUUID().toString()); record.setEventId(event); record.setKind(kind); record.setUserId(user);
        record.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        ObjectNode result = body.deepCopy().put("id", record.getId())
                .put("createdAt", record.getCreatedAt().atOffset(ZoneOffset.UTC).toString());
        record.setPayloadJson(result.toString()); records.saveAndFlush(record);
        return result;
    }
    private ObjectNode read(LearningRecord record) {
        try { return (ObjectNode)mapper.readTree(record.getPayloadJson()); }
        catch (Exception invalid) { throw new IllegalStateException("Invalid saved learning data", invalid); }
    }
    private String eventId(JsonNode body) {
        if (!body.has("eventId")) return UUID.randomUUID().toString();
        String value = body.path("eventId").asText("");
        if (!value.matches("[A-Za-z0-9_-]{1,80}")) throw bad("Mã kết quả không hợp lệ.");
        return value;
    }
    private static String text(JsonNode body, String field, int max, boolean required) {
        JsonNode node = body.path(field);
        if (!node.isMissingNode() && !node.isNull() && !node.isTextual()) throw bad("Dữ liệu " + field + " không hợp lệ.");
        String value = node.asText("").trim();
        if ((required && value.isEmpty()) || value.length() > max) throw bad("Độ dài " + field + " không hợp lệ.");
        return value;
    }
    private static int integer(JsonNode body, String field, int min, int max) {
        JsonNode value = body.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < min || value.asInt() > max)
            throw bad("Giá trị " + field + " không hợp lệ.");
        return value.asInt();
    }
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
