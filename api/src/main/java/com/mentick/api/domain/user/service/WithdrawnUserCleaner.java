package com.mentick.api.domain.user.service;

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
    private final UserService userService;

    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    public void deleteExpiredUsers() {
        Instant expiredBefore = Instant.now().minus(User.WITHDRAWAL_RETENTION);
        for (Long userId : userRepository.findExpiredIds(expiredBefore)) {
            try {
                userService.deleteExpired(userId, expiredBefore);
            } catch (RuntimeException e) {
                // 남은 데이터는 다음 날 다시 지우고, 다른 회원은 계속 처리한다.
                log.error("Failed to delete withdrawn user: userId={}", userId, e);
            }
        }
    }
}
