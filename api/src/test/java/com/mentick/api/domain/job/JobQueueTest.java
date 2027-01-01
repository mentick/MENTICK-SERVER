package com.mentick.api.domain.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.mentick.common.port.JobQueue;
import com.mentick.common.port.JobQueue.EnqueueResult;
import com.mentick.common.port.JobQueue.Job;
import com.mentick.common.port.JobQueue.JobStatus;
import com.mentick.core.job.JobHandler;
import com.mentick.core.job.JobType;
import com.mentick.core.job.JobWorker;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// 실제 PostgreSQL(컨테이너)에 V1~V7 마이그레이션을 적용해서 검증한다. (SKIP LOCKED, ON CONFLICT는 가짜 DB로 확인할 수 없다)
@SpringBootTest(properties = "mentick.job.worker.enabled=false")
@ActiveProfiles("local")
@Testcontainers
class JobQueueTest {

    private static final String TYPE = JobType.EXTRACT_TASKS.name();

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @TestConfiguration
    static class HandlerConfig {

        @Bean
        CountingHandler countingHandler() {
            return new CountingHandler();
        }
    }

    static class CountingHandler implements JobHandler {

        final AtomicInteger calls = new AtomicInteger();

        @Override
        public JobType type() {
            return JobType.EXTRACT_TASKS;
        }

        @Override
        public void handle(String payloadJson) {
            calls.incrementAndGet();
        }
    }

    @Autowired
    JobQueue queue;
    @Autowired
    JobWorker worker;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    CountingHandler handler;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM jobs");
        handler.calls.set(0);
    }

    @Test
    @DisplayName("등록하면 PENDING, 실행하면 COMPLETED가 된다")
    void enqueueRunComplete() {
        EnqueueResult result = queue.enqueue(TYPE, "note-1", "{\"noteId\":1}");

        assertThat(result.enqueued()).isTrue();
        assertThat(result.status()).isEqualTo(JobStatus.PENDING);

        assertThat(worker.runOnce()).isTrue();

        assertThat(statusOf(result)).isEqualTo("COMPLETED");
        assertThat(handler.calls).hasValue(1);
        assertThat(worker.runOnce()).as("더 처리할 작업이 없다").isFalse();
    }

    @Test
    @DisplayName("같은 작업을 여러 번 등록해도 한 번만 실행된다")
    void duplicateEnqueueRunsOnce() {
        EnqueueResult first = queue.enqueue(TYPE, "note-2", "{\"noteId\":2}");
        EnqueueResult second = queue.enqueue(TYPE, "note-2", "{\"noteId\":2}");

        assertThat(second.enqueued()).isFalse();
        assertThat(second.jobId()).isEqualTo(first.jobId());
        assertThat(count()).isEqualTo(1);

        assertThat(worker.runOnce()).isTrue();
        assertThat(worker.runOnce()).isFalse();
        assertThat(handler.calls).hasValue(1);

        // 완료된 작업을 다시 등록해도 실행하지 않고 기존 상태를 돌려준다
        EnqueueResult afterDone = queue.enqueue(TYPE, "note-2", "{\"noteId\":2}");
        assertThat(afterDone.enqueued()).isFalse();
        assertThat(afterDone.status()).isEqualTo(JobStatus.COMPLETED);
        assertThat(worker.runOnce()).isFalse();
    }

    @Test
    @DisplayName("종류가 다르면 같은 키여도 별개 작업이다")
    void sameKeyDifferentType() {
        queue.enqueue(TYPE, "note-3", "{}");
        queue.enqueue(JobType.FINAL_SUMMARY.name(), "note-3", "{}");

        assertThat(count()).isEqualTo(2);
    }

    @Test
    @DisplayName("동시에 꺼내도 작업 하나는 한 워커만 가져간다")
    void concurrentPollClaimsOnce() throws Exception {
        queue.enqueue(TYPE, "note-4", "{}");

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Optional<Job>>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                return queue.poll();
            }));
        }
        ready.await();
        go.countDown();

        int claimed = 0;
        for (Future<Optional<Job>> future : futures) {
            if (future.get().isPresent()) {
                claimed++;
            }
        }
        pool.shutdown();

        assertThat(claimed).isEqualTo(1);
    }

    @Test
    @DisplayName("실패하면 시도가 남은 동안 PENDING으로 돌아가고, 다 쓰면 FAILED가 된다")
    void failRetriesThenFails() {
        EnqueueResult result = queue.enqueue(TYPE, "note-5", "{}");
        int max = 4;

        for (int attempt = 1; attempt <= max; attempt++) {
            Job job = queue.poll().orElseThrow();
            assertThat(job.attempts()).isEqualTo(attempt);
            queue.fail(job, "boom");

            if (attempt < max) {
                assertThat(statusOf(result)).isEqualTo("PENDING");
                makeRunnableNow(result);
            }
        }

        assertThat(statusOf(result)).isEqualTo("FAILED");
        assertThat(queue.poll()).as("FAILED는 다시 꺼내지 않는다").isEmpty();

        // 사용자가 다시 요청하면 기존 행을 PENDING으로 되돌린다 (행이 늘지 않는다)
        EnqueueResult again = queue.enqueue(TYPE, "note-5", "{}");
        assertThat(again.enqueued()).isTrue();
        assertThat(again.jobId()).isEqualTo(result.jobId());
        assertThat(statusOf(result)).isEqualTo("PENDING");
        assertThat(count()).isEqualTo(1);

        // 시도 번호는 되돌리지 않고 이어서 센다 (옛 시도와 번호가 겹치지 않게)
        Job rerun = queue.poll().orElseThrow();
        assertThat(rerun.attempts()).isEqualTo(max + 1);
    }

    @Test
    @DisplayName("실패한 직후에는 기다렸다가 다시 실행된다 (바로 꺼내지 않는다)")
    void failedJobWaitsBeforeRetry() {
        queue.enqueue(TYPE, "note-6", "{}");
        Job job = queue.poll().orElseThrow();
        queue.fail(job, "boom");

        assertThat(queue.poll()).isEmpty();
    }

    @Test
    @DisplayName("마감이 지난 RUNNING 작업은 멈춘 것으로 보고 다시 꺼낸다")
    void expiredRunningJobIsReclaimed() {
        EnqueueResult result = queue.enqueue(TYPE, "note-7", "{}");
        Job first = queue.poll().orElseThrow();
        assertThat(queue.poll()).as("마감 전에는 다른 워커가 못 가져간다").isEmpty();

        jdbc.update("UPDATE jobs SET locked_until = now() - interval '1 second' WHERE id = ?", first.id());

        Job second = queue.poll().orElseThrow();
        assertThat(second.id()).isEqualTo(result.jobId());
        assertThat(second.attempts()).isEqualTo(2);
    }

    @Test
    @DisplayName("마감이 지나 다른 워커가 가져간 작업에, 옛 시도가 늦게 보낸 완료·실패는 반영하지 않는다")
    void staleResultIsIgnored() {
        EnqueueResult result = queue.enqueue(TYPE, "note-8", "{}");
        Job stale = queue.poll().orElseThrow();
        jdbc.update("UPDATE jobs SET locked_until = now() - interval '1 second' WHERE id = ?", stale.id());
        Job current = queue.poll().orElseThrow();

        queue.complete(stale);
        queue.fail(stale, "늦게 도착한 실패");
        assertThat(statusOf(result)).as("옛 시도의 결과는 무시한다").isEqualTo("RUNNING");

        queue.complete(current);
        assertThat(statusOf(result)).isEqualTo("COMPLETED");
    }

    private String statusOf(EnqueueResult result) {
        return jdbc.queryForObject("SELECT status FROM jobs WHERE id = ?", String.class, result.jobId());
    }

    private int count() {
        return jdbc.queryForObject("SELECT count(*) FROM jobs", Integer.class);
    }

    private void makeRunnableNow(EnqueueResult result) {
        jdbc.update("UPDATE jobs SET run_after = now() WHERE id = ?", result.jobId());
    }
}
