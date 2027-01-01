package com.mentick.core.job;

import com.mentick.common.port.JobQueue;
import com.mentick.common.port.JobQueue.Job;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class JobWorker {

    private final JobQueue jobQueue;
    private final Map<JobType, JobHandler> handlers = new EnumMap<>(JobType.class);

    public JobWorker(JobQueue jobQueue, List<JobHandler> handlerList) {
        this.jobQueue = jobQueue;
        handlerList.forEach(handler -> handlers.put(handler.type(), handler));
    }

    // 작업 하나를 꺼내 실행한다. 처리할 작업이 있었으면 true.
    public boolean runOnce() {
        Optional<Job> polled = jobQueue.poll();
        if (polled.isEmpty()) {
            return false;
        }
        Job job = polled.get();
        try {
            handlerFor(job.type()).handle(job.payloadJson());
            jobQueue.complete(job.id());
        } catch (Exception e) {
            log.warn("작업 실패: id={}, type={}, attempts={}", job.id(), job.type(), job.attempts(), e);
            jobQueue.fail(job.id(), String.valueOf(e.getMessage()));
        }
        return true;
    }

    private JobHandler handlerFor(String type) {
        JobHandler handler;
        try {
            handler = handlers.get(JobType.valueOf(type));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("알 수 없는 작업 종류: " + type, e);
        }
        if (handler == null) {
            throw new IllegalStateException("처리할 핸들러가 없는 작업 종류: " + type);
        }
        return handler;
    }
}
