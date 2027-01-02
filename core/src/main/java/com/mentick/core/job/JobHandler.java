package com.mentick.core.job;

public interface JobHandler {

    JobType type();

    // 예외를 던지면 워커가 작업을 실패로 기록한다.
    // 같은 작업이 두 번 실행될 수 있으므로(실행 마감을 넘긴 경우, 완료 기록에 실패한 경우) 여러 번 실행해도
    // 결과가 한 번만 저장되게 만든다. (예: 노트 기준으로 덮어쓰기, 이미 결과가 있으면 AI 호출 없이 종료)
    void handle(String payloadJson);

    // 더 이상 재시도하지 않고 최종 실패로 끝났을 때만 불린다. (시도를 다 썼거나, 재시도해도 소용없는 오류이거나,
    // 서버가 죽어 마감이 지난 뒤 시도도 다 쓴 경우) 여기서 노트를 "실패"로 바꿔 화면이 계속 "처리 중"으로 남지 않게 한다.
    // 이미 완료된 노트는 실패로 덮어쓰지 않는다. (핸들러는 성공했는데 완료 기록만 실패한 경우에도 불릴 수 있다)
    default void onFailed(String payloadJson) {
    }
}
