package com.mentick.api.domain.user.controller;

import com.mentick.api.domain.user.dto.MyInfoResponse;
import com.mentick.api.domain.user.service.UserService;
import com.mentick.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "회원 API")
@RestController
@RequestMapping("/api/v1/users/me")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @Operation(summary = "내 정보 조회", description = "회원 정보와 이번 달 사용량을 조회합니다. 사용량은 매월 1일 0시(한국 시간)에 초기화됩니다.")
    @GetMapping
    public ApiResponse<MyInfoResponse> getMyInfo(Principal principal) {
        return ApiResponse.success(userService.getMyInfo(Long.valueOf(principal.getName())));
    }
}
