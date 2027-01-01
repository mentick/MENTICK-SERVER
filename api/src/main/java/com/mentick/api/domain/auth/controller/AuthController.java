package com.mentick.api.domain.auth.controller;

import com.mentick.api.global.security.LoginSessionManager;
import com.mentick.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "인증 API")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final LoginSessionManager loginSessionManager;

    @Operation(summary = "로그아웃", description = "서버의 세션을 지우고 쿠키를 만료시킵니다.")
    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        loginSessionManager.end(request, response);
        return ApiResponse.success();
    }
}
