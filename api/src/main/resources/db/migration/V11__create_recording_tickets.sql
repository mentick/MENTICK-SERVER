-- 실시간 서버에 접속할 때 쓰는 1회용 입장권. 사용하면 삭제한다.
CREATE TABLE recording_tickets (
    id         BIGINT      PRIMARY KEY,
    note_id    BIGINT      NOT NULL REFERENCES notes (id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL,  -- 원문은 저장하지 않는다 (SHA-256)
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_recording_tickets_token_hash UNIQUE (token_hash)
);

-- 노트를 지울 때 CASCADE가 전체 테이블을 훑지 않도록 한다.
CREATE INDEX idx_recording_tickets_note_id ON recording_tickets (note_id);
