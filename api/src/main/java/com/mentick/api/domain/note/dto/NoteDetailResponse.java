package com.mentick.api.domain.note.dto;

import com.mentick.api.global.util.SeoulTime;
import com.mentick.storage.note.Note;
import com.mentick.storage.note.SummaryStatus;
import com.mentick.storage.note.TranscriptStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record NoteDetailResponse(
        @Schema(description = "노트 ID", example = "1")
        String id,
        @Schema(description = "제목", example = "출시 범위 회의")
        String title,
        NoteStatus status,
        @Schema(description = "녹음 날짜", example = "2026-12-26T14:00:00+09:00")
        OffsetDateTime recordedAt,
        @Schema(description = "녹음 길이(밀리초)", example = "1800000")
        long durationMs,
        Steps steps,
        @Schema(description = "한 줄 요약. 아직 없으면 null", example = "Google 로그인만 먼저 공개해요.", nullable = true)
        String headline,
        @Schema(description = "실패한 단계를 다시 처리하고 있는지", example = "false")
        boolean retrying,
        @Schema(description = "실패한 단계를 다시 시도할 수 있는지. 실패했는데 false면 문의하기를 안내합니다.", example = "false")
        boolean retryable
) {

    public static NoteDetailResponse of(Note note, String headline) {
        return new NoteDetailResponse(note.getId().toString(), note.getTitle(), NoteStatus.from(note),
                SeoulTime.from(note.getRecordedAt()), note.getDurationMs(), Steps.from(note), headline,
                note.isRetrying(), note.isRetryable());
    }

    public record Steps(
            @Schema(description = "녹음 중이면 RECORDING, 끝났으면 COMPLETED", example = "COMPLETED")
            NoteStatus recording,
            @Schema(description = "PROCESSING, COMPLETED, FAILED, NO_SPEECH", example = "COMPLETED")
            TranscriptStatus transcript,
            @Schema(description = "전체 요약과 할 일", example = "COMPLETED")
            SummaryStatus summary
    ) {

        static Steps from(Note note) {
            // API 명세의 원문 단계에는 대기 상태가 없다.
            TranscriptStatus transcript = note.getTranscriptStatus() == TranscriptStatus.WAITING
                    ? TranscriptStatus.PROCESSING : note.getTranscriptStatus();
            return new Steps(note.isRecording() ? NoteStatus.RECORDING : NoteStatus.COMPLETED,
                    transcript, note.getSummaryStatus());
        }
    }
}
