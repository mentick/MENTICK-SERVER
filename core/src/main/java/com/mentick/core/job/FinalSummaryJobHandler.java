package com.mentick.core.job;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// TODO: OpenAI 연결 전까지 더미. 실제 요약과 저장으로 교체한다.
@Slf4j
@Component
public class FinalSummaryJobHandler implements JobHandler {

    @Override
    public JobType type() {
        return JobType.FINAL_SUMMARY;
    }

    @Override
    public void handle(String payloadJson) {
        // payload에는 원문이나 요약이 들어올 수 있으므로 내용을 로그에 남기지 않는다.
        log.info("[더미] 전체 요약 작업 실행");
    }
}
