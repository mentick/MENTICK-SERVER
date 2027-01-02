package com.mentick.api.domain.note;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mentick.api.domain.note.controller.NoteController;
import com.mentick.api.global.exception.GlobalExceptionHandler;
import java.util.ArrayList;
import java.util.List;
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
class NoteApiTest {

    private static final String PATH = "/api/v1/notes";
    private static final long ME = 1L;
    private static final long OTHER = 2L;

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @Autowired NoteController noteController;
    @Autowired JdbcTemplate jdbc;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(noteController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        jdbc.update("DELETE FROM notes");
        jdbc.update("DELETE FROM users");
        for (long id : new long[]{ME, OTHER}) {
            jdbc.update("INSERT INTO users (id, provider, provider_subject, email) VALUES (?, 'GOOGLE', ?, ?)",
                    id, "sub-" + id, id + "@mentick.com");
        }
    }

    @Test
    @DisplayName("내 노트만 최근 녹음순으로, 녹음 시각이 같아도 빠짐없이 나눠서 조회한다")
    void list() throws Exception {
        insertNote(11, ME, "2026-12-26T05:00:00Z");
        insertNote(12, ME, "2026-12-26T05:00:00Z");
        insertNote(13, ME, "2026-12-26T05:00:00Z");
        insertNote(10, ME, "2026-12-27T05:00:00.123456Z");
        insertNote(14, ME, "2026-12-25T05:00:00Z");
        insertNote(20, OTHER, "2026-12-28T05:00:00Z");

        List<String> ids = new ArrayList<>();
        String cursor = null;
        do {
            MockHttpServletRequestBuilder request = get(PATH).param("size", "2");
            String body = send(cursor == null ? request : request.param("cursor", cursor))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            ids.addAll(JsonPath.<List<String>>read(body, "$.data.notes[*].id"));
            cursor = JsonPath.read(body, "$.data.nextCursor");
        } while (cursor != null);

        assertThat(ids).containsExactly("10", "13", "12", "11", "14");
    }

    @Test
    @DisplayName("녹음 날짜는 한국 시간으로 내려주고, 노트가 없으면 빈 목록이다")
    void listFormat() throws Exception {
        send(get(PATH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.notes").isEmpty())
                .andExpect(jsonPath("$.data.nextCursor").isEmpty());

        insertNote(10, ME, "2026-12-26T05:00:00Z");
        send(get(PATH))
                .andExpect(jsonPath("$.data.notes[0].recordedAt").value("2026-12-26T14:00:00+09:00"))
                .andExpect(jsonPath("$.data.notes[0].durationMs").value(1800000));
    }

    @Test
    @DisplayName("녹음·원문·요약 상태를 노트 상태 하나로 합친다")
    void listStatus() throws Exception {
        String[][] cases = {
                {"RECORDING", "WAITING", "WAITING", "RECORDING"},
                {"PAUSED", "PROCESSING", "WAITING", "RECORDING"},
                {"STOPPED", "WAITING", "WAITING", "PROCESSING"},
                {"STOPPED", "COMPLETED", "WAITING", "PROCESSING"},
                {"STOPPED", "COMPLETED", "PROCESSING", "PROCESSING"},
                {"STOPPED", "COMPLETED", "COMPLETED", "COMPLETED"},
                {"STOPPED", "FAILED", "WAITING", "FAILED"},
                {"STOPPED", "COMPLETED", "FAILED", "FAILED"},
                {"STOPPED", "NO_SPEECH", "WAITING", "COMPLETED"},
        };
        insertNote(10, ME, "2026-12-26T05:00:00Z");
        for (String[] c : cases) {
            setStates(10, c[0], c[1], c[2]);
            send(get(PATH)).andExpect(jsonPath("$.data.notes[0].status").value(c[3]));
        }
    }

    @Test
    @DisplayName("잘못된 커서와 개수는 400")
    void listInvalid() throws Exception {
        for (String cursor : new String[]{"", "abc", "!!", "MjAyNg"}) {
            send(get(PATH).param("cursor", cursor)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        for (String size : new String[]{"0", "101", "abc"}) {
            send(get(PATH).param("size", size)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.principal(() -> String.valueOf(ME)));
    }

    private void insertNote(long id, long userId, String recordedAt) {
        jdbc.update("""
                INSERT INTO notes (id, user_id, title, recording_state, transcript_status, summary_status,
                                   duration_ms, recorded_at)
                VALUES (?, ?, '출시 범위 회의', 'STOPPED', 'COMPLETED', 'COMPLETED', 1800000, ?::timestamptz)
                """, id, userId, recordedAt);
    }

    private void setStates(long id, String recording, String transcript, String summary) {
        jdbc.update("UPDATE notes SET recording_state = ?, transcript_status = ?, summary_status = ? WHERE id = ?",
                recording, transcript, summary, id);
    }
}
