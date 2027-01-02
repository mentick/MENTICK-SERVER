package com.mentick.api.domain.note.dto;

import com.mentick.api.global.util.SeoulTime;
import com.mentick.storage.note.Note;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;
import java.util.List;

public record NoteListResponse(
        List<NoteItem> notes,

        @Schema(description = "다음 페이지 커서. 마지막 페이지면 null", nullable = true)
        String nextCursor
) {

    public record NoteItem(
            @Schema(description = "노트 ID", example = "1")
            String id,
            @Schema(description = "제목", example = "출시 범위 회의")
            String title,
            @Schema(description = "녹음 날짜", example = "2026-12-26T14:00:00+09:00")
            OffsetDateTime recordedAt,
            @Schema(description = "녹음 시간(밀리초)", example = "1800000")
            long durationMs,
            NoteStatus status
    ) {

        public static NoteItem from(Note note) {
            return new NoteItem(note.getId().toString(), note.getTitle(), SeoulTime.from(note.getRecordedAt()),
                    note.getDurationMs(), NoteStatus.from(note));
        }
    }
}
