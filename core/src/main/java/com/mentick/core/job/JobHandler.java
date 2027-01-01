package com.mentick.core.job;

public interface JobHandler {

    JobType type();

    // 예외를 던지면 워커가 작업을 실패로 기록한다.
    void handle(String payloadJson);
}
