package com.mentick.api.domain.user.dto;

import com.mentick.storage.user.ConsentType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import java.util.List;

public record SaveConsentsRequest(
        @Schema(description = "동의한 항목. 셋 다 필수", example = "[\"TERMS\", \"PRIVACY\", \"RECORDING_CONSENT\"]")
        List<ConsentType> consents,

        @Schema(description = "약관 버전", example = "2026-12")
        @NotBlank(message = "약관 버전을 입력해 주세요.")
        String termsVersion
) {
}
