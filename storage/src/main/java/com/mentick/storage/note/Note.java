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

    @Id
    @Tsid
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 100)
    private String title;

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

    // 일시정지 시간은 제외한다.
    @Column(nullable = false)
    private long durationMs;

    @Column(nullable = false)
    private Instant recordedAt;

    public boolean isRecording() {
        return recordingState != RecordingState.STOPPED;
    }
}
