package com.mentick.adapters.pgjob;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("mentick.adapters.pgjob")
public record PgJobProperties(
        // 작업을 등록할 때 jobs.max_attempts에 저장하는 값(최초 실행 포함 최대 실행 횟수). 이미 등록된 작업은 바뀌지 않는다.
        // 피그마 M05-2 메모("처음 1번 + 재시도 3번")를 따라 4로 두었다. 기획 확정 전까지 설정값으로 둔다.
        // (자동 재시도인지, 사용자 '다시 시도' 버튼인지도 미결)
        @DefaultValue("4") int maxAttempts,
        // 꺼낸 작업의 실행 마감(초). 이 시간이 지나도 RUNNING이면 멈춘 것으로 보고 되살린다.
        @DefaultValue("300") int leaseSeconds,
        // 실패 후 다음 실행까지 기다리는 시간(초)
        @DefaultValue("30") int retryDelaySeconds
) {
}
