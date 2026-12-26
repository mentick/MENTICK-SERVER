package com.mentick.api.domain.auth.dto;

import com.mentick.storage.user.ConsentType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ConsentRequest(
        @Schema(description = "동의 항목", example = "TERMS")
        @NotNull(message = "동의 항목을 입력해 주세요.")
        ConsentType kind,

        @Schema(description = "약관 버전", example = "2026-12")
        @NotBlank(message = "약관 버전을 입력해 주세요.")
        @Size(max = 20, message = "약관 버전은 20자 이하여야 합니다.")
        String version
) {
}
