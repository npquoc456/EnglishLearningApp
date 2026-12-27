package com.example.demo.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/** Supplemental exercises retain their own history without changing existing SRS session types. */
@Data
@Entity
@Table(name = "learning_records", uniqueConstraints = @UniqueConstraint(
        name = "uq_learning_event", columnNames = {"user_id", "kind", "event_id"}), indexes =
        @Index(name = "ix_learning_history", columnList = "user_id,kind,created_at"))
public class LearningRecord {
    @Id @Column(length = 36) private String id;
    @Column(name = "user_id", nullable = false) private Long userId;
    @Column(nullable = false, length = 24) private String kind;
    @Column(name = "event_id", nullable = false, length = 80) private String eventId;
    @Column(name = "payload_json", nullable = false, columnDefinition = "LONGTEXT") private String payloadJson;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
}
