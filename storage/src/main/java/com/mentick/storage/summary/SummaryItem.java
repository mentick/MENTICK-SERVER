package com.mentick.storage.summary;

import com.mentick.storage.global.BaseTimeEntity;
import com.mentick.storage.global.Tsid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 전체 요약의 한 항목: 한 줄 요약, 주제별 핵심 내용, 결정 사항. version은 DB 기본값이 채운다. (수정 기능 #33에서 매핑)
@Getter
@Entity
@Table(name = "summary_items")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SummaryItem extends BaseTimeEntity {

    @Id
    @Tsid
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long noteId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SummaryKind kind;

    @Column(length = 200)
    private String topic;

    // 화면에 보이는 순서. 종류마다 1부터 센다.
    @Column(nullable = false)
    private int position;

    @Column(nullable = false)
    private String content;

    public SummaryItem(Long noteId, SummaryKind kind, String topic, int position, String content) {
        this.noteId = noteId;
        this.kind = kind;
        this.topic = topic;
        this.position = position;
        this.content = content;
    }
}
