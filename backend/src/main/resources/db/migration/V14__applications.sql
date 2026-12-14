CREATE TABLE account_application (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    saved_job_id BIGINT NULL,
    company VARCHAR(200) NOT NULL,
    job_title VARCHAR(240) NOT NULL,
    stage VARCHAR(20) NOT NULL,
    follow_up_on DATE NULL,
    note VARCHAR(2000) NOT NULL,
    material_source_id BIGINT NULL,
    material_snapshot LONGTEXT NULL,
    material_captured_at TIMESTAMP(6) NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    FOREIGN KEY(owner_id) REFERENCES user_account(id) ON DELETE CASCADE,
    FOREIGN KEY(saved_job_id) REFERENCES account_saved_job(id) ON DELETE SET NULL,
    CHECK (stage IN ('preparing','applied','assessment','interview','offer','rejected','closed'))
);
CREATE INDEX idx_application_owner ON account_application(owner_id,updated_at,id);
CREATE TABLE application_stage_event (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    application_id BIGINT NOT NULL,
    from_stage VARCHAR(20) NULL,
    to_stage VARCHAR(20) NOT NULL,
    note VARCHAR(1000) NOT NULL,
    happened_at TIMESTAMP(6) NOT NULL,
    FOREIGN KEY(application_id) REFERENCES account_application(id) ON DELETE CASCADE
);
CREATE INDEX idx_app_event ON application_stage_event(application_id,id);
