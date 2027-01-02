package com.mentick.api.domain.user.controller;

import com.mentick.api.domain.user.dto.MyInfoResponse;
import com.mentick.api.domain.user.service.UserService;
import com.mentick.api.global.security.LoginSessionManager;
import com.mentick.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "회원 API")
@RestController
@RequestMapping("/api/v1/users/me")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final LoginSessionManager loginSessionManager;

    @Operation(summary = "내 정보 조회", description = "회원 정보와 이번 달 사용량을 조회합니다. 사용량은 매월 1일 0시(한국 시간)에 초기화됩니다.")
    @GetMapping
    public ApiResponse<MyInfoResponse> getMyInfo(Principal principal) {
        return ApiResponse.success(userService.getMyInfo(userId(principal)));
    }

    @Operation(summary = "회원 탈퇴", description = "모든 기기에서 로그아웃합니다. 30일 안에 같은 구글 계정으로 로그인하면 복구되고, "
            + "지나면 노트와 녹음 파일까지 모두 삭제합니다. 녹음 중이면 탈퇴할 수 없습니다.")
    @DeleteMapping
    public ApiResponse<Void> withdraw(
            Principal principal, HttpServletRequest request, HttpServletResponse response) {
        userService.withdraw(userId(principal));
        loginSessionManager.end(request, response);
        return ApiResponse.success();
    }

    private static Long userId(Principal principal) {
        return Long.valueOf(principal.getName());
    }
}
