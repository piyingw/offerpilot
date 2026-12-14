CREATE TABLE user_account (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    email VARCHAR(120) NOT NULL UNIQUE,
    password_hash VARCHAR(200) NOT NULL,
    created_at BIGINT NOT NULL
);

CREATE TABLE user_profile (
    user_id BIGINT PRIMARY KEY,
    nickname VARCHAR(40) NOT NULL,
    target_role VARCHAR(100) NOT NULL,
    target_city VARCHAR(80) NOT NULL,
    FOREIGN KEY (user_id) REFERENCES user_account(id) ON DELETE CASCADE
);

CREATE TABLE auth_challenge (
    id CHAR(36) PRIMARY KEY,
    email VARCHAR(120) NOT NULL,
    purpose VARCHAR(12) NOT NULL,
    code_hash CHAR(64) NOT NULL,
    attempts INT NOT NULL,
    consumed BOOLEAN NOT NULL,
    created_at BIGINT NOT NULL,
    expires_at BIGINT NOT NULL
);
CREATE INDEX idx_auth_challenge_email ON auth_challenge(email,purpose,created_at);
CREATE INDEX idx_auth_challenge_created ON auth_challenge(created_at);

CREATE TABLE auth_session (
    token_hash CHAR(64) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    expires_at BIGINT NOT NULL,
    FOREIGN KEY (user_id) REFERENCES user_account(id) ON DELETE CASCADE
);
CREATE INDEX idx_auth_session_owner ON auth_session(user_id);
CREATE INDEX idx_auth_session_expiry ON auth_session(expires_at);

CREATE TABLE auth_issue_guard (id INT PRIMARY KEY);
INSERT INTO auth_issue_guard(id) VALUES(1);

CREATE TABLE auth_login_limit (
    bucket CHAR(64) PRIMARY KEY,
    failures INT NOT NULL,
    started_at BIGINT NOT NULL
);
