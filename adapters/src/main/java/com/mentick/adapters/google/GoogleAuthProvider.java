package com.mentick.adapters.google;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.common.port.AuthProvider;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Slf4j
@Component
@EnableConfigurationProperties(GoogleProperties.class)
@ConditionalOnProperty(prefix = "mentick.adapters.google", name = "enabled", havingValue = "true")
public class GoogleAuthProvider implements AuthProvider {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    // 요청으로 받은 code나 redirectUri가 잘못됐을 때 구글이 주는 에러. 나머지는 서버 설정이나 구글 장애다.
    private static final Set<String> INVALID_CODE_ERRORS = Set.of("invalid_grant", "redirect_uri_mismatch");

    private final GoogleProperties properties;
    private final RestClient restClient;

    public GoogleAuthProvider(GoogleProperties properties) {
        this.properties = properties;
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        requestFactory.setReadTimeout(READ_TIMEOUT);
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    @Override
    public Optional<ExternalUser> authenticate(String code, String redirectUri) {
        if (!StringUtils.hasText(properties.clientId()) || !StringUtils.hasText(properties.clientSecret())) {
            log.error("GOOGLE_CLIENT_ID 또는 GOOGLE_CLIENT_SECRET이 비어 있습니다.");
            throw new CustomException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
        try {
            return fetchAccessToken(code, redirectUri).map(this::fetchUser);
        } catch (RestClientException e) {
            // 예외 메시지에는 구글 응답 본문이 들어 있을 수 있어 종류만 남긴다.
            log.error("Google login failed: type={}", e.getClass().getSimpleName());
            throw new CustomException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
    }

    // 인가 코드 -> 구글 액세스 토큰
    private Optional<String> fetchAccessToken(String code, String redirectUri) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("code", code);
        form.add("client_id", properties.clientId());
        form.add("client_secret", properties.clientSecret());
        form.add("redirect_uri", redirectUri);
        form.add("grant_type", "authorization_code");
        try {
            TokenResponse response = restClient.post()
                    .uri(properties.tokenUri())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(TokenResponse.class);
            if (response == null || response.accessToken() == null) {
                throw new RestClientException("Google token response has no access_token");
            }
            return Optional.of(response.accessToken());
        } catch (RestClientResponseException e) {
            String error = errorOf(e);
            log.warn("Google token request rejected: status={}, error={}", e.getStatusCode().value(), error);
            if (INVALID_CODE_ERRORS.contains(error)) {
                return Optional.empty();
            }
            throw e;
        }
    }

    // 구글 액세스 토큰 -> 사용자 정보
    private ExternalUser fetchUser(String accessToken) {
        UserInfoResponse user = restClient.get()
                .uri(properties.userInfoUri())
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .body(UserInfoResponse.class);
        if (user == null || user.sub() == null) {
            throw new RestClientException("Google userinfo response has no sub");
        }
        // 인증되지 않은 이메일을 받으면 남의 이메일로 계정을 먼저 만들 수 있다.
        if (user.email() == null || !Boolean.TRUE.equals(user.emailVerified())) {
            throw new CustomException(CommonErrorCode.INVALID_REQUEST, "구글 계정의 이메일을 확인할 수 없습니다.");
        }
        return new ExternalUser(user.sub(), user.email(), user.name());
    }

    private static String errorOf(RestClientResponseException e) {
        try {
            ErrorResponse response = e.getResponseBodyAs(ErrorResponse.class);
            return response == null || response.error() == null ? "unknown" : response.error();
        } catch (RuntimeException ignored) {
            // JSON이 아닌 에러 응답
            return "unknown";
        }
    }

    private record TokenResponse(@JsonProperty("access_token") String accessToken) {
    }

    private record UserInfoResponse(
            String sub, String email, @JsonProperty("email_verified") Boolean emailVerified, String name) {
    }

    private record ErrorResponse(String error) {
    }
}
