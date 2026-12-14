CREATE TABLE growth_plan (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    skill VARCHAR(80) NOT NULL,
    title VARCHAR(180) NOT NULL,
    priority VARCHAR(10) NOT NULL,
    status VARCHAR(8) NOT NULL,
    due_date DATE,
    note VARCHAR(2000) NOT NULL,
    revision BIGINT NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    completed_at TIMESTAMP(6),
    UNIQUE(owner_id,id),
    FOREIGN KEY(owner_id) REFERENCES user_account(id) ON DELETE CASCADE
);
CREATE TABLE growth_plan_source (
    owner_id BIGINT NOT NULL,
    plan_id BIGINT NOT NULL,
    source_key VARCHAR(80) NOT NULL,
    position_no INT NOT NULL,
    snapshot LONGTEXT NOT NULL,
    PRIMARY KEY(owner_id,source_key),
    FOREIGN KEY(owner_id,plan_id) REFERENCES growth_plan(owner_id,id) ON DELETE CASCADE
);
CREATE INDEX idx_growth_owner_plans ON growth_plan(owner_id,status,due_date);
