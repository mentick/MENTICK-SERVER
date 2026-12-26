package com.mentick.common.exception;

public enum CommonErrorCode implements ErrorCode {

    INVALID_REQUEST(400, "INVALID_REQUEST", "요청 값이 올바르지 않습니다."),
    UNAUTHORIZED(401, "UNAUTHORIZED", "인증이 필요합니다."),
    FORBIDDEN(403, "FORBIDDEN", "접근 권한이 없습니다."),
    NOT_FOUND(404, "NOT_FOUND", "대상을 찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(405, "METHOD_NOT_ALLOWED", "지원하지 않는 HTTP 메서드입니다."),
    NOT_ACCEPTABLE(406, "NOT_ACCEPTABLE", "지원하지 않는 응답 형식입니다."),
    CONFLICT(409, "CONFLICT", "요청이 현재 상태와 충돌합니다."),
    PAYLOAD_TOO_LARGE(413, "PAYLOAD_TOO_LARGE", "요청 크기가 너무 큽니다."),
    UNSUPPORTED_MEDIA_TYPE(415, "UNSUPPORTED_MEDIA_TYPE", "지원하지 않는 요청 형식입니다."),
    INTERNAL_SERVER_ERROR(500, "INTERNAL_SERVER_ERROR", "서버 오류가 발생했습니다.", true),
    SERVICE_UNAVAILABLE(503, "SERVICE_UNAVAILABLE", "잠시 후 다시 시도해 주세요.", true);

    private final int status;
    private final String code;
    private final String message;
    private final boolean retryable;

    CommonErrorCode(int status, String code, String message) {
        this(status, code, message, false);
    }

    CommonErrorCode(int status, String code, String message, boolean retryable) {
        this.status = status;
        this.code = code;
        this.message = message;
        this.retryable = retryable;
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

    @Override
    public boolean retryable() {
        return retryable;
    }
}
