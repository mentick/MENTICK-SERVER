package com.mentick.api.domain.note.controller;

import com.mentick.api.domain.note.dto.NoteDetailResponse;
import com.mentick.api.domain.note.dto.NoteListResponse;
import com.mentick.api.domain.note.dto.UpdateNoteTitleRequest;
import com.mentick.api.domain.note.dto.UpdateNoteTitleResponse;
import com.mentick.api.domain.note.service.NoteService;
import com.mentick.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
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

    @Operation(summary = "노트 상세 조회", description = "제목, 처리 단계, 한 줄 요약을 조회합니다. 원문, 요약, 할 일은 각각의 API로 조회합니다.")
    @GetMapping("/{noteId}")
    public ApiResponse<NoteDetailResponse> getNote(Principal principal, @PathVariable Long noteId) {
        return ApiResponse.success(noteService.getNote(userId(principal), noteId));
    }

    @Operation(summary = "노트 제목 수정", description = "사용자가 고친 제목은 자동으로 만든 제목으로 바뀌지 않습니다.")
    @PatchMapping("/{noteId}")
    public ApiResponse<UpdateNoteTitleResponse> updateTitle(
            Principal principal, @PathVariable Long noteId, @RequestBody @Valid UpdateNoteTitleRequest request) {
        return ApiResponse.success(noteService.updateTitle(userId(principal), noteId, request.title()));
    }

    @Operation(summary = "노트 삭제", description = "원문, 요약, 할 일, 녹음 파일까지 바로 삭제하며 복구할 수 없습니다. 녹음 중이면 삭제할 수 없습니다.")
    @DeleteMapping("/{noteId}")
    public ApiResponse<Void> delete(Principal principal, @PathVariable Long noteId) {
        noteService.delete(userId(principal), noteId);
        return ApiResponse.success();
    }

    private static Long userId(Principal principal) {
        return Long.valueOf(principal.getName());
    }
}
