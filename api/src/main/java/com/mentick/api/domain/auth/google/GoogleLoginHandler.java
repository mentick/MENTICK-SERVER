package com.mentick.api.domain.auth.google;

import com.mentick.api.domain.auth.exception.AuthErrorCode;
import com.mentick.api.domain.auth.service.OAuthLoginService;
import com.mentick.api.domain.auth.service.OAuthLoginService.LoginResult;
import com.mentick.api.global.config.WebProperties;
import com.mentick.api.global.security.LoginSessionManager;
import com.mentick.common.exception.CustomException;
import com.mentick.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

// 주소는 브라우저 기록과 로그에 남으므로 개인정보를 넣지 않고 에러 코드만 전달한다.
@Slf4j
@Component
@RequiredArgsConstructor
public class GoogleLoginHandler implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

    private final OAuthLoginService oauthLoginService;
    private final LoginSessionManager loginSessionManager;
    private final WebProperties webProperties;

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request, HttpServletResponse response, Authentication google) throws IOException {
        // 아직 우리 회원인지 확인하지 않았으므로 구글 인증 정보를 로그인한 회원으로 쓰지 않는다.
        SecurityContextHolder.clearContext();
        LoginResult result;
        try {
            result = oauthLoginService.login((OidcUser) google.getPrincipal());
            if (result.restored()) {
                // 탈퇴와 동시에 로그인해 남은 세션이 복구 뒤에 다시 쓰이지 않게 한다.
                loginSessionManager.end(request, response);
                loginSessionManager.endAll(result.userId());
            }
            loginSessionManager.start(request, response, result.userId());
        } catch (CustomException e) {
            fail(response, e.getErrorCode());
            return;
        } catch (RuntimeException e) {
            log.error("Google login failed", e);
            fail(response, AuthErrorCode.OAUTH_FAILED);
            return;
        }
        response.sendRedirect(result.consentRequired() ? webProperties.consentUrl() : webProperties.notesUrl());
    }

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request, HttpServletResponse response, AuthenticationException e) throws IOException {
        fail(response, toErrorCode(e));
    }

    private void fail(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        log.warn("Google login rejected: code={}", errorCode.code());
        response.sendRedirect(webProperties.loginFailedUrl(errorCode));
    }

    private static AuthErrorCode toErrorCode(AuthenticationException e) {
        String error = e instanceof OAuth2AuthenticationException oauth2 ? oauth2.getError().getErrorCode() : "unknown";
        return switch (error) {
            case "access_denied" -> AuthErrorCode.OAUTH_CANCELLED;
            // state가 없거나 다른 경우, 인가 코드가 만료된 경우
            case "authorization_request_not_found", "invalid_request", "invalid_grant" -> AuthErrorCode.OAUTH_EXPIRED;
            default -> {
                // 예외 메시지에는 구글 응답이 들어 있을 수 있어 종류만 남긴다.
                // error는 콜백 주소로 들어온 값일 수 있어, 로그를 위조하지 못하게 문자를 제한한다.
                log.error("Google login failed: type={}, error={}",
                        e.getClass().getSimpleName(), error.replaceAll("[^A-Za-z0-9_.-]", "?"));
                yield AuthErrorCode.OAUTH_FAILED;
            }
        };
    }
}
