package com.mentick.common.port;

public interface LlmClient {

    // 녹음 중 3분마다: 지난 요약 + 새 3분 원문 → 갱신된 누적 요약
    String updateRollingSummary(String previousSummaryJson, String newTranscript);

    // 녹음 종료 후: 누적 요약 + 전체 원문 → 전체 요약(한 줄 요약, 주제별 내용, 결정 사항)
    String createFinalSummary(String rollingSummaryJson, String fullTranscript);

    // 녹음 종료 후: 할 일(내용, 담당자, 기한, 근거 문장)
    String extractTasks(String finalSummaryJson, String fullTranscript);
}
