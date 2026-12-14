CREATE TABLE interview_review (
    id VARCHAR(36) PRIMARY KEY,
    session_id BIGINT NOT NULL UNIQUE,
    mode VARCHAR(16) NOT NULL,
    graph_version INT NOT NULL,
    state VARCHAR(28) NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    snapshot LONGTEXT NOT NULL,
    progress LONGTEXT,
    decision LONGTEXT,
    error_text VARCHAR(300),
    attempt_token VARCHAR(36),
    lease_until TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (session_id) REFERENCES interview_session(id) ON DELETE CASCADE
);
CREATE INDEX idx_review_queue ON interview_review(state,created_at);
CREATE TABLE interview_learning_task (
    review_id VARCHAR(36) NOT NULL,
    suggestion_id VARCHAR(24) NOT NULL,
    title VARCHAR(180) NOT NULL,
    turn_no INT NOT NULL,
    quote VARCHAR(180) NOT NULL,
    PRIMARY KEY (review_id,suggestion_id),
    FOREIGN KEY (review_id) REFERENCES interview_review(id) ON DELETE CASCADE
);
CREATE TABLE interview_review_gc (review_id VARCHAR(36) PRIMARY KEY);
