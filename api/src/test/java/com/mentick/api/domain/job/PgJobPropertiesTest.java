package com.mentick.api.domain.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.mentick.adapters.pgjob.PgJobProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class PgJobPropertiesTest {

    @Test
    @DisplayName("설정이 없으면 서버는 작업을 한 번만 실행한다 (재시도는 사용자가 다시 요청할 때만)")
    void defaultsToSingleAttempt() {
        PgJobProperties properties = new Binder(new MapConfigurationPropertySource())
                .bindOrCreate("mentick.adapters.pgjob", PgJobProperties.class);

        assertThat(properties.maxAttempts()).isEqualTo(1);
    }
}
