package com.mentick.core.usage;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class UsageClockConfig {

    // 다른 기능의 Clock과 섞이지 않게 이름으로 구분하고, 기본 후보에서 뺀다.
    @Bean(defaultCandidate = false)
    Clock usageClock() {
        return Clock.systemUTC();
    }
}
