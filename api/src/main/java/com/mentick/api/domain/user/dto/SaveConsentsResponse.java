package com.mentick.api.domain.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record SaveConsentsResponse(
        @Schema(description = "필수 동의가 더 필요한지. false면 다른 API를 쓸 수 있습니다.", example = "false")
        boolean consentRequired
) {
}
