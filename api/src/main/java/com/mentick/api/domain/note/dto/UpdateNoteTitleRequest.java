package com.mentick.api.domain.note.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateNoteTitleRequest(
        @Schema(description = "새 제목. 1~100자", example = "1차 출시 회의")
        @NotBlank(message = "제목을 입력해 주세요.")
        @Size(max = 100, message = "제목은 100자까지 입력할 수 있습니다.")
        // PostgreSQL은 NUL 문자를 저장할 수 없다.
        @Pattern(regexp = "[^\\x00]*", message = "사용할 수 없는 문자가 있습니다.")
        String title
) {

    // 앞뒤 공백을 뺀 제목으로 길이를 검증한다.
    public UpdateNoteTitleRequest {
        title = title == null ? null : title.strip();
    }
}
