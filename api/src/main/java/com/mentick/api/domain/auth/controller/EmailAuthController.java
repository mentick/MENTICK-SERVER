package com.mentick.api.domain.auth.controller;

import com.mentick.api.domain.auth.dto.LoginRequest;
import com.mentick.api.domain.auth.dto.LoginResponse;
import com.mentick.api.domain.auth.dto.SignupRequest;
import com.mentick.api.domain.auth.service.AuthService;
import com.mentick.api.global.security.LoginSessionManager;
import com.mentick.common.response.ApiResponse;
import com.mentick.storage.user.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "개발용 이메일 인증 API")
@RestController
@RequestMapping("/api/v1/auth")
@ConditionalOnProperty(prefix = "mentick.auth.email-login", name = "enabled", havingValue = "true")
@RequiredArgsConstructor
@SecurityRequirements
public class EmailAuthController {

    private final AuthService authService;
    private final LoginSessionManager loginSessionManager;

    @Operation(summary = "회원가입", description = "가입과 동시에 로그인하고 세션 쿠키를 발급합니다. 운영에서는 쓸 수 없습니다.")
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<LoginResponse> signup(
            @RequestBody @Valid SignupRequest body, HttpServletRequest request, HttpServletResponse response) {
        User user = authService.signup(body);
        loginSessionManager.start(request, response, user.getId());
        return ApiResponse.created(LoginResponse.from(user));
    }

    @Operation(summary = "로그인", description = "세션 쿠키를 발급합니다. 운영에서는 쓸 수 없습니다.")
    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(
            @RequestBody @Valid LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        User user = authService.login(body);
        loginSessionManager.start(request, response, user.getId());
        return ApiResponse.success(LoginResponse.from(user));
    }
}
