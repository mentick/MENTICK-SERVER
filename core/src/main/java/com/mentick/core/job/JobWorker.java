package com.mentick.core.job;

import com.mentick.common.exception.CustomException;
import com.mentick.common.port.JobQueue;
import com.mentick.common.port.JobQueue.Job;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

// JobQueue 구현(pgjob 어댑터)이 꺼져 있으면 워커도 등록하지 않는다. 그렇지 않으면 JobQueue 빈이 없어 앱이 뜨지 않는다.
@Slf4j
@Component
@ConditionalOnProperty(prefix = "mentick.adapters.pgjob", name = "enabled", havingValue = "true")
public class JobWorker {

    private final JobQueue jobQueue;
    private final Map<JobType, JobHandler> handlers = new EnumMap<>(JobType.class);

    public JobWorker(JobQueue jobQueue, List<JobHandler> handlerList) {
        this.jobQueue = jobQueue;
        handlerList.forEach(handler -> handlers.put(handler.type(), handler));
    }

    // 작업 하나를 꺼내 실행한다. 처리할 작업이 있었으면 true.
    public boolean runOnce() {
        jobQueue.failExpired().forEach(job -> {
            log.error("작업 최종 실패(마감 초과, 시도 소진): id={}, type={}, attempts={}",
                    job.id(), job.type(), job.attempts());
            notifyFailed(job);
        });

        Optional<Job> polled = jobQueue.poll();
        if (polled.isEmpty()) {
            return false;
        }
        Job job = polled.get();
        try {
            handlerFor(job.type()).handle(job.payloadJson());
            jobQueue.complete(job);
        } catch (CustomException e) {
            if (e.getErrorCode().retryable()) {
                retryOrGiveUp(job, e);
            } else {
                // 다시 실행해도 같은 오류라서 남은 시도를 쓰지 않는다. (AI 호출 비용 낭비 방지)
                log.error("작업 최종 실패(재시도 불가): id={}, type={}, attempts={}, code={}",
                        job.id(), job.type(), job.attempts(), e.getErrorCode().code(), e);
                if (jobQueue.failPermanently(job, String.valueOf(e.getMessage()))) {
                    notifyFailed(job);
                }
            }
        } catch (Exception e) {
            retryOrGiveUp(job, e);
        }
        return true;
    }

    private void retryOrGiveUp(Job job, Exception e) {
        if (jobQueue.fail(job, String.valueOf(e.getMessage()))) {
            log.error("작업 최종 실패(시도 소진): id={}, type={}, attempts={}", job.id(), job.type(), job.attempts(), e);
            notifyFailed(job);
        } else {
            log.warn("작업 실패, 재시도 예정: id={}, type={}, attempts={}", job.id(), job.type(), job.attempts(), e);
        }
    }

    // 최종 실패를 핸들러에 알린다. 여기서 예외가 나도 워커는 멈추지 않는다.
    private void notifyFailed(Job job) {
        try {
            handlerFor(job.type()).onFailed(job.payloadJson());
        } catch (Exception e) {
            log.error("최종 실패 처리 중 오류: id={}, type={}", job.id(), job.type(), e);
        }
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
