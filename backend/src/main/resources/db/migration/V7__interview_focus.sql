ALTER TABLE interview_session ADD COLUMN focus_review_id VARCHAR(36);
ALTER TABLE interview_session ADD COLUMN focus_suggestion_id VARCHAR(24);
ALTER TABLE interview_turn ADD COLUMN tool_used VARCHAR(32);
