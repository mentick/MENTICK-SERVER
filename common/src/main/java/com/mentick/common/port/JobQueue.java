package com.mentick.common.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JobQueue {

    // 작업을 등록한다. 같은 (type, idempotencyKey)가 이미 있으면 새로 만들지 않고 기존 작업 정보를 돌려준다.
    // 기존 작업이 FAILED이면 PENDING으로 되돌려 다시 실행 대기열에 올린다.
    EnqueueResult enqueue(String type, String idempotencyKey, String payloadJson);

    // 실행할 차례인 작업 하나를 RUNNING으로 바꿔서 꺼낸다. 없으면 빈 값.
    Optional<Job> poll();

    // poll로 받은 그 시도(job.attempts)가 아직 유효할 때만 반영한다.
    // 실행 마감이 지나 다른 워커가 같은 작업을 다시 가져갔다면, 늦게 끝난 옛 시도의 결과는 무시한다.
    void complete(Job job);

    // 시도가 남았으면 PENDING으로 돌리고, 다 썼으면 FAILED로 끝낸다.
    // 이번 호출로 최종 실패(FAILED)가 됐으면 true. 재시도 예정이거나 옛 시도의 결과라 무시했으면 false.
    boolean fail(Job job, String error);

    // 다시 실행해도 같은 결과일 오류(잘못된 요청 등)는 시도가 남았어도 바로 FAILED로 끝낸다. 유효한 시도일 때만 반영한다.
    // 이번 호출로 FAILED가 됐으면 true.
    boolean failPermanently(Job job, String error);

    // 실행 마감이 지났고 시도도 다 쓴 RUNNING 작업(서버가 죽은 경우 등)을 FAILED로 바꾸고 그 목록을 돌려준다.
    // 호출한 쪽이 최종 실패 처리(노트 상태 변경 등)를 할 수 있도록, poll과 분리했다.
    List<Job> failExpired();

    enum JobStatus {
        PENDING, RUNNING, COMPLETED, FAILED
    }

    // enqueued: 이번 호출로 실행 대기열에 올라갔는지 (새로 등록했거나 FAILED 작업을 다시 올린 경우).
    //           false면 이미 대기 중이거나 실행 중이거나 완료된 작업이다.
    // 시도 횟수(attempts)는 PRD의 "횟수 노출 금지"에 따라 담지 않는다. 필요해지면 여기에 필드를 추가한다.
    record EnqueueResult(UUID jobId, JobStatus status, boolean enqueued) {
    }

    record Job(UUID id, String type, String payloadJson, int attempts) {
    }
}
