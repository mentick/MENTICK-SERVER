package com.mentick.api.domain.user;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mentick.api.domain.user.controller.UserController;
import com.mentick.api.global.exception.GlobalExceptionHandler;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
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
    @Autowired JdbcTemplate jdbc;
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

    private static void expectUnauthorized(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.principal(() -> String.valueOf(ME)));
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
