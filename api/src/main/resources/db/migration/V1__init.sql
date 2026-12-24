-- 공통 테이블: 사용자, 필수 동의, 비동기 작업
-- 노트·녹음·요약 테이블은 와이어프레임 확정 후 각 도메인 PR에서 추가한다.

CREATE TABLE users (
    id               UUID         PRIMARY KEY,
    organization_id  UUID,
    provider         VARCHAR(20)  NOT NULL,
    provider_subject VARCHAR(255) NOT NULL,
    email            VARCHAR(255) NOT NULL,
    name             VARCHAR(100),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at       TIMESTAMPTZ,
    CONSTRAINT uk_users_provider_subject UNIQUE (provider, provider_subject)
);

CREATE TABLE user_consents (
    id            UUID        PRIMARY KEY,
    user_id       UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    consent_type  VARCHAR(30) NOT NULL,
    terms_version VARCHAR(20) NOT NULL,
    agreed_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_user_consents_user_id ON user_consents (user_id);

CREATE TABLE jobs (
    id              UUID         PRIMARY KEY,
    type            VARCHAR(50)  NOT NULL,
    status          VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    priority        SMALLINT     NOT NULL DEFAULT 5,
    idempotency_key VARCHAR(200) NOT NULL,
    payload         JSONB        NOT NULL,
    attempts        INT          NOT NULL DEFAULT 0,
    max_attempts    INT          NOT NULL DEFAULT 3,
    run_after       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    locked_until    TIMESTAMPTZ,
    last_error      TEXT,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_jobs_idempotency_key UNIQUE (idempotency_key)
);

CREATE INDEX idx_jobs_pending ON jobs (priority, run_after) WHERE status = 'PENDING';
