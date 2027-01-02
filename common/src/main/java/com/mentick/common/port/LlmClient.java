package com.mentick.common.port;

public interface LlmClient {

    // 녹음 중 3분마다: 바로 앞 구간 요약(없으면 null) + 새 3분 원문 → 이 구간의 요약 {"topic": "...", "content": "..."}
    String updateRollingSummary(String previousSummaryJson, String newTranscript);

    // 녹음 종료 후: 구간 요약 목록(JSON 배열) + 전체 원문("[문장 번호] 문장" 줄바꿈 목록) → 전체 요약
    // {"title": "...", "headline": "...", "points": [{"topic": "...", "content": "..."}], "decisions": ["..."]}
    String createFinalSummary(String rollingSummaryJson, String fullTranscript);

    // 녹음 종료 후: 전체 요약 + 전체 원문 → 할 일. 언급이 없는 값은 null (추정 금지), sourceSeq는 근거 문장 번호
    // {"tasks": [{"content": "...", "assignee": null, "dueDate": "2027-01-05", "dueTime": "15:00", "sourceSeq": 12}]}
    String extractTasks(String finalSummaryJson, String fullTranscript);
}
