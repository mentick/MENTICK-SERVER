package com.mentick.api.global.util;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;

public final class SeoulTime {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private SeoulTime() {
    }

    public static OffsetDateTime from(Instant instant) {
        return instant.atZone(SEOUL).toOffsetDateTime();
    }
}
