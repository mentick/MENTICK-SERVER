package com.mentick.api.domain.auth.exception;

import com.mentick.common.exception.ErrorCode;

public enum AuthErrorCode implements ErrorCode {

    CONSENT_REQUIRED(400, "CONSENT_REQUIRED", "필수 약관에 모두 동의해 주세요."),
    INVALID_OAUTH_CODE(400, "INVALID_OAUTH_CODE", "소셜 로그인 인증이 만료되었거나 올바르지 않습니다. 다시 로그인해 주세요."),
    UNSUPPORTED_PROVIDER(400, "UNSUPPORTED_PROVIDER", "지원하지 않는 소셜 로그인입니다."),
    INVALID_CREDENTIALS(401, "INVALID_CREDENTIALS", "이메일 또는 비밀번호가 올바르지 않습니다."),
    // 동의를 저장하기 전에 다른 API를 호출한 경우. 명세에서 위의 400과 같은 code를 쓴다.
    CONSENT_NOT_COMPLETED(403, "CONSENT_REQUIRED", "필수 약관에 동의한 뒤 이용할 수 있습니다."),
    EMAIL_REGISTERED_WITH_PASSWORD(409, "EMAIL_REGISTERED_WITH_PASSWORD",
            "이메일로 가입된 계정입니다. 이메일로 로그인해 주세요."),
    EMAIL_ALREADY_EXISTS(409, "EMAIL_ALREADY_EXISTS", "이미 가입된 이메일입니다.");

    private final int status;
    private final String code;
    private final String message;

    AuthErrorCode(int status, String code, String message) {
        this.status = status;
        this.code = code;
        this.message = message;
    }

    @Override
    public int status() {
        return status;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String message() {
        return message;
    }
}
