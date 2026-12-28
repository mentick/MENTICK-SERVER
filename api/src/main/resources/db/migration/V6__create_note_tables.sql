-- 노트, 원문, 구간 요약, 전체 요약, 할 일 뼈대

CREATE TABLE notes (
                       id                     BIGINT       PRIMARY KEY,
                       user_id                BIGINT       NOT NULL REFERENCES users (id),
                       title                  VARCHAR(100) NOT NULL,
                       title_edited           BOOLEAN      NOT NULL DEFAULT FALSE,  -- 사용자가 고친 제목은 덮어쓰지 않는다
                       recording_state        VARCHAR(20)  NOT NULL DEFAULT 'RECORDING',
                       transcript_status      VARCHAR(20)  NOT NULL DEFAULT 'WAITING',
                       summary_status         VARCHAR(20)  NOT NULL DEFAULT 'WAITING',  -- 전체 요약과 할 일
                       transcript_retry_count SMALLINT     NOT NULL DEFAULT 0,
                       summary_retry_count    SMALLINT     NOT NULL DEFAULT 0,
                       duration_ms            BIGINT       NOT NULL DEFAULT 0,          -- 일시정지를 뺀 녹음 시간
                       recorded_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
                       created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
                       updated_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
                       CONSTRAINT ck_notes_recording_state
                           CHECK (recording_state IN ('RECORDING', 'PAUSED', 'STOPPED')),
                       CONSTRAINT ck_notes_transcript_status
                           CHECK (transcript_status IN ('WAITING', 'PROCESSING', 'COMPLETED', 'FAILED', 'NO_SPEECH')),
                       CONSTRAINT ck_notes_summary_status
                           CHECK (summary_status IN ('WAITING', 'PROCESSING', 'COMPLETED', 'FAILED'))
);

CREATE INDEX idx_notes_user_recorded_at ON notes (user_id, recorded_at DESC);

-- 한 계정에 진행 중인 녹음은 1개
CREATE UNIQUE INDEX uk_notes_active_recording ON notes (user_id)
    WHERE recording_state IN ('RECORDING', 'PAUSED');

CREATE TABLE transcript_sentences (
                                      id       BIGINT  PRIMARY KEY,
                                      note_id  BIGINT  NOT NULL REFERENCES notes (id) ON DELETE CASCADE,
                                      seq      INT     NOT NULL,
                                      start_ms BIGINT  NOT NULL,
                                      end_ms   BIGINT  NOT NULL,
                                      content  TEXT    NOT NULL,
                                      CONSTRAINT uk_transcript_sentences_note_seq UNIQUE (note_id, seq)
);

CREATE TABLE segment_summaries (
                                   id         BIGINT       PRIMARY KEY,
                                   note_id    BIGINT       NOT NULL REFERENCES notes (id) ON DELETE CASCADE,
                                   seq        INT          NOT NULL,  -- 3분 구간 번호
                                   start_ms   BIGINT       NOT NULL,
                                   end_ms     BIGINT       NOT NULL,
                                   status     VARCHAR(20)  NOT NULL,
                                   topic      VARCHAR(200),
                                   content    TEXT,
                                   created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
                                   CONSTRAINT uk_segment_summaries_note_seq UNIQUE (note_id, seq),
                                   CONSTRAINT ck_segment_summaries_status CHECK (status IN ('COMPLETED', 'NO_SPEECH'))
);

CREATE TABLE summary_items (
                               id         BIGINT       PRIMARY KEY,
                               note_id    BIGINT       NOT NULL REFERENCES notes (id) ON DELETE CASCADE,
                               kind       VARCHAR(20)  NOT NULL,  -- 한 줄 요약 / 핵심 내용 / 결정 사항
                               topic      VARCHAR(200),           -- 핵심 내용의 주제
                               position   INT          NOT NULL,  -- 화면에 보이는 순서
                               content    TEXT         NOT NULL,
                               version    INT          NOT NULL DEFAULT 1,
                               created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
                               updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
                               CONSTRAINT ck_summary_items_kind CHECK (kind IN ('HEADLINE', 'POINT', 'DECISION'))
);

CREATE INDEX idx_summary_items_note ON summary_items (note_id, position);

CREATE TABLE tasks (
                       id              BIGINT       PRIMARY KEY,
                       note_id         BIGINT       NOT NULL REFERENCES notes (id) ON DELETE CASCADE,
                       content         TEXT         NOT NULL,
                       assignee_text   VARCHAR(100),
                       due_date        DATE,
                       due_time        TIME,
                       source_seq      INT,          -- 근거 문장 번호
                       source_start_ms BIGINT,
                       checked         BOOLEAN      NOT NULL DEFAULT FALSE,
                       created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
                       updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
                       CONSTRAINT ck_tasks_due CHECK (due_time IS NULL OR due_date IS NOT NULL)
);

CREATE INDEX idx_tasks_note ON tasks (note_id);