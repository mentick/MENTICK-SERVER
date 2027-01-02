package com.mentick.api.global.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("mentick.realtime")
public record RealtimeProperties(@NotBlank String wsUrl) {
}
