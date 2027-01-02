package com.mentick.api.domain.user.service;

import com.mentick.api.domain.note.service.NoteService;
import com.mentick.storage.note.NoteRepository;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserRepository;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class WithdrawnUserCleaner {

    private final UserRepository userRepository;
    private final NoteRepository noteRepository;
    private final NoteService noteService;

    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    public void deleteExpiredUsers() {
        for (Long userId : userRepository.findExpiredIds(Instant.now().minus(User.WITHDRAWAL_RETENTION))) {
            try {
                delete(userId);
            } catch (RuntimeException e) {
                // 남은 데이터는 다음 날 다시 지우고, 다른 회원은 계속 처리한다.
                log.error("Failed to delete withdrawn user: userId={}", userId, e);
            }
        }
    }

    // notes의 회원 외래 키에는 cascade가 없어 노트를 먼저 지운다. 동의와 사용량은 회원과 함께 지워진다.
    private void delete(Long userId) {
        noteRepository.findIdsByUserId(userId).forEach(noteId -> noteService.delete(userId, noteId));
        userRepository.deleteById(userId);
    }
}
