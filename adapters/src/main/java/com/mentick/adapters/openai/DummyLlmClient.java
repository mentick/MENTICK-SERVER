package com.mentick.adapters.openai;

import com.mentick.common.port.LlmClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

// TODO: 모델과 API 키가 확정되면(#27) 실제 OpenAI 호출로 교체한다. 그때까지는 고정 응답을 돌려준다.
@Slf4j
@Component
@ConditionalOnProperty(prefix = "mentick.adapters.openai", name = "enabled", havingValue = "true")
public class DummyLlmClient implements LlmClient {

    @Override
    public String updateRollingSummary(String previousSummaryJson, String newTranscript) {
        // 원문은 로그에 남기지 않는다.
        log.info("[더미] 구간 요약 생성");
        return "{\"topic\":\"[더미] 구간 주제\",\"content\":\"[더미] 구간 요약\"}";
    }

    @Override
    public String createFinalSummary(String rollingSummaryJson, String fullTranscript) {
        log.info("[더미] 전체 요약 생성");
        return "{\"title\":\"[더미] 회의 제목\",\"headline\":\"[더미] 한 줄 요약\","
                + "\"points\":[{\"topic\":\"[더미] 주제\",\"content\":\"[더미] 핵심 내용\"}],"
                + "\"decisions\":[\"[더미] 결정 사항\"]}";
    }

    @Override
    public String extractTasks(String finalSummaryJson, String fullTranscript) {
        log.info("[더미] 할 일 추출");
        return "{\"tasks\":[]}";
    }
}
