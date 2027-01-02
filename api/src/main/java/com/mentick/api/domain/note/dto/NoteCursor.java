package com.mentick.api.domain.note.dto;

import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.storage.note.Note;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Base64;

// 기준 노트가 삭제돼도 다음 페이지를 조회할 수 있도록 녹음 시각도 담는다.
public record NoteCursor(Instant recordedAt, Long id) {

    private static final String SEPARATOR = "_";

    public static NoteCursor from(Note note) {
        return new NoteCursor(note.getRecordedAt(), note.getId());
    }

    public static NoteCursor decode(String value) {
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8).split(SEPARATOR);
            if (parts.length == 2) {
                return new NoteCursor(Instant.parse(parts[0]), Long.valueOf(parts[1]));
            }
        } catch (IllegalArgumentException | DateTimeException ignored) {
        }
        throw new CustomException(CommonErrorCode.INVALID_REQUEST, "cursor: 올바르지 않은 값입니다.");
    }

    public String encode() {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((recordedAt + SEPARATOR + id).getBytes(StandardCharsets.UTF_8));
    }
}
