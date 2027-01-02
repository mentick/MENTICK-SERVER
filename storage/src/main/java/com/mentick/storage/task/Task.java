package com.mentick.storage.task;

import com.mentick.storage.global.BaseTimeEntity;
import com.mentick.storage.global.Tsid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.LocalTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 회의에서 뽑은 할 일. 담당자·기한·근거 시각은 언급이 없으면 비워 둔다. (추정하지 않는다)
@Getter
@Entity
@Table(name = "tasks")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Task extends BaseTimeEntity {

    @Id
    @Tsid
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long noteId;

    @Column(nullable = false)
    private String content;

    @Column(name = "assignee_text", length = 100)
    private String assignee;

    private LocalDate dueDate;

    // 기한 날짜가 있을 때만 시간을 둘 수 있다. (DB 제약)
    private LocalTime dueTime;

    // 근거가 된 문장 번호와 그 문장이 시작한 시각
    private Integer sourceSeq;

    private Long sourceStartMs;

    public Task(Long noteId, String content, String assignee, LocalDate dueDate, LocalTime dueTime,
                Integer sourceSeq, Long sourceStartMs) {
        this.noteId = noteId;
        this.content = content;
        this.assignee = assignee;
        this.dueDate = dueDate;
        this.dueTime = dueDate == null ? null : dueTime;
        this.sourceSeq = sourceSeq;
        this.sourceStartMs = sourceStartMs;
    }
}
