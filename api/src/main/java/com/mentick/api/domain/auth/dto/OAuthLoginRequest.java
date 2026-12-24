package com.mentick.api.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

public record OAuthLoginRequest(
        @Schema(description = "구글에서 받은 인가 코드", example = "4/0AbCD...")
        @NotBlank(message = "인가 코드를 입력해 주세요.")
        String code,

        @Schema(description = "인가 코드를 받은 주소. 구글 콘솔에 등록된 값과 같아야 합니다.",
                example = "http://localhost:5173/login/callback")
        @NotBlank(message = "redirectUri를 입력해 주세요.")
        String redirectUri
) {

    // 로그에 인가 코드가 남지 않게 한다.
    @Override
    public String toString() {
        return "OAuthLoginRequest[redirectUri=" + redirectUri + "]";
    }
}
