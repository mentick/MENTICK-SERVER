package com.mentick.adapters.pgjob;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("mentick.adapters.pgjob")
public record PgJobProperties(
        // 한 번 등록(또는 재요청)할 때 서버가 실행하는 최대 횟수. 이미 등록된 작업은 바뀌지 않는다.
        // 기획 확정(2027-01-02): 재시도는 서버 자동이 아니라 사용자가 '다시 시도'를 누를 때만 하고, 총 4번(최초 1 + 재시도 3)이다.
        // 그래서 기본값은 1이다. 총 4번 제한은 notes의 재시도 횟수가 맡는다. (자동 재시도가 필요해지면 이 값을 올린다)
        @DefaultValue("1") int maxAttempts,
        // 꺼낸 작업의 실행 마감(초). 이 시간이 지나도 RUNNING이면 멈춘 것으로 보고 되살린다.
        @DefaultValue("300") int leaseSeconds,
        // 실패 후 다음 실행까지 기다리는 시간(초)
        @DefaultValue("30") int retryDelaySeconds
) {
}
