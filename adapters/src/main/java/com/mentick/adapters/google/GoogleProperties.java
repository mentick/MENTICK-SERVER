package com.mentick.adapters.google;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("mentick.adapters.google")
public record GoogleProperties(
        String clientId,
        String clientSecret,
        @DefaultValue("https://oauth2.googleapis.com/token") String tokenUri,
        @DefaultValue("https://openidconnect.googleapis.com/v1/userinfo") String userInfoUri
) {

    // 로그에 시크릿이 남지 않게 한다.
    @Override
    public String toString() {
        return "GoogleProperties[clientId=" + clientId + "]";
    }
}
