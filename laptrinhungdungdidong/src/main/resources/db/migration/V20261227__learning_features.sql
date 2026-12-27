-- Apply once to the existing EnglishLearning database before starting the new backend.
-- This repository uses Hibernate validate; this file is intentionally not auto-run.
ALTER TABLE cards ADD COLUMN example_sentence TEXT NULL;
ALTER TABLE cards ADD COLUMN synonyms VARCHAR(2000) NULL;

CREATE TABLE IF NOT EXISTS learning_records (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    kind VARCHAR(24) NOT NULL,
    event_id VARCHAR(80) NOT NULL,
    payload_json LONGTEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT uq_learning_event UNIQUE (user_id, kind, event_id),
    INDEX ix_learning_history (user_id, kind, created_at)
);
