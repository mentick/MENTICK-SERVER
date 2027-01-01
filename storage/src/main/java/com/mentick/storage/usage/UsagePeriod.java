package com.mentick.storage.usage;

import com.mentick.storage.global.BaseTimeEntity;
import com.mentick.storage.global.Tsid;
import com.mentick.storage.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
@Table(name = "usage_periods")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UsagePeriod extends BaseTimeEntity {

    @Id
    @Tsid
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private Instant startedAt;

    @Column(nullable = false)
    private Instant endsAt;

    @Column(nullable = false)
    private long limitMs;

    @Column(nullable = false)
    private long usedMs;

    public UsagePeriod(User user, Instant startedAt, Instant endsAt, long limitMs) {
        this.user = user;
        this.startedAt = startedAt;
        this.endsAt = endsAt;
        this.limitMs = limitMs;
    }

    public long charge(long requestedMs) {
        long chargedMs = Math.min(requestedMs, limitMs - usedMs);
        usedMs += chargedMs;
        return chargedMs;
    }
}
