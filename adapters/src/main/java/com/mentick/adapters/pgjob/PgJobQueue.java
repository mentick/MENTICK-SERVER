package com.mentick.adapters.pgjob;

import com.mentick.common.port.JobQueue;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
@EnableConfigurationProperties(PgJobProperties.class)
@ConditionalOnProperty(prefix = "mentick.adapters.pgjob", name = "enabled", havingValue = "true")
public class PgJobQueue implements JobQueue {

    // V1의 jobs 표는 id 기본값이 없고 payload가 JSONB라서, 코드에서 id를 만들고 ::jsonb로 넣는다.
    private static final String INSERT = """
            INSERT INTO jobs (id, type, idempotency_key, payload, max_attempts)
            VALUES (?, ?, ?, ?::jsonb, ?)
            ON CONFLICT (idempotency_key) DO NOTHING
            RETURNING id
            """;

    // 충돌한 기존 행을 잠그고 읽는다. 잠금을 쥐고 있는 동안 워커가 상태를 바꾸지 못하므로,
    // 읽은 상태를 기준으로 재등록 여부를 안전하게 정할 수 있다. (동시에 갱신 중이면 끝나길 기다린 뒤 최신 상태를 읽는다)
    private static final String LOCK_EXISTING = """
            SELECT id, status FROM jobs WHERE idempotency_key = ? FOR UPDATE
            """;

    // 사용자가 실패한 작업을 다시 요청한 경우: 실행 기회를 새로 준다.
    // attempts는 되돌리지 않고 max_attempts를 늘린다. attempts가 시도마다 다른 값으로 계속 커져야 complete/fail이
    // "내가 꺼낸 그 시도"인지 가려낼 수 있다.
    private static final String REQUEUE_FAILED = """
            UPDATE jobs
            SET status = 'PENDING', max_attempts = attempts + ?, run_after = now(), locked_until = NULL,
                updated_at = now()
            WHERE id = ?
            """;

    // 마감이 지난 RUNNING 중 시도를 다 쓴 작업은 더 돌리지 않는다.
    private static final String FAIL_EXPIRED = """
            UPDATE jobs
            SET status = 'FAILED', locked_until = NULL, last_error = '실행 마감 시각을 넘겼고 시도 횟수를 모두 썼다',
                updated_at = now()
            WHERE status = 'RUNNING' AND locked_until < now() AND attempts >= max_attempts
            RETURNING id, type, payload::text AS payload, attempts
            """;

    // 한 문장으로 꺼내면서 RUNNING으로 바꾼다. SKIP LOCKED라서 동시에 꺼내는 워커끼리 같은 작업을 잡지 않는다.
    private static final String CLAIM = """
            UPDATE jobs
            SET status = 'RUNNING', attempts = attempts + 1,
                locked_until = now() + (? * interval '1 second'), updated_at = now()
            WHERE id = (
                SELECT id FROM jobs
                WHERE (status = 'PENDING' AND run_after <= now())
                   OR (status = 'RUNNING' AND locked_until < now() AND attempts < max_attempts)
                ORDER BY priority, run_after
                LIMIT 1
                FOR UPDATE SKIP LOCKED
            )
            RETURNING id, type, payload::text AS payload, attempts
            """;

    private static final String COMPLETE = """
            UPDATE jobs
            SET status = 'COMPLETED', locked_until = NULL, last_error = NULL, updated_at = now()
            WHERE id = ? AND status = 'RUNNING' AND attempts = ?
            """;

    // 시도가 남았으면 PENDING으로 돌려 일정 시간 뒤 다시 실행하고, 다 썼으면 FAILED로 끝낸다.
    private static final String FAIL = """
            UPDATE jobs
            SET status = CASE WHEN attempts >= max_attempts THEN 'FAILED' ELSE 'PENDING' END,
                run_after = CASE WHEN attempts >= max_attempts THEN run_after
                                 ELSE now() + (? * interval '1 second') END,
                locked_until = NULL, last_error = ?, updated_at = now()
            WHERE id = ? AND status = 'RUNNING' AND attempts = ?
            RETURNING status
            """;

    // 시도 횟수와 상관없이 바로 FAILED로 끝낸다. 사용자가 다시 요청하면 enqueue가 새 실행 기회를 준다.
    private static final String FAIL_PERMANENTLY = """
            UPDATE jobs
            SET status = 'FAILED', locked_until = NULL, last_error = ?, updated_at = now()
            WHERE id = ? AND status = 'RUNNING' AND attempts = ?
            """;

    private static final RowMapper<Job> JOB_MAPPER = (rs, rowNum) -> new Job(
            rs.getObject("id", UUID.class), rs.getString("type"), rs.getString("payload"), rs.getInt("attempts"));

    private final JdbcTemplate jdbc;
    private final PgJobProperties properties;

    public PgJobQueue(JdbcTemplate jdbc, PgJobProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Override
    @Transactional
    public EnqueueResult enqueue(String type, String idempotencyKey, String payloadJson) {
        // jobs 표는 idempotency_key만 유니크라서, 작업 종류가 다르면 별개 작업이 되도록 종류를 앞에 붙여 저장한다.
        String key = type + ":" + idempotencyKey;
        List<UUID> inserted = jdbc.query(INSERT, (rs, i) -> rs.getObject("id", UUID.class),
                UUID.randomUUID(), type, key, payloadJson, properties.maxAttempts());
        if (!inserted.isEmpty()) {
            return new EnqueueResult(inserted.get(0), JobStatus.PENDING, true);
        }

        // 이미 있는 작업. 행을 잠근 채로 상태를 보고, FAILED였다면 같은 잠금 안에서 다시 대기열에 올린다.
        ExistingJob existing = jdbc.queryForObject(LOCK_EXISTING,
                (rs, i) -> new ExistingJob(rs.getObject("id", UUID.class), JobStatus.valueOf(rs.getString("status"))),
                key);
        if (existing.status() == JobStatus.FAILED) {
            jdbc.update(REQUEUE_FAILED, properties.maxAttempts(), existing.id());
            return new EnqueueResult(existing.id(), JobStatus.PENDING, true);
        }
        return new EnqueueResult(existing.id(), existing.status(), false);
    }

    private record ExistingJob(UUID id, JobStatus status) {
    }

    @Override
    @Transactional
    public Optional<Job> poll() {
        return jdbc.query(CLAIM, JOB_MAPPER, properties.leaseSeconds()).stream().findFirst();
    }

    @Override
    @Transactional
    public void complete(Job job) {
        if (jdbc.update(COMPLETE, job.id(), job.attempts()) == 0) {
            log.warn("완료 결과를 버린다. 마감이 지나 다른 워커가 가져갔다: id={}, attempts={}", job.id(), job.attempts());
        }
    }

    @Override
    @Transactional
    public boolean fail(Job job, String error) {
        List<String> statuses = jdbc.query(FAIL, (rs, i) -> rs.getString("status"),
                properties.retryDelaySeconds(), error, job.id(), job.attempts());
        if (statuses.isEmpty()) {
            log.warn("실패 결과를 버린다. 마감이 지나 다른 워커가 가져갔다: id={}, attempts={}", job.id(), job.attempts());
            return false;
        }
        return JobStatus.FAILED.name().equals(statuses.get(0));
    }

    @Override
    @Transactional
    public boolean failPermanently(Job job, String error) {
        if (jdbc.update(FAIL_PERMANENTLY, error, job.id(), job.attempts()) == 0) {
            log.warn("실패 결과를 버린다. 마감이 지나 다른 워커가 가져갔다: id={}, attempts={}", job.id(), job.attempts());
            return false;
        }
        return true;
    }

    @Override
    @Transactional
    public List<Job> failExpired() {
        return jdbc.query(FAIL_EXPIRED, JOB_MAPPER);
    }
}
