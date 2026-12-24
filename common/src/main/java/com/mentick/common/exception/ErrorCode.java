package com.mentick.common.exception;

public interface ErrorCode {

    int status();
    String code();
    String message();

    default boolean retryable() {
        return false;
    }
}
