package com.mentick.api.global.security;

import com.mentick.api.domain.auth.exception.AuthErrorCode;
import com.mentick.api.domain.user.service.ConsentService;
import com.mentick.common.exception.CustomException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

// 필수 동의를 저장하지 않은 회원은 다른 API를 쓸 수 없다. 제외할 경로는 WebConfig에 있다.
@Component
@RequiredArgsConstructor
public class ConsentInterceptor implements HandlerInterceptor {

    private final ConsentService consentService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod
                && request.getUserPrincipal() instanceof JwtAuthenticationToken authentication
                && consentService.isConsentRequired(Long.valueOf(authentication.getName()))) {
            throw new CustomException(AuthErrorCode.CONSENT_NOT_COMPLETED);
        }
        return true;
    }
}
