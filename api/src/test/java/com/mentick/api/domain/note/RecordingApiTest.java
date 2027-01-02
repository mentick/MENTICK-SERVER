package com.mentick.api.domain.note;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mentick.api.domain.note.controller.RecordingController;
import com.mentick.api.domain.note.service.RecordingService;
import com.mentick.api.global.exception.GlobalExceptionHandler;
import com.mentick.api.global.util.SeoulTime;
import com.mentick.common.exception.CustomException;
import com.mentick.common.port.AudioStorage;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@ActiveProfiles("local")
@Testcontainers
// 컨테이너가 꺼진 뒤 캐시된 컨텍스트가 DB를 계속 기다리지 않도록 닫는다.
@DirtiesContext
class RecordingApiTest {

    private static final long ME = 1L;
    private static final long LIMIT_MS = 18_000_000;

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @Autowired RecordingController recordingController;
    @Autowired RecordingService recordingService;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AudioStorage audioStorage;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(recordingController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        jdbc.update("DELETE FROM notes");
        jdbc.update("DELETE FROM users");
        jdbc.update("INSERT INTO users (id, provider, provider_subject, email) VALUES (?, 'GOOGLE', 'sub', 'me@mentick.com')",
                ME);
    }

    @Test
    @DisplayName("녹음을 시작하면 노트를 만들고, 입장권은 해시만 저장한다")
    void start() throws Exception {
        String body = startRecording()
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.title").value(todayTitle()))
                .andExpect(jsonPath("$.data.wsUrl").value("ws://localhost:8081/ws/recording"))
                .andExpect(jsonPath("$.data.remainingMs").value(10_800_000))
                .andReturn().getResponse().getContentAsString();

        String noteId = JsonPath.read(body, "$.data.noteId");
        String ticket = JsonPath.read(body, "$.data.ticket");
        assertThat(jdbc.queryForObject("SELECT recording_state FROM notes WHERE id = ?", String.class,
                Long.valueOf(noteId))).isEqualTo("RECORDING");
        assertThat(ticket).startsWith("tk_");
        assertThat(jdbc.queryForObject("SELECT token_hash FROM recording_tickets WHERE note_id = ?", String.class,
                Long.valueOf(noteId))).hasSize(64).doesNotContain(ticket);
    }

    @Test
    @DisplayName("남은 시간이 180분보다 적으면 남은 시간을 내려준다")
    void remaining() throws Exception {
        useThisMonth(LIMIT_MS - 1_000_000);

        startRecording().andExpect(jsonPath("$.data.remainingMs").value(1_000_000));
    }

    @Test
    @DisplayName("이번 달 시간을 모두 쓰면 403이고 노트를 만들지 않는다")
    void exhausted() throws Exception {
        useThisMonth(LIMIT_MS);

        startRecording().andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("USAGE_LIMIT_EXCEEDED"));
        assertThat(noteCount()).isZero();
    }

    @Test
    @DisplayName("일시정지를 포함해 녹음 중이면 409")
    void alreadyRecording() throws Exception {
        startRecording().andExpect(status().isCreated());
        jdbc.update("UPDATE notes SET recording_state = 'PAUSED'");

        startRecording().andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RECORDING_IN_PROGRESS"));
        assertThat(noteCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("동시에 시작해도 녹음은 1개만 만든다")
    void concurrentStart() throws Exception {
        Callable<Boolean> start = () -> {
            try {
                recordingService.start(ME);
                return true;
            } catch (CustomException e) {
                return false;
            }
        };

        try (ExecutorService executor = Executors.newFixedThreadPool(5)) {
            List<Future<Boolean>> results = executor.invokeAll(
                    List.of(start, start, start, start, start), 10, TimeUnit.SECONDS);
            int succeeded = 0;
            for (Future<Boolean> result : results) {
                succeeded += result.get() ? 1 : 0;
            }
            assertThat(succeeded).isEqualTo(1);
        }
        assertThat(noteCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("탈퇴한 회원은 401이고 노트를 만들지 않는다")
    void withdrawn() throws Exception {
        jdbc.update("UPDATE users SET deleted_at = now()");

        startRecording().andExpect(status().isUnauthorized());
        assertThat(noteCount()).isZero();
    }

    @Test
    @DisplayName("제목 번호는 오늘 녹음한 노트만 센다")
    void titleNumber() throws Exception {
        Instant now = Instant.now();
        insertStoppedNote(10, todayTitle(), now);
        insertStoppedNote(11, todayTitle(), now.minus(365, ChronoUnit.DAYS));

        startRecording().andExpect(jsonPath("$.data.title").value(todayTitle() + " (1)"));
    }

    private ResultActions startRecording() throws Exception {
        return mockMvc.perform(post("/api/v1/notes/recording").principal(() -> String.valueOf(ME)));
    }

    private static String todayTitle() {
        LocalDate today = SeoulTime.dateOf(Instant.now());
        return today.getMonthValue() + "월 " + today.getDayOfMonth() + "일 녹음";
    }

    private void useThisMonth(long usedMs) {
        LocalDate firstDay = SeoulTime.dateOf(Instant.now()).withDayOfMonth(1);
        jdbc.update("INSERT INTO usage_periods (id, user_id, started_at, ends_at, limit_ms, used_ms) VALUES (1, ?, ?, ?, ?, ?)",
                ME, Timestamp.from(SeoulTime.startOfDay(firstDay)),
                Timestamp.from(SeoulTime.startOfDay(firstDay.plusMonths(1))), LIMIT_MS, usedMs);
    }

    private void insertStoppedNote(long id, String title, Instant recordedAt) {
        jdbc.update("INSERT INTO notes (id, user_id, title, recording_state, recorded_at) VALUES (?, ?, ?, 'STOPPED', ?)",
                id, ME, title, Timestamp.from(recordedAt));
    }

    private int noteCount() {
        return jdbc.queryForObject("SELECT count(*) FROM notes", Integer.class);
    }
}
