package com.example.demo.repository;

import com.example.demo.entity.LearningRecord;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface LearningRecordRepository extends JpaRepository<LearningRecord, String> {
    Optional<LearningRecord> findByUserIdAndKindAndEventId(Long userId, String kind, String eventId);
    List<LearningRecord> findByUserIdAndKindOrderByCreatedAtDesc(Long userId, String kind, Pageable page);
    @Query("""
            select r.createdAt from LearningRecord r
            where r.userId = :userId
              and r.kind in ('attempt', 'flashcard', 'writing')
            """)
    List<LocalDateTime> findLearningTimesByUserId(@Param("userId") Long userId);
}
