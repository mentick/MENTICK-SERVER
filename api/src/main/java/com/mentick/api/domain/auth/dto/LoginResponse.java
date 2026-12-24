package com.mentick.api.domain.auth.dto;

import com.mentick.storage.user.AuthProviderType;
import com.mentick.storage.user.User;
import io.swagger.v3.oas.annotations.media.Schema;

public record LoginResponse(
        @Schema(description = "액세스 토큰", example = "eyJhbGciOiJIUzI1NiJ9...")
        String accessToken,

        UserInfo user
) {

    public static LoginResponse of(String accessToken, User user) {
        return new LoginResponse(accessToken, UserInfo.from(user));
    }

    public record UserInfo(
            // JavaScript 숫자는 64비트 정수를 정확히 담지 못해서 문자열로 내려준다.
            @Schema(description = "사용자 ID", example = "843920174635028480")
            String id,

            @Schema(description = "이름", example = "email")
            String name,

            @Schema(description = "이메일", example = "email@gmail.com")
            String email,

            @Schema(description = "가입 방식", example = "EMAIL")
            AuthProviderType provider
    ) {

        static UserInfo from(User user) {
            return new UserInfo(
                    String.valueOf(user.getId()), user.getName(), user.getEmail(), user.getProvider());
        }
    }
}
