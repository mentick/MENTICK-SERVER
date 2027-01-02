package com.mentick.api.support;

import com.mentick.api.global.security.LoginUser;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

public final class TestRequests {

    private TestRequests() {
    }

    public static RequestPostProcessor csrf() {
        return request -> {
            request.setCookies(new Cookie("XSRF-TOKEN", "csrf-token"));
            request.addHeader("X-XSRF-TOKEN", "csrf-token");
            return request;
        };
    }

    public static RequestPostProcessor loginAs(Long userId) {
        return request -> {
            request.getSession().setAttribute(
                    HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                    new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(
                            new LoginUser(userId), null, List.of())));
            return request;
        };
    }
}
