package com.mentick.api.domain.note.dto;

import com.mentick.storage.note.Note;
import com.mentick.storage.note.SummaryStatus;
import com.mentick.storage.note.TranscriptStatus;

public enum NoteStatus {
    RECORDING,
    PROCESSING,
    COMPLETED,
    FAILED;

    public static NoteStatus from(Note note) {
        if (note.isRecording()) {
            return RECORDING;
        }
        // 말소리가 없는 녹음은 요약을 만들지 않으므로 완료로 본다.
        if (note.getTranscriptStatus() == TranscriptStatus.NO_SPEECH) {
            return COMPLETED;
        }
        if (note.getTranscriptStatus() == TranscriptStatus.FAILED || note.getSummaryStatus() == SummaryStatus.FAILED) {
            return FAILED;
        }
        return note.getSummaryStatus() == SummaryStatus.COMPLETED ? COMPLETED : PROCESSING;
    }
}
