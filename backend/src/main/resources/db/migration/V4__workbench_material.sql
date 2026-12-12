CREATE TABLE material_preview (
    token CHAR(36) PRIMARY KEY,
    workbench_id BIGINT NOT NULL,
    payload LONGTEXT NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    consumed BOOLEAN NOT NULL DEFAULT FALSE,
    FOREIGN KEY (workbench_id) REFERENCES workbench(id) ON DELETE CASCADE
);
CREATE TABLE saved_material (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    preview_token CHAR(36) NOT NULL UNIQUE,
    accepted_text LONGTEXT NOT NULL,
    current_text LONGTEXT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (preview_token) REFERENCES material_preview(token) ON DELETE CASCADE
);
