-- 같은 회원이 같은 약관 버전에 동의한 기록은 항목마다 하나만 남긴다.
-- 이미 중복된 행이 있으면 가장 먼저 동의한 기록을 남기고 지운다.

DELETE FROM user_consents later
USING user_consents earlier
WHERE later.user_id = earlier.user_id
  AND later.consent_type = earlier.consent_type
  AND later.terms_version = earlier.terms_version
  AND (later.agreed_at, later.id) > (earlier.agreed_at, earlier.id);

ALTER TABLE user_consents
    ADD CONSTRAINT uk_user_consents_user_type_version UNIQUE (user_id, consent_type, terms_version);

-- 위 유니크 인덱스가 user_id로 시작해서 user_id만 있는 인덱스는 필요 없다.
DROP INDEX idx_user_consents_user_id;
