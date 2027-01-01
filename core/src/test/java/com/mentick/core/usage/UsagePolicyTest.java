package com.mentick.core.usage;

import static org.assertj.core.api.Assertions.assertThat;

import com.mentick.core.usage.UsagePolicy.Period;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class UsagePolicyTest {

    @ParameterizedTest
    @CsvSource({
            // 한국 시간 1월 31일 23:59:59.999 / 2월 1일 0시
            "2027-01-31T14:59:59.999Z, 2026-12-31T15:00:00Z, 2027-01-31T15:00:00Z",
            "2027-01-31T15:00:00Z,     2027-01-31T15:00:00Z, 2027-02-28T15:00:00Z",
            // 연말, 윤년 2월
            "2026-12-31T15:00:00Z,     2026-12-31T15:00:00Z, 2027-01-31T15:00:00Z",
            "2028-02-29T14:59:59Z,     2028-01-31T15:00:00Z, 2028-02-29T15:00:00Z"
    })
    @DisplayName("매월 1일 0시(한국 시간)를 기준으로 기간을 나눈다")
    void periodAt(Instant instant, Instant startedAt, Instant endsAt) {
        assertThat(UsagePolicy.periodAt(instant)).isEqualTo(new Period(startedAt, endsAt));
    }
}
