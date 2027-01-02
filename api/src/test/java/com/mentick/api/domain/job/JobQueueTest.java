package com.mentick.api.domain.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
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
// 재시도·소진 동작을 확인하려고 max-attempts를 4로 올려 둔다. (운영 기본값은 1: 서버 자동 재시도 없음)
@SpringBootTest(properties = {"mentick.job.worker.enabled=false", "mentick.adapters.pgjob.max-attempts=4"})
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
        volatile RuntimeException failure;
        final List<String> failedPayloads = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public JobType type() {
            return JobType.EXTRACT_TASKS;
        }

        @Override
        public void handle(String payloadJson) {
            calls.incrementAndGet();
            if (failure != null) {
                throw failure;
            }
        }

        @Override
        public void onFailed(String payloadJson) {
            failedPayloads.add(payloadJson);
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
        handler.failure = null;
        handler.failedPayloads.clear();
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
    @DisplayName("재시도 불가 오류는 시도가 남았어도 바로 FAILED가 되고, 다시 요청하면 새로 4번 시도한다")
    void nonRetryableFailsImmediately() {
        EnqueueResult result = queue.enqueue(TYPE, "note-9", "{}");
        Job job = queue.poll().orElseThrow();

        queue.failPermanently(job, "잘못된 요청");

        assertThat(statusOf(result)).isEqualTo("FAILED");
        assertThat(queue.poll()).as("남은 시도가 있어도 다시 꺼내지 않는다").isEmpty();

        queue.enqueue(TYPE, "note-9", "{}");
        Job rerun = queue.poll().orElseThrow();
        assertThat(rerun.attempts()).isEqualTo(2);
        queue.fail(rerun, "boom");
        assertThat(statusOf(result)).as("재요청 뒤에는 다시 재시도 대상이다").isEqualTo("PENDING");
    }

    @Test
    @DisplayName("워커는 재시도 불가 CustomException이면 1번만 실행하고, 일반 예외는 재시도한다")
    void workerStopsOnNonRetryableOnly() {
        handler.failure = new CustomException(CommonErrorCode.INVALID_REQUEST);
        EnqueueResult invalid = queue.enqueue(TYPE, "note-10", "{}");
        worker.runOnce();
        assertThat(statusOf(invalid)).isEqualTo("FAILED");
        assertThat(handler.calls).hasValue(1);
        assertThat(handler.failedPayloads).as("최종 실패라서 핸들러에 알린다").hasSize(1);

        handler.failure = new IllegalStateException("일시 오류");
        EnqueueResult transientFailure = queue.enqueue(TYPE, "note-11", "{}");
        worker.runOnce();
        assertThat(statusOf(transientFailure)).isEqualTo("PENDING");
        assertThat(handler.failedPayloads).as("재시도 예정이면 알리지 않는다").hasSize(1);
    }

    @Test
    @DisplayName("handle()은 성공했는데 complete()가 계속 실패해도 핸들러를 다시 실행하거나 작업을 실패로 처리하지 않는다")
    void completeFailureDoesNotFailJob() {
        JobQueue failingComplete = org.mockito.Mockito.mock(JobQueue.class);
        Job job = new Job(java.util.UUID.randomUUID(), TYPE, "{}", 1);
        org.mockito.Mockito.when(failingComplete.failExpired()).thenReturn(List.of());
        org.mockito.Mockito.when(failingComplete.poll()).thenReturn(Optional.of(job));
        org.mockito.Mockito.doThrow(new IllegalStateException("DB 끊김")).when(failingComplete).complete(job);
        JobWorker isolated = new JobWorker(failingComplete, List.of(handler));

        assertThat(isolated.runOnce()).isTrue();

        org.mockito.Mockito.verify(failingComplete, org.mockito.Mockito.times(3)).complete(job);
        org.mockito.Mockito.verify(failingComplete, org.mockito.Mockito.never()).fail(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verify(failingComplete, org.mockito.Mockito.never()).failPermanently(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        assertThat(handler.calls).as("핸들러는 한 번만 실행한다").hasValue(1);
        assertThat(handler.failedPayloads).isEmpty();
    }

    @Test
    @DisplayName("complete()가 일시적으로 실패하면 같은 시도의 완료 기록만 다시 시도해 성공시킨다")
    void completeIsRetriedAfterTransientFailure() {
        JobQueue flaky = org.mockito.Mockito.mock(JobQueue.class);
        Job job = new Job(java.util.UUID.randomUUID(), TYPE, "{}", 1);
        org.mockito.Mockito.when(flaky.failExpired()).thenReturn(List.of());
        org.mockito.Mockito.when(flaky.poll()).thenReturn(Optional.of(job));
        org.mockito.Mockito.doThrow(new IllegalStateException("일시 오류"))
                .doNothing().when(flaky).complete(job);
        JobWorker isolated = new JobWorker(flaky, List.of(handler));

        isolated.runOnce();

        org.mockito.Mockito.verify(flaky, org.mockito.Mockito.times(2)).complete(job);
        assertThat(handler.calls).hasValue(1);
    }

    @Test
    @DisplayName("시도를 모두 쓴 마지막 실패에서만 핸들러에 알린다")
    void onFailedOnlyAfterLastAttempt() {
        handler.failure = new IllegalStateException("일시 오류");
        EnqueueResult result = queue.enqueue(TYPE, "note-12", "{\"noteId\":12}");

        for (int attempt = 1; attempt <= 4; attempt++) {
            worker.runOnce();
            assertThat(handler.failedPayloads).hasSize(attempt < 4 ? 0 : 1);
            if (attempt < 4) {
                makeRunnableNow(result);
            }
        }
        assertThat(statusOf(result)).isEqualTo("FAILED");
        assertThat(handler.failedPayloads).containsExactly("{\"noteId\": 12}");
    }

    @Test
    @DisplayName("서버가 죽어 마감이 지난 마지막 시도는 다음 실행 때 FAILED로 바꾸고 핸들러에 알린다")
    void expiredLastAttemptNotifiesHandler() {
        EnqueueResult result = queue.enqueue(TYPE, "note-13", "{\"noteId\":13}");
        jdbc.update("UPDATE jobs SET max_attempts = 1 WHERE id = ?", result.jobId());
        queue.poll().orElseThrow();
        jdbc.update("UPDATE jobs SET locked_until = now() - interval '1 second' WHERE id = ?", result.jobId());

        worker.runOnce();

        assertThat(statusOf(result)).isEqualTo("FAILED");
        assertThat(handler.failedPayloads).hasSize(1);
        assertThat(handler.calls).as("다시 실행하지 않는다").hasValue(0);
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
    @DisplayName("마감이 지났어도 시도를 다 쓴 작업은 poll이 다시 꺼내지 않고 failExpired가 FAILED로 끝낸다")
    void exhaustedExpiredJobIsNotReclaimed() {
        EnqueueResult result = queue.enqueue(TYPE, "note-14", "{}");
        jdbc.update("UPDATE jobs SET max_attempts = 1 WHERE id = ?", result.jobId());
        queue.poll().orElseThrow();
        jdbc.update("UPDATE jobs SET locked_until = now() - interval '1 second' WHERE id = ?", result.jobId());

        assertThat(queue.poll()).as("max_attempts를 넘는 추가 실행이 없다").isEmpty();
        assertThat(queue.failExpired()).hasSize(1);
        assertThat(statusOf(result)).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("작업 조회용 부분 인덱스가 PENDING·RUNNING을 모두 담는다")
    void activeJobsIndexExists() {
        String definition = jdbc.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE indexname = 'idx_jobs_active'", String.class);
        assertThat(definition).contains("PENDING").contains("RUNNING");
        assertThat(jdbc.queryForList("SELECT 1 FROM pg_indexes WHERE indexname = 'idx_jobs_pending'")).isEmpty();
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
