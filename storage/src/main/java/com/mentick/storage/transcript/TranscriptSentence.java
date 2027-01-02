package com.mentick.storage.transcript;

import com.mentick.storage.global.Tsid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 받아쓰기로 확정된 문장. 시각은 일시정지를 뺀 녹음 시간(밀리초) 기준이다.
@Getter
@Entity
@Table(name = "transcript_sentences")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TranscriptSentence {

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

    @Column(nullable = false, updatable = false)
    private String content;

    public TranscriptSentence(Long noteId, int seq, long startMs, long endMs, String content) {
        this.noteId = noteId;
        this.seq = seq;
        this.startMs = startMs;
        this.endMs = endMs;
        this.content = content;
    }
}
