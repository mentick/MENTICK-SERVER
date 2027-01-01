package com.mentick.api.domain.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

import com.mentick.common.exception.CustomException;
import com.mentick.core.usage.UsageBalance;
import com.mentick.core.usage.UsageService;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// 행 잠금과 제약 조건을 확인해야 해서 실제 PostgreSQL에 마이그레이션을 적용해 검증한다.
@SpringBootTest
@ActiveProfiles("local")
@Testcontainers
class UsageServiceTest {

    private static final long MINUTE = 60_000;
    private static final long LIMIT = 300 * MINUTE;
    private static final Instant JANUARY = Instant.parse("2027-01-10T00:00:00Z");
    private static final Instant FEBRUARY_START = Instant.parse("2027-01-31T15:00:00Z");

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @Autowired UsageService usageService;
    @Autowired UserRepository userRepository;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transaction;
    @MockitoBean(name = "usageClock") Clock clock;

    Long userId;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM notes");
        jdbc.update("DELETE FROM users");
        userId = userRepository.save(User.createWithGoogle("sub", "mentick@gmail.com", "멘틱")).getId();
        given(clock.instant()).willReturn(JANUARY);
    }

    @Test
    @DisplayName("쓴 적이 없으면 행을 만들지 않고 300분을 돌려준다")
    void balanceBeforeUse() {
        assertThat(usageService.getBalance(userId)).isEqualTo(new UsageBalance(LIMIT, 0, FEBRUARY_START));
        assertThat(count("usage_periods")).isZero();
    }

    @Test
    @DisplayName("같은 총 길이를 다시 보내거나 늦게 온 작은 값은 차감하지 않는다")
    void chargeOnlyIncrease() {
        createNotes(2);
        charge(1L, 10_000);
        charge(1L, 10_000);
        charge(1L, 25_000);
        charge(1L, 10_000);
        charge(2L, 5_000);

        assertThat(usageService.getBalance(userId).usedMs()).isEqualTo(30_000);
    }

    @Test
    @DisplayName("한도까지만 차감하고, 더 보내도 남은 시간은 0이다")
    void stopAtLimit() {
        createNotes(2);
        charge(1L, LIMIT - 1_000);
        UsageBalance balance = charge(2L, 5_000);
        charge(2L, 9_000);

        assertThat(balance.isExhausted()).isTrue();
        assertThat(usageService.getBalance(userId).remainingMs()).isZero();
        assertThat(chargedMs(2L)).isEqualTo(1_000);
    }

    @Test
    @DisplayName("자정을 넘긴 녹음은 시작한 달에서 차감하고, 새 달은 300분으로 시작한다")
    void chargeToStartedMonth() {
        Instant beforeMidnight = FEBRUARY_START.minusMillis(1);
        createNote(1L, beforeMidnight);
        charge(1L, MINUTE);

        given(clock.instant()).willReturn(FEBRUARY_START);
        UsageBalance january = charge(1L, 3 * MINUTE);

        assertThat(january).isEqualTo(new UsageBalance(LIMIT, 3 * MINUTE, FEBRUARY_START));
        assertThat(usageService.getBalance(userId))
                .isEqualTo(new UsageBalance(LIMIT, 0, Instant.parse("2027-02-28T15:00:00Z")));
    }

    @Test
    @DisplayName("같은 녹음의 차감이 동시에 100번 와도 가장 큰 총 길이만큼만 차감한다")
    void concurrentSameRecording() throws Exception {
        createNotes(1);
        runConcurrently(100, i -> charge(1L, (i / 2 + 1) * 1_000L));

        assertThat(usageService.getBalance(userId).usedMs()).isEqualTo(50_000);
        assertThat(count("usage_periods")).isEqualTo(1);
    }

    @Test
    @DisplayName("다른 녹음 100개가 동시에 차감해도 한도를 넘지 않고, 합계가 녹음별 기록과 같다")
    void concurrentAtLimit() throws Exception {
        createNotes(100);
        runConcurrently(100, i -> charge(i + 1L, 7 * MINUTE));

        assertThat(usageService.getBalance(userId).usedMs()).isEqualTo(LIMIT);
        assertThat(jdbc.queryForObject("SELECT sum(charged_ms) FROM recording_usages", Long.class)).isEqualTo(LIMIT);
    }

    @Test
    @DisplayName("한 트랜잭션에서 조회한 뒤 차감해도 그 사이 다른 요청의 차감을 잃지 않는다")
    void chargeAfterReadInSameTransaction() {
        createNotes(2);
        transaction.executeWithoutResult(status -> {
            usageService.getBalance(userId);
            try {
                runConcurrently(1, i -> charge(1L, 10_000));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            charge(2L, 5_000);
        });

        assertThat(usageService.getBalance(userId).usedMs()).isEqualTo(15_000);
    }

    @Test
    @DisplayName("첫 차감부터 노트 주인의 사용량만 줄어든다")
    void chargeNoteOwner() {
        Long otherId = userRepository.save(User.createWithGoogle("other", "other@gmail.com", "다른")).getId();
        createNotes(1);

        charge(1L, 1_000);

        assertThat(usageService.getBalance(userId).usedMs()).isEqualTo(1_000);
        assertThat(usageService.getBalance(otherId).usedMs()).isZero();
    }

    @Test
    @DisplayName("노트를 지워도 이미 차감한 사용량은 남는다")
    void keepUsageAfterNoteDeleted() {
        createNotes(1);
        charge(1L, 1_000);

        jdbc.update("DELETE FROM notes");

        assertThat(usageService.getBalance(userId).usedMs()).isEqualTo(1_000);
    }

    @Test
    @DisplayName("없는 노트와 음수 길이는 차감하지 않는다")
    void invalid() {
        createNotes(1);

        assertThatThrownBy(() -> charge(2L, 1_000)).isInstanceOf(CustomException.class);
        assertThatThrownBy(() -> charge(1L, -1)).isInstanceOf(IllegalArgumentException.class);

        assertThat(usageService.getBalance(userId).usedMs()).isZero();
    }

    private UsageBalance charge(Long noteId, long totalReceivedMs) {
        return usageService.charge(noteId, totalReceivedMs);
    }

    private void createNotes(int count) {
        for (long id = 1; id <= count; id++) {
            createNote(id, JANUARY);
        }
    }

    private void createNote(Long noteId, Instant recordedAt) {
        jdbc.update("INSERT INTO notes (id, user_id, title, recording_state, recorded_at) VALUES (?, ?, '회의', 'STOPPED', ?)",
                noteId, userId, Timestamp.from(recordedAt));
    }

    private long chargedMs(Long noteId) {
        return jdbc.queryForObject("SELECT charged_ms FROM recording_usages WHERE note_id = ?", Long.class, noteId);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private void runConcurrently(int count, IntConsumer task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(count)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    task.accept(index);
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }
    }
}
