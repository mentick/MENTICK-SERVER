package com.mentick.api.domain.note.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record StartRecordingResponse(
        @Schema(description = "노트 ID", example = "1")
        String noteId,
        @Schema(description = "날짜로 만든 기본 제목", example = "1월 3일 녹음")
        String title,
        @Schema(description = "실시간 서버 웹소켓 주소", example = "ws://localhost:8081/ws/recording")
        String wsUrl,
        @Schema(description = "실시간 서버 입장권. 5분 안에 한 번만 쓸 수 있다.", example = "tk_3q2-7wE9...")
        String ticket,
        @Schema(description = "이번 녹음에서 쓸 수 있는 시간(ms)", example = "10800000")
        long remainingMs
) {
}
