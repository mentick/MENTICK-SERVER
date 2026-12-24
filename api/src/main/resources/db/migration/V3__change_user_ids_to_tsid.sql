-- 회원, 약관 동의의 id를 UUID에서 TSID(BIGINT)로 바꾼다.
-- 이미 있는 행은 UUID를 해시한 60비트 양수로 바꾸고, 회원과 동의의 연결은 유지한다.

ALTER TABLE user_consents DROP CONSTRAINT user_consents_user_id_fkey;

ALTER TABLE users
    ALTER COLUMN id TYPE BIGINT USING ('x' || substr(md5(id::text), 1, 15))::bit(60)::bigint;

ALTER TABLE user_consents
    ALTER COLUMN id TYPE BIGINT USING ('x' || substr(md5(id::text), 1, 15))::bit(60)::bigint,
    ALTER COLUMN user_id TYPE BIGINT USING ('x' || substr(md5(user_id::text), 1, 15))::bit(60)::bigint;

ALTER TABLE user_consents
    ADD CONSTRAINT user_consents_user_id_fkey FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
