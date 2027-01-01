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
        log.info("[더미] 전체 요약 작업 실행: {}", payloadJson);
    }
}
