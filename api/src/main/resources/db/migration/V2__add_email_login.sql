-- 이메일/비밀번호 회원: provider = 'EMAIL', provider_subject = 이메일(소문자)

ALTER TABLE users ADD COLUMN password_hash VARCHAR(100);

ALTER TABLE users ADD CONSTRAINT ck_users_email_password
    CHECK (provider <> 'EMAIL' OR password_hash IS NOT NULL);

-- 이메일 하나에 계정 하나 (Google 가입과 이메일 가입을 합쳐서)
ALTER TABLE users ADD CONSTRAINT uk_users_email UNIQUE (email);
