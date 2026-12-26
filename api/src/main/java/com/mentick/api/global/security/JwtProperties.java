package com.mentick.api.global.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("mentick.jwt")
public record JwtProperties(String secret, Duration accessTokenExpiration) {
}
