package com.mentick.core.usage;

import java.time.Instant;

public record UsageBalance(long limitMs, long usedMs, Instant resetAt) {

    public long remainingMs() {
        return limitMs - usedMs;
    }

    public boolean isExhausted() {
        return remainingMs() == 0;
    }
}
