CREATE TABLE resume_guard (id INT PRIMARY KEY);
INSERT INTO resume_guard (id) VALUES (1);
CREATE TABLE resume_version (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    body LONGTEXT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);
CREATE TABLE workbench (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    resume_version_id BIGINT NOT NULL,
    saved_reference BIGINT NOT NULL,
    job_title VARCHAR(240) NOT NULL,
    company VARCHAR(200) NOT NULL,
    job_snapshot LONGTEXT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (resume_version_id) REFERENCES resume_version(id)
);
