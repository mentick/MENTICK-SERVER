package com.mentick.api.global.config;

import com.mentick.api.domain.auth.google.GoogleLoginConfigurer;
import com.mentick.api.global.security.SecurityErrorHandler;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(WebProperties.class)
public class SecurityConfig {

    private static final String CSRF_HEADER = "X-XSRF-TOKEN";
    private static final String LOGOUT_PATH = "/api/v1/auth/logout";
    private static final String[] PUBLIC_PATHS = {
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/v3/api-docs/**",
            "/actuator/health",
            "/api/v1/auth/**"
    };

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http, SecurityErrorHandler errorHandler, CsrfTokenRepository csrfTokenRepository,
            CorsConfigurationSource corsConfigurationSource, GoogleLoginConfigurer googleLogin) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                // spa()가 토큰 저장소를 기본값으로 바꾸므로 csrfTokenRepository()는 그 뒤에 호출해야 한다.
                .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokenRepository))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                // 로그인하지 않은 요청에는 세션을 만들지 않는다.
                .requestCache(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(LOGOUT_PATH).authenticated()
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler));
        googleLogin.configure(http);
        return http.build();
    }

    // 웹이 쿠키의 토큰을 읽어 헤더로 보내야 하므로 HttpOnly를 켜면 안 된다.
    @Bean
    public CsrfTokenRepository csrfTokenRepository(
            WebProperties webProperties, @Value("${server.servlet.session.cookie.secure}") boolean secure) {
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setHeaderName(CSRF_HEADER);
        repository.setCookieCustomizer(cookie -> {
            cookie.secure(secure).sameSite("Lax");
            if (StringUtils.hasText(webProperties.csrfCookieDomain())) {
                cookie.domain(webProperties.csrfCookieDomain());
            }
        });
        return repository;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(WebProperties webProperties) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(webProperties.allowedOrigins());
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        configuration.setAllowedHeaders(List.of(HttpHeaders.CONTENT_TYPE, CSRF_HEADER));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(Duration.ofHours(1));
        // 허용 주소에 *가 있으면 요청을 받을 때가 아니라 서버를 켤 때 실패하게 한다.
        configuration.validateAllowCredentials();

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
