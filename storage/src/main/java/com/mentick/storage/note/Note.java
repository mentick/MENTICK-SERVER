package com.mentick.storage.note;

import com.mentick.storage.global.BaseTimeEntity;
import com.mentick.storage.global.Tsid;
import com.mentick.storage.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "notes")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Note extends BaseTimeEntity {

    // 첫 실패는 세지 않고, 원문과 요약을 따로 센다.
    private static final int MAX_RETRY_COUNT = 3;

    @Id
    @Tsid
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 100)
    private String title;

    // true면 AI가 만든 제목으로 덮어쓰지 않는다.
    @Column(nullable = false)
    private boolean titleEdited;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RecordingState recordingState;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TranscriptStatus transcriptStatus;

    // 할 일 추출까지 포함한 상태
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SummaryStatus summaryStatus;

    @Column(nullable = false)
    private short transcriptRetryCount;

    @Column(nullable = false)
    private short summaryRetryCount;

    // 일시정지 시간은 제외한다.
    @Column(nullable = false)
    private long durationMs;

    @Column(nullable = false)
    private Instant recordedAt;

    // 합친 녹음 파일의 S3 위치
    @Column(length = 500)
    private String audioKey;

    public static Note startRecording(User user, String title, Instant recordedAt) {
        Note note = new Note();
        note.user = user;
        note.title = title;
        note.recordingState = RecordingState.RECORDING;
        note.transcriptStatus = TranscriptStatus.WAITING;
        note.summaryStatus = SummaryStatus.WAITING;
        note.recordedAt = recordedAt;
        return note;
    }

    public boolean isRecording() {
        return recordingState != RecordingState.STOPPED;
    }

    public boolean isRetrying() {
        return (transcriptStatus == TranscriptStatus.PROCESSING && transcriptRetryCount > 0)
                || (summaryStatus == SummaryStatus.PROCESSING && summaryRetryCount > 0);
    }

    public boolean isRetryable() {
        if (transcriptStatus == TranscriptStatus.FAILED) {
            return transcriptRetryCount < MAX_RETRY_COUNT;
        }
        return summaryStatus == SummaryStatus.FAILED && summaryRetryCount < MAX_RETRY_COUNT;
    }
}
