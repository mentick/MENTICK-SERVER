package com.mentick.api.domain.auth.dto;

import com.mentick.storage.user.AuthProviderType;
import com.mentick.storage.user.User;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

public record LoginResponse(
        @Schema(description = "액세스 토큰", example = "eyJhbGciOiJIUzI1NiJ9...")
        String accessToken,

        UserInfo user
) {

    public static LoginResponse of(String accessToken, User user) {
        return new LoginResponse(accessToken,
                new UserInfo(user.getId(), user.getName(), user.getEmail(), user.getProvider()));
    }

    public record UserInfo(
            UUID id,

            @Schema(description = "이름", example = "email")
            String name,

            @Schema(description = "이메일", example = "email@gmail.com")
            String email,

            @Schema(description = "가입 방식", example = "EMAIL")
            AuthProviderType provider
    ) {
    }
}
