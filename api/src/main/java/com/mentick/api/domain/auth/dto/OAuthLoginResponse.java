package com.mentick.api.domain.auth.dto;

import com.mentick.storage.user.User;
import io.swagger.v3.oas.annotations.media.Schema;

public record OAuthLoginResponse(
        @Schema(description = "액세스 토큰", example = "eyJhbGciOiJIUzI1NiJ9...")
        String accessToken,

        @Schema(description = "이번 요청으로 가입했는지", example = "true")
        boolean isNewUser,

        @Schema(description = "필수 동의가 필요한지", example = "true")
        boolean consentRequired,

        LoginResponse.UserInfo user
) {

    public static OAuthLoginResponse of(String accessToken, boolean isNewUser, boolean consentRequired, User user) {
        return new OAuthLoginResponse(accessToken, isNewUser, consentRequired, LoginResponse.UserInfo.from(user));
    }
}
