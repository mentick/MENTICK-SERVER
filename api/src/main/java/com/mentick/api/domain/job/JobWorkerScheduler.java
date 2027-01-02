package com.mentick.api.domain.job;

import com.mentick.core.job.JobWorker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 주기적으로 작업 큐를 확인해 쌓인 작업을 모두 처리한다. realtime에서는 켜지 않는다.
// JobWorker는 pgjob 어댑터가 켜져 있을 때만 등록되므로, 스케줄러도 두 설정이 모두 켜졌을 때만 등록한다.
@Component
@ConditionalOnProperty(name = {"mentick.job.worker.enabled", "mentick.adapters.pgjob.enabled"}, havingValue = "true")
public class JobWorkerScheduler {

    static final String SCHEDULER_NAME = "jobWorkerTaskScheduler";

    private final JobWorker jobWorker;
    // 종료가 시작되면 새 작업을 꺼내지 않는다. 실행 중인 작업 하나만 마치고, 남은 작업은 PENDING으로 둔다.
    private volatile boolean stopping;

    public JobWorkerScheduler(JobWorker jobWorker) {
        this.jobWorker = jobWorker;
    }

    // 긴 AI 호출이 다른 @Scheduled 작업을 막지 않도록 워커만 쓰는 스레드를 따로 둔다.
    // 스레드가 1개라서 이 앱 안에서는 작업을 한 번에 하나씩 실행한다.
    // defaultCandidate=false: 이 빈을 기본 스케줄러로 보지 않게 해서, Spring Boot가 다른 @Scheduled용 기본 스케줄러를
    // 따로 만들도록 한다. (없으면 다른 예약 작업도 이 스레드를 같이 쓰게 된다)
    @Bean(name = SCHEDULER_NAME, defaultCandidate = false)
    ThreadPoolTaskScheduler jobWorkerTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("job-worker-");
        // 종료할 때 실행 중인 작업이 끝나길 기다린다. 30초를 넘기면 강제로 끊고, 끊긴 작업은 마감(300초) 뒤에
        // 시도 횟수가 남아 있으면 다시 실행되고, 기본 설정(시도 1번)에서는 FAILED로 끝난다. (사용자가 다시 시도하면 새로 실행)
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(30);
        return scheduler;
    }

    @Scheduled(scheduler = SCHEDULER_NAME, fixedDelayString = "${mentick.job.worker.poll-interval:1s}")
    public void run() {
        while (!stopping && jobWorker.runOnce()) {
            // 큐가 빌 때까지 반복
        }
    }

    @EventListener(ContextClosedEvent.class)
    void stopPolling() {
        stopping = true;
    }
}
