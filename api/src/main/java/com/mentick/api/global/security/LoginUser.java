package com.mentick.api.global.security;

import java.io.Serial;
import java.io.Serializable;
import org.springframework.security.core.AuthenticatedPrincipal;

// 회원 정보는 바뀔 수 있으므로 세션에는 id만 담는다.
public record LoginUser(Long id) implements AuthenticatedPrincipal, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public String getName() {
        return id.toString();
    }
}
