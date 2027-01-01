package com.mentick.api.domain.job;

import com.mentick.core.job.JobWorker;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 주기적으로 작업 큐를 확인해 쌓인 작업을 모두 처리한다. realtime에서는 켜지 않는다.
// JobWorker는 pgjob 어댑터가 켜져 있을 때만 등록되므로, 스케줄러도 두 설정이 모두 켜졌을 때만 등록한다.
@Component
@ConditionalOnProperty(name = {"mentick.job.worker.enabled", "mentick.adapters.pgjob.enabled"}, havingValue = "true")
public class JobWorkerScheduler {

    private final JobWorker jobWorker;

    public JobWorkerScheduler(JobWorker jobWorker) {
        this.jobWorker = jobWorker;
    }

    @Scheduled(fixedDelayString = "${mentick.job.worker.poll-interval:1s}")
    public void run() {
        while (jobWorker.runOnce()) {
            // 큐가 빌 때까지 반복
        }
    }
}
