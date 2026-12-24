package com.mentick.api.domain.auth.dto;

import com.mentick.storage.user.AuthProviderType;
import io.swagger.v3.oas.annotations.media.Schema;

public record EmailAlreadyExistsResponse(
        @Schema(description = "이미 가입된 방식", example = "GOOGLE")
        AuthProviderType provider
) {
}
