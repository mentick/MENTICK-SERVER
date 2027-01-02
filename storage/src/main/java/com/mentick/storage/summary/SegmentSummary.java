package com.mentick.storage.summary;

import com.mentick.storage.global.Tsid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 녹음 중 3분마다 만드는 구간 요약. seq는 1부터 시작한다. (1번 = 0~3분)
@Getter
@Entity
@Table(name = "segment_summaries")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SegmentSummary {

    @Id
    @Tsid
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long noteId;

    @Column(nullable = false, updatable = false)
    private int seq;

    @Column(nullable = false, updatable = false)
    private long startMs;

    @Column(nullable = false, updatable = false)
    private long endMs;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SegmentStatus status;

    @Column(length = 200)
    private String topic;

    private String content;

    // created_at은 DB 기본값(now())이 채운다.
    @Column(insertable = false, updatable = false)
    private Instant createdAt;

    private SegmentSummary(Long noteId, int seq, long startMs, long endMs, SegmentStatus status,
                           String topic, String content) {
        this.noteId = noteId;
        this.seq = seq;
        this.startMs = startMs;
        this.endMs = endMs;
        this.status = status;
        this.topic = topic;
        this.content = content;
    }

    public static SegmentSummary completed(Long noteId, int seq, long startMs, long endMs,
                                           String topic, String content) {
        return new SegmentSummary(noteId, seq, startMs, endMs, SegmentStatus.COMPLETED, topic, content);
    }

    public static SegmentSummary noSpeech(Long noteId, int seq, long startMs, long endMs) {
        return new SegmentSummary(noteId, seq, startMs, endMs, SegmentStatus.NO_SPEECH, null, null);
    }
}
