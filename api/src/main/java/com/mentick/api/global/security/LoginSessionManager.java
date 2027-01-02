package com.mentick.api.global.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Component;

@Component
public class LoginSessionManager {

    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();
    private final ChangeSessionIdAuthenticationStrategy sessionIdStrategy = new ChangeSessionIdAuthenticationStrategy();
    private final SecurityContextLogoutHandler logoutHandler = new SecurityContextLogoutHandler();
    private final CsrfAuthenticationStrategy csrfStrategy;
    private final FindByIndexNameSessionRepository<? extends Session> sessionRepository;

    public LoginSessionManager(CsrfTokenRepository csrfTokenRepository,
                               FindByIndexNameSessionRepository<? extends Session> sessionRepository) {
        this.sessionRepository = sessionRepository;
        this.csrfStrategy = csrfStrategy(csrfTokenRepository);
    }

    public void start(HttpServletRequest request, HttpServletResponse response, Long userId) {
        Authentication authentication =
                UsernamePasswordAuthenticationToken.authenticated(new LoginUser(userId), null, List.of());
        // 로그인 전의 세션 id와 CSRF 토큰을 남이 알고 있어도 쓸 수 없게 둘 다 바꾼다.
        sessionIdStrategy.onAuthentication(authentication, request, response);
        csrfStrategy.onAuthentication(authentication, request, response);

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
    }

    public void end(HttpServletRequest request, HttpServletResponse response) {
        logoutHandler.logout(request, response, SecurityContextHolder.getContext().getAuthentication());
        // 로그아웃한 뒤 바로 다시 로그인할 수 있게 CSRF 토큰을 새로 발급한다.
        csrfStrategy.onAuthentication(null, request, response);
    }

    public void endAll(Long userId) {
        sessionRepository.findByPrincipalName(userId.toString()).keySet().forEach(sessionRepository::deleteById);
    }

    private static CsrfAuthenticationStrategy csrfStrategy(CsrfTokenRepository csrfTokenRepository) {
        // 속성 이름이 null이어야 새 토큰이 이번 응답의 쿠키로 바로 내려간다.
        XorCsrfTokenRequestAttributeHandler requestHandler = new XorCsrfTokenRequestAttributeHandler();
        requestHandler.setCsrfRequestAttributeName(null);

        CsrfAuthenticationStrategy strategy = new CsrfAuthenticationStrategy(csrfTokenRepository);
        strategy.setRequestHandler(requestHandler);
        return strategy;
    }
}
