package com.mentick.api.domain.auth.exception;

import com.mentick.common.exception.ErrorCode;

public enum AuthErrorCode implements ErrorCode {

    CONSENT_REQUIRED(400, "CONSENT_REQUIRED", "필수 약관에 모두 동의해 주세요."),
    INVALID_CREDENTIALS(401, "INVALID_CREDENTIALS", "이메일 또는 비밀번호가 올바르지 않습니다."),
    // 동의를 저장하기 전에 다른 API를 호출한 경우. 명세에서 위의 400과 같은 code를 쓴다.
    CONSENT_NOT_COMPLETED(403, "CONSENT_REQUIRED", "필수 약관에 동의한 뒤 이용할 수 있습니다."),
    EMAIL_ALREADY_EXISTS(409, "EMAIL_ALREADY_EXISTS", "이미 가입된 이메일입니다."),

    // 구글 로그인 실패. JSON으로 응답하지 않고 code만 이동할 주소의 error 값으로 전달한다.
    OAUTH_CANCELLED(400, "OAUTH_CANCELLED", "구글 로그인을 취소했습니다."),
    OAUTH_EXPIRED(400, "OAUTH_EXPIRED", "로그인 요청이 만료되었거나 올바르지 않습니다. 다시 로그인해 주세요."),
    EMAIL_NOT_VERIFIED(403, "EMAIL_NOT_VERIFIED", "구글 계정의 이메일을 확인할 수 없습니다."),
    WITHDRAWN_USER(403, "WITHDRAWN_USER", "탈퇴한 계정입니다."),
    EMAIL_REGISTERED_WITH_PASSWORD(409, "EMAIL_REGISTERED_WITH_PASSWORD",
            "이메일로 가입된 계정입니다. 이메일로 로그인해 주세요."),
    OAUTH_FAILED(502, "OAUTH_FAILED", "구글 로그인에 실패했습니다. 잠시 후 다시 시도해 주세요.");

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
