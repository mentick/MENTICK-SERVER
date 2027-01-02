package com.mentick.api.domain.note.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record StartRecordingResponse(
        String noteId,
        String title,
        @Schema(description = "실시간 서버 웹소켓 주소")
        String wsUrl,
        @Schema(description = "실시간 서버 입장권. 5분 안에 한 번만 쓸 수 있다.")
        String ticket,
        @Schema(description = "이번 녹음에서 쓸 수 있는 시간(ms)")
        long remainingMs
) {
}
