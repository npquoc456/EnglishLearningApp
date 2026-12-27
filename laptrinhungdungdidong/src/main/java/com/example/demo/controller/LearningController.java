package com.example.demo.controller;

import com.example.demo.service.LearningFeatureService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/learning")
public class LearningController {
    private final LearningFeatureService learning;
    public LearningController(LearningFeatureService learning) { this.learning = learning; }
    private Long user(Jwt jwt) {
        try {
            long id = Long.parseLong(jwt.getSubject());
            if (id > 0) return id;
        } catch (RuntimeException invalid) { /* Invalid or absent principal cannot select another user's records. */ }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cần đăng nhập tài khoản hợp lệ.");
    }
    @PostMapping("/writing/evaluate")
    public ObjectNode evaluate(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) { return learning.evaluate(user(jwt), body); }
    @GetMapping("/writing/history")
    public ObjectNode history(@AuthenticationPrincipal Jwt jwt) { return learning.writingHistory(user(jwt)); }
    @PostMapping("/flashcards/enrich")
    public ObjectNode enrich(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) { user(jwt); return learning.enrich(body); }
    @PostMapping("/exercises/generate")
    public ObjectNode generateExercises(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) { return learning.generateExercises(user(jwt), body); }
    @GetMapping("/exercises/history")
    public ObjectNode exerciseHistory(@AuthenticationPrincipal Jwt jwt) { return learning.exerciseHistory(user(jwt)); }
    @PostMapping("/attempts")
    public ObjectNode attempt(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) { return learning.attempt(user(jwt), body); }
    @PostMapping("/analytics/flashcard-sessions")
    public ObjectNode session(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) { return learning.flashcardSession(user(jwt), body); }
    @GetMapping("/analytics/flashcard-summary")
    public ObjectNode analytics(@AuthenticationPrincipal Jwt jwt) { return learning.analytics(user(jwt)); }
    @GetMapping("/streaks")
    public ObjectNode streaks(@AuthenticationPrincipal Jwt jwt) { return learning.streaks(user(jwt)); }
    @PutMapping("/streaks/reminder")
    public ObjectNode reminder(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) { return learning.reminder(user(jwt), body); }
}
