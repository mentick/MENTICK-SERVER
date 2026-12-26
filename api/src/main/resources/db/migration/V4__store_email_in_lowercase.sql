-- 대소문자만 다른 이메일로 계정이 두 개 생기지 않게, 이메일은 소문자로만 저장한다.
-- 소문자로 바꿨을 때 겹치는 이메일이 이미 있으면 uk_users_email에 걸려 마이그레이션이 실패한다.

UPDATE users SET email = lower(email) WHERE email <> lower(email);

ALTER TABLE users ADD CONSTRAINT ck_users_email_lowercase CHECK (email = lower(email));
