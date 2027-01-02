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

    private static final int COMPLETE_TRIES = 3;
    private static final long COMPLETE_RETRY_DELAY_MS = 200;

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
        // 작업 실패는 handle()이 던진 예외만 뜻한다. 완료 기록(complete)이 실패해도 작업을 실패로 바꾸지 않는다.
        // (이미 끝난 작업을 실패로 기록하면 AI를 또 호출하게 된다)
        try {
            handlerFor(job.type()).handle(job.payloadJson());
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
            return true;
        } catch (Exception e) {
            retryOrGiveUp(job, e);
            return true;
        }
        completeOnly(job);
        return true;
    }

    // 핸들러는 이미 성공했으므로 다시 실행하지 않고 같은 시도의 완료 기록만 몇 번 다시 시도한다. (일시적인 DB 오류 대비)
    // 그래도 실패하면 작업은 RUNNING으로 남아 마감 뒤 처리된다. 기본 설정(시도 1번)에서는 FAILED가 되므로
    // 핸들러의 onFailed는 이미 끝난 노트를 실패로 덮어쓰지 않아야 한다.
    private void completeOnly(Job job) {
        for (int attempt = 1; attempt <= COMPLETE_TRIES; attempt++) {
            try {
                jobQueue.complete(job);
                return;
            } catch (Exception e) {
                if (attempt == COMPLETE_TRIES) {
                    log.error("작업은 끝났지만 완료 기록에 실패했다. 마감 뒤 실패로 기록될 수 있다: id={}, type={}, attempts={}",
                            job.id(), job.type(), job.attempts(), e);
                    return;
                }
                log.warn("완료 기록 실패, 다시 시도한다 ({}/{}): id={}", attempt, COMPLETE_TRIES, job.id(), e);
                if (!pause(COMPLETE_RETRY_DELAY_MS * attempt)) {
                    return;
                }
            }
        }
    }

    // 쉬는 중 인터럽트(서버 종료)를 받으면 false
    private boolean pause(long millis) {
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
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
