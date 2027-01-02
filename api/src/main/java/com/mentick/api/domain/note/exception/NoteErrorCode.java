package com.mentick.api.domain.note.exception;

import com.mentick.common.exception.ErrorCode;

public enum NoteErrorCode implements ErrorCode {

    NOTE_NOT_FOUND(404, "NOTE_NOT_FOUND", "존재하지 않는 노트입니다."),
    RECORDING_IN_PROGRESS(409, "RECORDING_IN_PROGRESS", "녹음 중인 노트는 삭제할 수 없습니다."),
    // 코드는 같고 안내 문구만 다르다.
    RECORDING_ALREADY_IN_PROGRESS(409, "RECORDING_IN_PROGRESS", "이미 진행 중인 녹음이 있어요."),
    USAGE_LIMIT_EXCEEDED(403, "USAGE_LIMIT_EXCEEDED", "이번 달 녹음 시간을 모두 사용했어요.");

    private final int status;
    private final String code;
    private final String message;

    NoteErrorCode(int status, String code, String message) {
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
