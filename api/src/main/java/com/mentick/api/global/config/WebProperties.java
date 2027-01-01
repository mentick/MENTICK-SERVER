package com.mentick.api.global.config;

import com.mentick.common.exception.ErrorCode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.util.UriComponentsBuilder;

// 이동할 주소를 요청 값으로 받으면 다른 사이트로 보내는 데 악용될 수 있어 설정으로만 정한다.
@Validated
@ConfigurationProperties("mentick.web")
public record WebProperties(
        @NotBlank String baseUrl,
        @NotBlank String startPath,
        @NotBlank String consentPath,
        @NotBlank String notesPath,
        @NotEmpty List<String> allowedOrigins,
        String csrfCookieDomain
) {

    public String consentUrl() {
        return url(consentPath).toUriString();
    }

    public String notesUrl() {
        return url(notesPath).toUriString();
    }

    public String loginFailedUrl(ErrorCode errorCode) {
        return url(startPath).queryParam("error", errorCode.code()).toUriString();
    }

    private UriComponentsBuilder url(String path) {
        return UriComponentsBuilder.fromUriString(baseUrl).path(path);
    }
}
