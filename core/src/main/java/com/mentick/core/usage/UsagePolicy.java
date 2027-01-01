package com.mentick.core.usage;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;

// 무료 한도와 초기화 기준. 시각은 UTC로 저장하고, 한국 시간은 달을 나눌 때만 쓴다.
final class UsagePolicy {

    static final long MONTHLY_LIMIT_MS = Duration.ofMinutes(300).toMillis();

    private static final ZoneId RESET_ZONE = ZoneId.of("Asia/Seoul");

    private UsagePolicy() {
    }

    static Period periodAt(Instant instant) {
        YearMonth month = YearMonth.from(instant.atZone(RESET_ZONE));
        return new Period(startOf(month), startOf(month.plusMonths(1)));
    }

    private static Instant startOf(YearMonth month) {
        return month.atDay(1).atStartOfDay(RESET_ZONE).toInstant();
    }

    record Period(Instant startedAt, Instant endsAt) {
    }
}
