package com.mentick.api.domain.auth.google;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(GoogleLoginProperties.class)
@RequiredArgsConstructor
public class GoogleLoginConfigurer {

    private static final String REGISTRATION_ID = "google";
    private static final String BASE_PATH = "/api/v1/auth/oauth";
    private static final String CALLBACK_PATH = BASE_PATH + "/google/callback";

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    private final GoogleLoginProperties properties;
    private final GoogleLoginHandler loginHandler;

    public void configure(HttpSecurity http) throws Exception {
        if (!properties.isConfigured()) {
            return;
        }
        http.oauth2Login(oauth2 -> oauth2
                .clientRegistrationRepository(new InMemoryClientRegistrationRepository(clientRegistration()))
                .authorizedClientRepository(new DiscardingAuthorizedClientRepository())
                .authorizationEndpoint(endpoint -> endpoint.baseUri(BASE_PATH))
                .loginProcessingUrl(CALLBACK_PATH)
                .tokenEndpoint(endpoint -> endpoint.accessTokenResponseClient(tokenClient()))
                .successHandler(loginHandler)
                .failureHandler(loginHandler)
                .addObjectPostProcessor(sessionIssuedByHandler()));
    }

    // 기본 팩토리는 로그인할 때마다 디코더를 새로 만들어 구글 공개 키를 다시 받아 오므로, 만든 디코더를 재사용한다.
    @Bean
    JwtDecoderFactory<ClientRegistration> googleIdTokenDecoderFactory() {
        OidcIdTokenDecoderFactory factory = new OidcIdTokenDecoderFactory();
        Map<String, JwtDecoder> decoders = new ConcurrentHashMap<>();
        return registration -> decoders.computeIfAbsent(
                registration.getRegistrationId(), id -> factory.createDecoder(registration));
    }

    private ClientRegistration clientRegistration() {
        return CommonOAuth2Provider.GOOGLE.getBuilder(REGISTRATION_ID)
                .clientId(properties.clientId())
                .clientSecret(properties.clientSecret())
                .redirectUri("{baseUrl}" + CALLBACK_PATH)
                .scope("openid", "email", "profile")
                .issuerUri(properties.issuerUri())
                .authorizationUri(properties.authorizationUri())
                .tokenUri(properties.tokenUri())
                .jwkSetUri(properties.jwkSetUri())
                // 이메일과 이름은 ID 토큰에 있으므로 사용자 정보 API를 부르지 않는다.
                .userInfoUri(null)
                .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
                .build();
    }

    // 시간 제한을 넣으려고 RestClient를 바꾸면 기본 변환기와 에러 처리가 빠지므로 직접 다시 넣는다.
    private static RestClientAuthorizationCodeTokenResponseClient tokenClient() {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        requestFactory.setReadTimeout(READ_TIMEOUT);
        OAuth2ErrorResponseErrorHandler errorHandler = new OAuth2ErrorResponseErrorHandler();

        RestClientAuthorizationCodeTokenResponseClient client = new RestClientAuthorizationCodeTokenResponseClient();
        client.setRestClient(RestClient.builder()
                .requestFactory(requestFactory)
                .configureMessageConverters(converters -> converters
                        .addCustomConverter(new FormHttpMessageConverter())
                        .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) ->
                        errorHandler.handleError(request.getURI(), request.getMethod(), response))
                .build());
        return client;
    }

    // 필터가 회원 확인 전에 구글 사용자 정보를 세션에 저장하지 않게 한다. 세션은 GoogleLoginHandler가 발급한다.
    private static ObjectPostProcessor<OAuth2LoginAuthenticationFilter> sessionIssuedByHandler() {
        return new ObjectPostProcessor<>() {
            @Override
            public <O extends OAuth2LoginAuthenticationFilter> O postProcess(O filter) {
                filter.setSecurityContextRepository(new NullSecurityContextRepository());
                filter.setSessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy());
                return filter;
            }
        };
    }
}
