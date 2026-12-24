package com.mentick.api.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record SignupRequest(
        @Schema(description = "이메일 (로그인 아이디)", example = "email@gmail.com")
        @NotBlank(message = "이메일을 입력해 주세요.")
        @Email(message = "이메일 형식이 올바르지 않습니다.")
        @Size(max = 255, message = "이메일은 255자 이하여야 합니다.")
        String email,

        @Schema(description = "비밀번호 (8~20자)", example = "password123")
        @NotBlank(message = "비밀번호를 입력해 주세요.")
        @Size(min = 8, max = 20, message = "비밀번호는 8자 이상 20자 이하여야 합니다.")
        String password,

        @Schema(description = "비밀번호 확인", example = "password123")
        @NotBlank(message = "비밀번호 확인을 입력해 주세요.")
        String passwordConfirm,

        @Schema(description = "동의 목록. TERMS, PRIVACY, RECORDING_CONSENT 모두 필수", example = """
                [
                  {"kind": "TERMS", "version": "2026-12"},
                  {"kind": "PRIVACY", "version": "2026-12"},
                  {"kind": "RECORDING_CONSENT", "version": "2026-12"}
                ]""")
        List<@NotNull(message = "동의 항목을 입력해 주세요.") @Valid ConsentRequest> consents
) {

    // 로그에 비밀번호가 남지 않게 한다.
    @Override
    public String toString() {
        return "SignupRequest[consents=" + consents + "]";
    }
}
