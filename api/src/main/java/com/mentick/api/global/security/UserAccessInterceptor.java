package com.mentick.api.global.security;

import com.mentick.api.domain.auth.exception.AuthErrorCode;
import com.mentick.api.domain.user.service.ConsentService;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
@RequiredArgsConstructor
public class UserAccessInterceptor implements HandlerInterceptor {

    private static final String WITHDRAWAL_PATH = "/api/v1/users/me";

    private final ConsentService consentService;
    private final LoginSessionManager loginSessionManager;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod
                && request.getUserPrincipal() instanceof Authentication authentication
                && authentication.getPrincipal() instanceof LoginUser loginUser) {
            switch (consentService.checkAccess(loginUser.id())) {
                case INACTIVE -> {
                    loginSessionManager.end(request, response);
                    throw new CustomException(CommonErrorCode.UNAUTHORIZED);
                }
                case CONSENT_REQUIRED -> {
                    if (!isWithdrawal(request)) {
                        throw new CustomException(AuthErrorCode.CONSENT_NOT_COMPLETED);
                    }
                }
                case ALLOWED -> {
                }
            }
        }
        return true;
    }

    // 약관에 동의하지 않아도 탈퇴는 할 수 있어야 한다.
    private static boolean isWithdrawal(HttpServletRequest request) {
        return HttpMethod.DELETE.matches(request.getMethod()) && WITHDRAWAL_PATH.equals(request.getRequestURI());
    }
}
