package com.mentick.api.global.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("mentick.realtime")
public record RealtimeProperties(
        // 환경 변수가 없으면 "${REALTIME_WS_URL}" 글자가 그대로 들어오므로 형식까지 검사한다.
        @NotBlank @Pattern(regexp = "wss?://.+") String wsUrl
) {
}
