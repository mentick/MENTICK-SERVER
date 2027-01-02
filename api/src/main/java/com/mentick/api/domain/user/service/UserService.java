package com.mentick.api.domain.user.service;

import com.mentick.api.domain.note.exception.NoteErrorCode;
import com.mentick.api.domain.user.dto.MyInfoResponse;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.core.usage.UsageService;
import com.mentick.storage.note.NoteRepository;
import com.mentick.storage.note.RecordingState;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserRepository;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository userRepository;
    private final UsageService usageService;
    private final NoteRepository noteRepository;
    private final FindByIndexNameSessionRepository<? extends Session> sessionRepository;

    public MyInfoResponse getMyInfo(Long userId) {
        User user = userRepository.findById(userId)
                .filter(found -> found.getDeletedAt() == null)
                .orElseThrow(() -> new CustomException(CommonErrorCode.UNAUTHORIZED));
        return MyInfoResponse.of(user, usageService.getBalance(userId));
    }

    // 보관 기간 안에 복구할 수 있도록 노트와 녹음 파일은 지우지 않는다.
    @Transactional
    public void withdraw(Long userId) {
        User user = userRepository.findByIdForUpdate(userId)
                .filter(found -> found.getDeletedAt() == null)
                .orElseThrow(() -> new CustomException(CommonErrorCode.UNAUTHORIZED));
        if (noteRepository.existsByUserIdAndRecordingStateNot(userId, RecordingState.STOPPED)) {
            throw new CustomException(NoteErrorCode.RECORDING_IN_PROGRESS, "녹음을 먼저 종료해 주세요.");
        }
        user.withdraw(Instant.now());
        sessionRepository.findByPrincipalName(userId.toString()).keySet().forEach(sessionRepository::deleteById);
    }
}
