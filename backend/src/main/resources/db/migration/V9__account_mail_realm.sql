CREATE TABLE account_mail_realm (
    id INT PRIMARY KEY,
    realm VARCHAR(8) NULL
);
INSERT INTO account_mail_realm(id, realm) VALUES (1, NULL);
UPDATE account_mail_realm SET realm = 'local'
WHERE id = 1 AND (EXISTS (SELECT 1 FROM user_account)
    OR EXISTS (SELECT 1 FROM auth_challenge)
    OR EXISTS (SELECT 1 FROM auth_login_limit));
