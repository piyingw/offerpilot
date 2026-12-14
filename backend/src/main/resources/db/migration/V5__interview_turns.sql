CREATE TABLE interview_session (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    workbench_id BIGINT NOT NULL,
    mode VARCHAR(16) NOT NULL,
    state VARCHAR(24) NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (workbench_id) REFERENCES workbench(id) ON DELETE CASCADE
);
CREATE TABLE interview_turn (
    session_id BIGINT NOT NULL,
    turn_no INT NOT NULL,
    kind VARCHAR(16) NOT NULL,
    question VARCHAR(600) NOT NULL,
    disposition VARCHAR(16) NOT NULL,
    answer TEXT,
    request_key VARCHAR(80),
    model_mode VARCHAR(20) NOT NULL,
    model_id VARCHAR(100) NOT NULL,
    PRIMARY KEY (session_id, turn_no),
    UNIQUE (session_id, request_key),
    FOREIGN KEY (session_id) REFERENCES interview_session(id) ON DELETE CASCADE
);
