package com.mentick.api.domain.auth.controller;

import com.mentick.api.domain.auth.dto.LoginRequest;
import com.mentick.api.domain.auth.dto.LoginResponse;
import com.mentick.api.domain.auth.dto.OAuthLoginRequest;
import com.mentick.api.domain.auth.dto.OAuthLoginResponse;
import com.mentick.api.domain.auth.dto.SignupRequest;
import com.mentick.api.domain.auth.service.AuthService;
import com.mentick.api.domain.auth.service.OAuthLoginService;
import com.mentick.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "인증 API")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@SecurityRequirements
public class AuthController {

    private final AuthService authService;
    private final OAuthLoginService oauthLoginService;

    @Operation(summary = "회원가입", description = "가입과 동시에 액세스 토큰을 발급합니다.")
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<LoginResponse> signup(@RequestBody @Valid SignupRequest request) {
        return ApiResponse.created(authService.signup(request));
    }

    @Operation(summary = "로그인")
    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(@RequestBody @Valid LoginRequest request) {
        return ApiResponse.success(authService.login(request));
    }

    @Operation(summary = "소셜 로그인", description = "처음이면 가입까지 처리합니다. provider는 google만 지원합니다. "
            + "consentRequired가 true면 필수 동의를 저장한 뒤 다른 API를 쓸 수 있습니다.")
    @PostMapping("/oauth/{provider}")
    public ApiResponse<OAuthLoginResponse> oauthLogin(
            @PathVariable String provider, @RequestBody @Valid OAuthLoginRequest request) {
        return ApiResponse.success(oauthLoginService.login(provider, request));
    }
}
