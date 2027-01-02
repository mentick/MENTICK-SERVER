package com.mentick.api.domain.note.controller;

import com.mentick.api.domain.note.dto.StartRecordingResponse;
import com.mentick.api.domain.note.service.RecordingService;
import com.mentick.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "녹음 API")
@RestController
@RequestMapping("/api/v1/notes")
@RequiredArgsConstructor
public class RecordingController {

    private final RecordingService recordingService;

    @Operation(summary = "녹음 시작",
            description = "노트를 만들고 실시간 서버 입장권을 발급합니다. 이미 녹음 중이면 409, 이번 달 시간을 모두 썼으면 403입니다.")
    @PostMapping("/recording")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<StartRecordingResponse> start(Principal principal) {
        return ApiResponse.created(recordingService.start(Long.valueOf(principal.getName())));
    }
}
