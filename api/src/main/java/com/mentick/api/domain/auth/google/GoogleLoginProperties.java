package com.mentick.api.domain.auth.google;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;

@ConfigurationProperties("mentick.auth.google")
public record GoogleLoginProperties(
        String clientId,
        String clientSecret,
        @DefaultValue("https://accounts.google.com") String issuerUri,
        @DefaultValue("https://accounts.google.com/o/oauth2/v2/auth") String authorizationUri,
        @DefaultValue("https://oauth2.googleapis.com/token") String tokenUri,
        @DefaultValue("https://www.googleapis.com/oauth2/v3/certs") String jwkSetUri
) {

    public boolean isConfigured() {
        return StringUtils.hasText(clientId) && StringUtils.hasText(clientSecret);
    }

    // 로그에 시크릿이 남지 않게 한다.
    @Override
    public String toString() {
        return "GoogleLoginProperties[clientId=" + clientId + "]";
    }
}
