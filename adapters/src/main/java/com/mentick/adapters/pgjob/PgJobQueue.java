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

    // 사용자가 실패한 작업을 다시 요청한 경우: 새 실행 차례로 처음부터 센다.
    private static final String REQUEUE_FAILED = """
            UPDATE jobs
            SET status = 'PENDING', attempts = 0, run_after = now(), locked_until = NULL, updated_at = now()
            WHERE idempotency_key = ? AND status = 'FAILED'
            RETURNING id
            """;

    private static final String FIND_EXISTING = """
            SELECT id, status FROM jobs WHERE idempotency_key = ?
            """;

    // 마감이 지난 RUNNING 중 시도를 다 쓴 작업은 더 돌리지 않는다.
    private static final String FAIL_EXPIRED = """
            UPDATE jobs
            SET status = 'FAILED', locked_until = NULL, last_error = '실행 마감 시각을 넘겼고 시도 횟수를 모두 썼다',
                updated_at = now()
            WHERE status = 'RUNNING' AND locked_until < now() AND attempts >= max_attempts
            """;

    // 한 문장으로 꺼내면서 RUNNING으로 바꾼다. SKIP LOCKED라서 동시에 꺼내는 워커끼리 같은 작업을 잡지 않는다.
    private static final String CLAIM = """
            UPDATE jobs
            SET status = 'RUNNING', attempts = attempts + 1,
                locked_until = now() + (? * interval '1 second'), updated_at = now()
            WHERE id = (
                SELECT id FROM jobs
                WHERE (status = 'PENDING' AND run_after <= now())
                   OR (status = 'RUNNING' AND locked_until < now())
                ORDER BY priority, run_after
                LIMIT 1
                FOR UPDATE SKIP LOCKED
            )
            RETURNING id, type, payload::text AS payload, attempts
            """;

    private static final String COMPLETE = """
            UPDATE jobs
            SET status = 'COMPLETED', locked_until = NULL, last_error = NULL, updated_at = now()
            WHERE id = ? AND status = 'RUNNING'
            """;

    // 시도가 남았으면 PENDING으로 돌려 일정 시간 뒤 다시 실행하고, 다 썼으면 FAILED로 끝낸다.
    private static final String FAIL = """
            UPDATE jobs
            SET status = CASE WHEN attempts >= max_attempts THEN 'FAILED' ELSE 'PENDING' END,
                run_after = CASE WHEN attempts >= max_attempts THEN run_after
                                 ELSE now() + (? * interval '1 second') END,
                locked_until = NULL, last_error = ?, updated_at = now()
            WHERE id = ? AND status = 'RUNNING'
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

        // 이미 있는 작업. FAILED였다면 다시 대기열에 올린다.
        List<UUID> requeued = jdbc.query(REQUEUE_FAILED, (rs, i) -> rs.getObject("id", UUID.class), key);
        if (!requeued.isEmpty()) {
            return new EnqueueResult(requeued.get(0), JobStatus.PENDING, true);
        }

        return jdbc.queryForObject(FIND_EXISTING,
                (rs, i) -> new EnqueueResult(rs.getObject("id", UUID.class),
                        JobStatus.valueOf(rs.getString("status")), false),
                key);
    }

    @Override
    @Transactional
    public Optional<Job> poll() {
        jdbc.update(FAIL_EXPIRED);
        return jdbc.query(CLAIM, JOB_MAPPER, properties.leaseSeconds()).stream().findFirst();
    }

    @Override
    @Transactional
    public void complete(UUID jobId) {
        if (jdbc.update(COMPLETE, jobId) == 0) {
            log.warn("완료 처리할 RUNNING 작업이 없다 (마감이 지나 다른 워커가 가져갔을 수 있다): {}", jobId);
        }
    }

    @Override
    @Transactional
    public void fail(UUID jobId, String error) {
        if (jdbc.update(FAIL, properties.retryDelaySeconds(), error, jobId) == 0) {
            log.warn("실패 처리할 RUNNING 작업이 없다 (마감이 지나 다른 워커가 가져갔을 수 있다): {}", jobId);
        }
    }
}
