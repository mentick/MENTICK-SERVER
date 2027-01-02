package com.mentick.storage.usage;

import com.mentick.storage.global.BaseTimeEntity;
import com.mentick.storage.global.Tsid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "recording_usages")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecordingUsage extends BaseTimeEntity {

    @Id
    @Tsid
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long noteId;

    // 녹음을 시작한 달. 자정을 넘겨도 바뀌지 않는다.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usage_period_id", nullable = false, updatable = false)
    private UsagePeriod period;

    @Column(nullable = false)
    private long chargedMs;

    public RecordingUsage(Long noteId, UsagePeriod period) {
        this.noteId = noteId;
        this.period = period;
    }

    public void chargeUpTo(long totalReceivedMs) {
        if (totalReceivedMs > chargedMs) {
            chargedMs += period.charge(totalReceivedMs - chargedMs);
        }
    }
}
