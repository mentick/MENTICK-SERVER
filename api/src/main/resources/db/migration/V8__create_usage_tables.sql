-- 회원별 월 사용량. 새 달에 처음 차감할 때 행을 만든다.
CREATE TABLE usage_periods (
    id         BIGINT      PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    started_at TIMESTAMPTZ NOT NULL,
    ends_at    TIMESTAMPTZ NOT NULL,            -- 이 시각부터 다음 기간
    limit_ms   BIGINT      NOT NULL,            -- 한도가 바뀌어도 지난 기간은 그대로 둔다
    used_ms    BIGINT      NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_usage_periods_user_started UNIQUE (user_id, started_at),
    CONSTRAINT ck_usage_periods_range CHECK (started_at < ends_at),
    CONSTRAINT ck_usage_periods_used CHECK (used_ms BETWEEN 0 AND limit_ms)
);

-- 같은 소리를 다시 받아도 두 번 차감하지 않도록 녹음별 차감 누계를 남긴다.
-- 노트를 지워도 사용량이 되살아나지 않게 notes에 외래 키를 걸지 않는다.
CREATE TABLE recording_usages (
    id              BIGINT      PRIMARY KEY,
    note_id         BIGINT      NOT NULL,
    usage_period_id BIGINT      NOT NULL REFERENCES usage_periods (id) ON DELETE CASCADE,
    charged_ms      BIGINT      NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_recording_usages_note UNIQUE (note_id),
    CONSTRAINT ck_recording_usages_charged CHECK (charged_ms >= 0)
);

CREATE INDEX idx_recording_usages_period ON recording_usages (usage_period_id);
