package com.mentick.api.domain.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mentick.core.job.JobWorker;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

class JobWorkerSchedulerConditionTest {

    // JobWorker는 pgjob 어댑터가 켜져 있을 때만 등록되므로, 여기서는 켜진 경우에만 가짜 워커를 넣는다.
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(JobWorkerScheduler.class);

    @Test
    @DisplayName("워커와 pgjob이 모두 켜져 있으면 스케줄러가 등록된다")
    void registeredWhenBothEnabled() {
        runner.withBean(JobWorker.class, () -> mock(JobWorker.class))
                .withPropertyValues("mentick.job.worker.enabled=true", "mentick.adapters.pgjob.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(JobWorkerScheduler.class));
    }

    @Test
    @DisplayName("예약된 워커 실행이 다른 예약 작업과 분리된 전용 스레드(job-worker-)에서 돈다")
    void scheduledRunUsesDedicatedThread() {
        AtomicReference<String> threadName = new AtomicReference<>();
        CountDownLatch called = new CountDownLatch(1);
        JobWorker worker = mock(JobWorker.class);
        when(worker.runOnce()).thenAnswer(invocation -> {
            threadName.compareAndSet(null, Thread.currentThread().getName());
            called.countDown();
            return false;
        });

        runner.withUserConfiguration(SchedulingConfig.class)
                .withBean(JobWorker.class, () -> worker)
                .withPropertyValues("mentick.job.worker.enabled=true", "mentick.adapters.pgjob.enabled=true",
                        "mentick.job.worker.poll-interval=50ms")
                .run(context -> {
                    assertThat(called.await(5, TimeUnit.SECONDS)).as("예약 실행이 돌았다").isTrue();
                    assertThat(threadName.get()).startsWith("job-worker-");
                });
    }

    @Test
    @DisplayName("워커가 오래 걸려도 다른 예약 작업은 기본 스케줄러에서 따로 실행된다")
    void otherScheduledTasksAreNotBlocked() {
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        JobWorker worker = mock(JobWorker.class);
        when(worker.runOnce()).thenAnswer(invocation -> {
            workerStarted.countDown();
            releaseWorker.await(10, TimeUnit.SECONDS);
            return false;
        });
        OtherScheduledTask.ran = new CountDownLatch(1);

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                .withUserConfiguration(JobWorkerScheduler.class, SchedulingConfig.class, OtherScheduledTask.class)
                .withBean(JobWorker.class, () -> worker)
                .withPropertyValues("mentick.job.worker.enabled=true", "mentick.adapters.pgjob.enabled=true",
                        "mentick.job.worker.poll-interval=50ms")
                .run(context -> {
                    try {
                        assertThat(workerStarted.await(5, TimeUnit.SECONDS)).as("워커가 작업 중이다").isTrue();
                        assertThat(OtherScheduledTask.ran.await(5, TimeUnit.SECONDS))
                                .as("워커가 작업하는 동안에도 다른 예약 작업이 실행된다").isTrue();
                    } finally {
                        releaseWorker.countDown();
                    }
                });
    }

    static class OtherScheduledTask {

        static volatile CountDownLatch ran = new CountDownLatch(1);

        @Scheduled(fixedDelay = 50)
        void run() {
            ran.countDown();
        }
    }

    @Test
    @DisplayName("종료가 시작되면 큐에 작업이 남아 있어도 새 작업을 꺼내지 않는다")
    void stopsPollingWhenClosing() {
        JobWorker worker = mock(JobWorker.class);
        when(worker.runOnce()).thenReturn(true);
        JobWorkerScheduler scheduler = new JobWorkerScheduler(worker);

        scheduler.stopPolling();
        scheduler.run();

        verify(worker, never()).runOnce();
    }

    @Configuration
    @EnableScheduling
    static class SchedulingConfig {
    }

    @Test
    @DisplayName("pgjob만 꺼져 있어도 앱이 뜨고, 스케줄러는 등록되지 않는다")
    void notRegisteredWhenPgJobDisabled() {
        runner.withPropertyValues("mentick.job.worker.enabled=true", "mentick.adapters.pgjob.enabled=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(JobWorkerScheduler.class);
                    assertThat(context).doesNotHaveBean(JobWorkerScheduler.SCHEDULER_NAME);
                });
    }

    @Test
    @DisplayName("워커 설정이 꺼져 있으면 스케줄러가 등록되지 않는다")
    void notRegisteredWhenWorkerDisabled() {
        runner.withBean(JobWorker.class, () -> mock(JobWorker.class))
                .withPropertyValues("mentick.job.worker.enabled=false", "mentick.adapters.pgjob.enabled=true")
                .run(context -> assertThat(context).doesNotHaveBean(JobWorkerScheduler.class));
    }
}
