CREATE TABLE account_interview_preview (
    token CHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    workbench_id BIGINT NOT NULL,
    mode VARCHAR(16) NOT NULL,
    expires_at BIGINT NOT NULL,
    request_key VARCHAR(80),
    command_json TEXT,
    session_id BIGINT,
    FOREIGN KEY(user_id) REFERENCES user_account(id),
    FOREIGN KEY(workbench_id) REFERENCES workbench(id) ON DELETE CASCADE,
    FOREIGN KEY(session_id) REFERENCES interview_session(id) ON DELETE CASCADE,
    UNIQUE(user_id,request_key)
);
CREATE INDEX idx_account_preview_expiry ON account_interview_preview(expires_at);
ALTER TABLE interview_turn ADD COLUMN draft_text TEXT;
