package com.mentick.api.domain.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.mentick.core.job.JobWorker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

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
    @DisplayName("워커는 다른 예약 작업과 분리된 전용 스레드에서 실행된다")
    void runsOnDedicatedThread() {
        runner.withBean(JobWorker.class, () -> mock(JobWorker.class))
                .withPropertyValues("mentick.job.worker.enabled=true", "mentick.adapters.pgjob.enabled=true")
                .run(context -> {
                    ThreadPoolTaskScheduler scheduler = context.getBean(
                            JobWorkerScheduler.SCHEDULER_NAME, ThreadPoolTaskScheduler.class);
                    String threadName = scheduler.submit(() -> Thread.currentThread().getName()).get();
                    assertThat(threadName).startsWith("job-worker-");
                });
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
