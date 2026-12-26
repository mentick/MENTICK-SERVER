package com.mentick.api.domain.user.controller;

import com.mentick.api.domain.user.dto.SaveConsentsRequest;
import com.mentick.api.domain.user.dto.SaveConsentsResponse;
import com.mentick.api.domain.user.service.ConsentService;
import com.mentick.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "회원 API")
@RestController
@RequestMapping("/api/v1/users/me/consents")
@RequiredArgsConstructor
public class UserConsentController {

    private final ConsentService consentService;

    @Operation(summary = "필수 동의 저장", description = "소셜 로그인으로 처음 가입한 회원이 호출합니다.")
    @PostMapping
    public ApiResponse<SaveConsentsResponse> save(
            @AuthenticationPrincipal Jwt jwt, @RequestBody @Valid SaveConsentsRequest request) {
        consentService.save(Long.valueOf(jwt.getSubject()), request);
        return ApiResponse.success(new SaveConsentsResponse(false));
    }
}
