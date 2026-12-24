package com.mentick.api.domain.auth.exception;

import com.mentick.common.exception.ErrorCode;

public enum AuthErrorCode implements ErrorCode {

    CONSENT_REQUIRED(400, "CONSENT_REQUIRED", "필수 약관에 모두 동의해 주세요."),
    INVALID_CREDENTIALS(401, "INVALID_CREDENTIALS", "이메일 또는 비밀번호가 올바르지 않습니다."),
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
