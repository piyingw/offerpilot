CREATE TABLE import_guard (id INT PRIMARY KEY);
INSERT INTO import_guard (id) VALUES (1);
CREATE TABLE import_batch (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    data_kind VARCHAR(16) NOT NULL,
    source_key VARCHAR(80) NOT NULL,
    snapshot_on DATE NOT NULL,
    rights_note VARCHAR(500) NOT NULL,
    digest VARCHAR(64) NOT NULL,
    row_count INT NOT NULL,
    UNIQUE (data_kind, source_key, snapshot_on, digest)
);
CREATE TABLE job_version (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    batch_id BIGINT NOT NULL,
    external_id VARCHAR(120) NOT NULL,
    title VARCHAR(240) NOT NULL,
    company VARCHAR(200) NOT NULL,
    city VARCHAR(80) NOT NULL,
    employment_type VARCHAR(24) NOT NULL,
    hiring_track VARCHAR(24) NOT NULL,
    source_url VARCHAR(2048) NOT NULL,
    responsibilities LONGTEXT NOT NULL,
    requirements LONGTEXT NOT NULL,
    expires_on DATE,
    FOREIGN KEY (batch_id) REFERENCES import_batch(id)
);
CREATE TABLE job_entry (
    data_kind VARCHAR(16) NOT NULL,
    source_key VARCHAR(80) NOT NULL,
    external_key CHAR(64) NOT NULL,
    version_id BIGINT NOT NULL,
    last_batch_id BIGINT NOT NULL,
    PRIMARY KEY (data_kind, source_key, external_key),
    FOREIGN KEY (version_id) REFERENCES job_version(id),
    FOREIGN KEY (last_batch_id) REFERENCES import_batch(id)
);
CREATE TABLE job_observation (
    version_id BIGINT NOT NULL,
    batch_id BIGINT NOT NULL,
    PRIMARY KEY (version_id, batch_id),
    FOREIGN KEY (version_id) REFERENCES job_version(id),
    FOREIGN KEY (batch_id) REFERENCES import_batch(id)
);
CREATE TABLE saved_job (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    version_id BIGINT NOT NULL,
    observed_batch_id BIGINT NOT NULL,
    user_responsibilities LONGTEXT NOT NULL,
    user_requirements LONGTEXT NOT NULL,
    UNIQUE (version_id, observed_batch_id),
    FOREIGN KEY (version_id, observed_batch_id) REFERENCES job_observation(version_id, batch_id)
);
