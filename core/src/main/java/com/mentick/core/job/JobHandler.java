package com.mentick.core.job;

public interface JobHandler {

    JobType type();

    // 예외를 던지면 워커가 작업을 실패로 기록한다.
    void handle(String payloadJson);

    // 더 이상 재시도하지 않고 최종 실패로 끝났을 때만 불린다. (시도를 다 썼거나, 재시도해도 소용없는 오류이거나,
    // 서버가 죽어 마감이 지난 뒤 시도도 다 쓴 경우) 여기서 노트를 "실패"로 바꿔 화면이 계속 "처리 중"으로 남지 않게 한다.
    default void onFailed(String payloadJson) {
    }
}
