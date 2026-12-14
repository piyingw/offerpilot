ALTER TABLE resume_version ADD COLUMN owner_id BIGINT NULL;
ALTER TABLE resume_version ADD CONSTRAINT fk_resume_account FOREIGN KEY(owner_id) REFERENCES user_account(id);
ALTER TABLE resume_version ADD CONSTRAINT uq_resume_account_id UNIQUE(owner_id,id);

CREATE TABLE account_saved_job (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    version_id BIGINT NOT NULL,
    observed_batch_id BIGINT NOT NULL,
    user_responsibilities LONGTEXT NOT NULL,
    user_requirements LONGTEXT NOT NULL,
    UNIQUE(owner_id,version_id,observed_batch_id),
    FOREIGN KEY(owner_id) REFERENCES user_account(id),
    FOREIGN KEY(version_id,observed_batch_id) REFERENCES job_observation(version_id,batch_id)
);

ALTER TABLE workbench ADD COLUMN owner_id BIGINT NULL;
ALTER TABLE workbench ADD COLUMN context_key CHAR(64) NULL;
ALTER TABLE workbench ADD CONSTRAINT uq_workbench_account_context UNIQUE(owner_id,context_key);
ALTER TABLE workbench ADD CONSTRAINT fk_workbench_account_resume FOREIGN KEY(owner_id,resume_version_id) REFERENCES resume_version(owner_id,id);
