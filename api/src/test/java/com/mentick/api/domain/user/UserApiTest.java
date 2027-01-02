package com.mentick.api.domain.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mentick.api.domain.user.controller.UserController;
import com.mentick.api.domain.user.service.WithdrawnUserCleaner;
import com.mentick.api.global.exception.GlobalExceptionHandler;
import com.mentick.common.port.AudioStorage;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@ActiveProfiles("local")
@Testcontainers
class UserApiTest {

    private static final String PATH = "/api/v1/users/me";
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final long ME = 1L;
    private static final long OTHER = 2L;

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @Autowired UserController userController;
    @Autowired WithdrawnUserCleaner withdrawnUserCleaner;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transaction;
    @MockitoBean AudioStorage audioStorage;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(userController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        jdbc.update("DELETE FROM notes");
        jdbc.update("DELETE FROM users");
        for (long id : new long[]{ME, OTHER}) {
            jdbc.update("""
                    INSERT INTO users (id, provider, provider_subject, email, name) VALUES (?, 'GOOGLE', ?, ?, ?)
                    """, id, "sub-" + id, id + "@mentick.com", "회원" + id);
        }
    }

    @Test
    @DisplayName("사용 기록과 프로필 이미지가 없으면 300분이 남고 이미지는 null이다")
    void myInfo() throws Exception {
        insertUsage(OTHER, 60_000);

        send(get(PATH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("1"))
                .andExpect(jsonPath("$.data.name").value("회원1"))
                .andExpect(jsonPath("$.data.email").value("1@mentick.com"))
                .andExpect(jsonPath("$.data.provider").value("GOOGLE"))
                .andExpect(jsonPath("$.data.profileImageUrl").isEmpty())
                .andExpect(jsonPath("$.data.usage.usedMinutes").value(0))
                .andExpect(jsonPath("$.data.usage.limitMinutes").value(300))
                .andExpect(jsonPath("$.data.usage.remainingMinutes").value(300))
                .andExpect(jsonPath("$.data.usage.remainingMs").value(18_000_000))
                .andExpect(jsonPath("$.data.usage.resetAt").value(monthStart(1)
                        .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)));

        jdbc.update("UPDATE users SET profile_image_url = 'https://example.com/me.png' WHERE id = ?", ME);
        send(get(PATH)).andExpect(jsonPath("$.data.profileImageUrl").value("https://example.com/me.png"));
    }

    @Test
    @DisplayName("남은 시간은 1분 미만을 버리고, 사용한 시간과 더하면 한도와 같다")
    void usageMinutes() throws Exception {
        insertUsage(ME, 7_200_001);

        send(get(PATH))
                .andExpect(jsonPath("$.data.usage.usedMinutes").value(121))
                .andExpect(jsonPath("$.data.usage.remainingMinutes").value(179))
                .andExpect(jsonPath("$.data.usage.remainingMs").value(10_799_999));
    }

    @Test
    @DisplayName("탈퇴했거나 없는 회원은 401")
    void inactiveUser() throws Exception {
        jdbc.update("UPDATE users SET deleted_at = now() WHERE id = ?", ME);
        expectUnauthorized(send(get(PATH)));

        jdbc.update("DELETE FROM users WHERE id = ?", ME);
        expectUnauthorized(send(get(PATH)));
    }

    @Test
    @DisplayName("탈퇴해도 노트는 남고, 다른 회원은 탈퇴되지 않는다")
    void withdraw() throws Exception {
        insertNote(10, ME, "STOPPED");
        insertNote(20, OTHER, "RECORDING");

        send(delete(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());

        assertThat(ids("users WHERE deleted_at IS NOT NULL")).containsExactly(ME);
        assertThat(ids("notes")).containsExactly(10L, 20L);
        verify(audioStorage, never()).delete(any());
        expectUnauthorized(send(delete(PATH)));
    }

    @Test
    @DisplayName("녹음 중이거나 일시정지한 녹음이 있으면 409이고 탈퇴되지 않는다")
    void withdrawWhileRecording() throws Exception {
        insertNote(10, ME, "RECORDING");
        for (String state : new String[]{"RECORDING", "PAUSED"}) {
            jdbc.update("UPDATE notes SET recording_state = ?", state);
            send(delete(PATH)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("RECORDING_IN_PROGRESS"))
                    .andExpect(jsonPath("$.message").value("녹음을 먼저 종료해 주세요."));
        }
        assertThat(ids("users WHERE deleted_at IS NOT NULL")).isEmpty();
    }

    @Test
    @DisplayName("탈퇴하고 30일이 지난 회원만 노트, 녹음 파일, 사용량까지 삭제한다")
    void deleteExpiredUsers() {
        insertNote(10, ME, "STOPPED");
        insertNote(20, OTHER, "STOPPED");
        insertUsage(ME, 60_000);
        insertUsage(OTHER, 60_000);
        jdbc.update("UPDATE users SET deleted_at = now() - interval '31 days' WHERE id = ?", ME);
        jdbc.update("UPDATE users SET deleted_at = now() - interval '29 days' WHERE id = ?", OTHER);

        withdrawnUserCleaner.deleteExpiredUsers();

        verify(audioStorage).delete("audio/10.webm");
        verify(audioStorage, never()).delete("audio/20.webm");
        for (String table : new String[]{"users", "usage_periods"}) {
            assertThat(ids(table)).containsExactly(OTHER);
        }
        assertThat(ids("notes")).containsExactly(20L);
    }

    @Test
    @DisplayName("녹음 파일을 지우지 못한 회원은 남겨서 다음에 다시 지우고, 다른 회원은 계속 삭제한다")
    void deleteExpiredUsersRetry() {
        insertNote(10, ME, "STOPPED");
        insertNote(20, OTHER, "STOPPED");
        jdbc.update("UPDATE users SET deleted_at = now() - interval '31 days'");
        willThrow(new IllegalStateException("S3 오류")).willDoNothing().given(audioStorage).delete("audio/10.webm");

        withdrawnUserCleaner.deleteExpiredUsers();
        assertThat(ids("users")).containsExactly(ME);
        assertThat(ids("notes")).containsExactly(10L);

        withdrawnUserCleaner.deleteExpiredUsers();
        assertThat(ids("users")).isEmpty();
    }

    @Test
    @DisplayName("삭제 대상을 조회한 뒤 복구된 회원은 노트까지 그대로 남는다")
    void deleteExpiredUsersWhileRestoring() {
        insertNote(10, ME, "STOPPED");
        jdbc.update("UPDATE users SET deleted_at = now() - interval '31 days' WHERE id = ?", ME);

        CompletableFuture<Void> cleaning = transaction.execute(status -> {
            jdbc.update("UPDATE users SET deleted_at = NULL WHERE id = ?", ME);
            CompletableFuture<Void> started = CompletableFuture.runAsync(withdrawnUserCleaner::deleteExpiredUsers);
            await().until(() -> jdbc.queryForObject(
                    "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'", Integer.class) > 0);
            return started;
        });
        cleaning.join();

        assertThat(ids("users")).containsExactly(ME, OTHER);
        assertThat(ids("notes")).containsExactly(10L);
        verify(audioStorage, never()).delete(any());
    }

    private static void expectUnauthorized(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.principal(() -> String.valueOf(ME)));
    }

    private void insertNote(long id, long userId, String recordingState) {
        jdbc.update("""
                INSERT INTO notes (id, user_id, title, recording_state, audio_key) VALUES (?, ?, '회의', ?, ?)
                """, id, userId, recordingState, "audio/" + id + ".webm");
    }

    private List<Long> ids(String tableAndCondition) {
        return jdbc.queryForList("SELECT id FROM " + tableAndCondition + " ORDER BY id", Long.class);
    }

    private void insertUsage(long userId, long usedMs) {
        jdbc.update("""
                INSERT INTO usage_periods (id, user_id, started_at, ends_at, limit_ms, used_ms)
                VALUES (?, ?, ?, ?, 18000000, ?)
                """, userId, userId, monthStart(0), monthStart(1), usedMs);
    }

    private static OffsetDateTime monthStart(int monthsLater) {
        return YearMonth.now(SEOUL).plusMonths(monthsLater).atDay(1).atStartOfDay(SEOUL).toOffsetDateTime();
    }
}
