ALTER TABLE user_profile ADD COLUMN profile_completed BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE user_profile SET profile_completed = TRUE
WHERE LENGTH(TRIM(nickname)) > 0 OR LENGTH(TRIM(target_role)) > 0 OR LENGTH(TRIM(target_city)) > 0;
