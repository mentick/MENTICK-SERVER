package com.mentick.common.exception;

public class CustomException extends RuntimeException {

    private final ErrorCode errorCode;
    private final transient Object data;

    public CustomException(ErrorCode errorCode) {
        this(errorCode, errorCode.message(), null);
    }

    public CustomException(ErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    // 실패 응답의 data에 값을 함께 내려줘야 할 때 사용한다.
    public CustomException(ErrorCode errorCode, String message, Object data) {
        super(message);
        this.errorCode = errorCode;
        this.data = data;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Object getData() {
        return data;
    }
}
