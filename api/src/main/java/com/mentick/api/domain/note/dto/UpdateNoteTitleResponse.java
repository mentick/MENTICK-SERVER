package com.mentick.api.domain.note.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record UpdateNoteTitleResponse(
        @Schema(description = "노트 ID", example = "1")
        String id,
        @Schema(description = "바뀐 제목", example = "1차 출시 회의")
        String title
) {
}
