package com.mentick.api.global.config;

import com.mentick.api.global.security.UserAccessInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
@EnableConfigurationProperties(RealtimeProperties.class)
public class WebConfig implements WebMvcConfigurer {

    private final UserAccessInterceptor userAccessInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 동의 저장은 동의 전에도 호출할 수 있어야 한다. 탈퇴 여부는 ConsentService가 확인한다.
        registry.addInterceptor(userAccessInterceptor)
                .addPathPatterns("/api/v1/**")
                .excludePathPatterns("/api/v1/auth/**", "/api/v1/users/me/consents");
    }
}
