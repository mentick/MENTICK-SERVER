package com.mentick.api.domain.note.controller;

import com.mentick.api.domain.note.dto.NoteListResponse;
import com.mentick.api.domain.note.service.NoteService;
import com.mentick.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "노트 API")
@RestController
@RequestMapping("/api/v1/notes")
@RequiredArgsConstructor
public class NoteController {

    private final NoteService noteService;

    @Operation(summary = "노트 목록 조회", description = "최근 녹음순으로 조회합니다. 다음 페이지는 nextCursor를 cursor에 넣어 요청합니다.")
    @GetMapping
    public ApiResponse<NoteListResponse> getNotes(
            Principal principal,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(noteService.getNotes(userId(principal), cursor, size));
    }

    private static Long userId(Principal principal) {
        return Long.valueOf(principal.getName());
    }
}
