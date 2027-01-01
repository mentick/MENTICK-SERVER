package com.mentick.api.domain.auth.controller;

import com.mentick.api.global.config.WebProperties;
import com.mentick.api.global.security.LoginSessionManager;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "인증 API")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final LoginSessionManager loginSessionManager;
    private final WebProperties webProperties;

    // 구글 설정이 없을 때만 호출된다. 설정이 있으면 Spring Security 필터가 이 경로를 먼저 처리한다.
    @Operation(summary = "구글 로그인 시작", description = "API로 호출하지 말고 브라우저를 이 주소로 이동시킵니다. "
            + "로그인하면 세션 쿠키를 발급하고 전체 노트 화면(필수 동의가 필요하면 동의 화면)으로 이동합니다. "
            + "실패하면 시작 화면으로 이동하고 error 쿼리 값으로 이유를 알려줍니다.")
    @SecurityRequirements
    @GetMapping("/oauth/google")
    public ResponseEntity<Void> googleLogin() {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(webProperties.loginFailedUrl(CommonErrorCode.SERVICE_UNAVAILABLE)))
                .build();
    }

    @Operation(summary = "로그아웃", description = "서버의 세션을 지우고 쿠키를 만료시킵니다.")
    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        loginSessionManager.end(request, response);
        return ApiResponse.success();
    }
}
