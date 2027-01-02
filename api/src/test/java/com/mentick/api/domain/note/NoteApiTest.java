package com.mentick.api.domain.note;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mentick.api.domain.note.controller.NoteController;
import com.mentick.api.global.exception.GlobalExceptionHandler;
import com.mentick.common.port.AudioStorage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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
    @MockitoBean AudioStorage audioStorage;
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

    @Test
    @DisplayName("처리 중에도 한 줄 요약이 준비되면 상세 조회로 내려준다")
    void detail() throws Exception {
        insertNote(10, ME, "2026-12-26T05:00:00Z");
        setStates(10, "STOPPED", "COMPLETED", "PROCESSING");
        send(get(PATH + "/10")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.headline").isEmpty());

        jdbc.update("INSERT INTO summary_items (id, note_id, kind, position, content) VALUES (1, 10, 'POINT', 0, '주제')");
        jdbc.update("INSERT INTO summary_items (id, note_id, kind, position, content) VALUES (2, 10, 'HEADLINE', 1, '한 줄')");
        send(get(PATH + "/10"))
                .andExpect(jsonPath("$.data.id").value("10"))
                .andExpect(jsonPath("$.data.status").value("PROCESSING"))
                .andExpect(jsonPath("$.data.recordedAt").value("2026-12-26T14:00:00+09:00"))
                .andExpect(jsonPath("$.data.steps.recording").value("COMPLETED"))
                .andExpect(jsonPath("$.data.steps.transcript").value("COMPLETED"))
                .andExpect(jsonPath("$.data.steps.summary").value("PROCESSING"))
                .andExpect(jsonPath("$.data.headline").value("한 줄"));
    }

    @Test
    @DisplayName("실패한 단계만 3회까지 다시 시도할 수 있다")
    void detailRetry() throws Exception {
        insertNote(10, ME, "2026-12-26T05:00:00Z");
        // 원문 상태, 요약 상태, 원문 재시도, 요약 재시도, retrying, retryable
        Object[][] cases = {
                {"FAILED", "WAITING", 0, 0, false, true},
                {"FAILED", "WAITING", 3, 0, false, false},
                {"PROCESSING", "WAITING", 1, 0, true, false},
                {"COMPLETED", "PROCESSING", 1, 0, false, false},
                {"COMPLETED", "PROCESSING", 0, 1, true, false},
                {"COMPLETED", "FAILED", 3, 2, false, true},
                {"COMPLETED", "FAILED", 0, 3, false, false},
                {"NO_SPEECH", "WAITING", 0, 0, false, false},
        };
        for (Object[] c : cases) {
            setStates(10, "STOPPED", (String) c[0], (String) c[1]);
            jdbc.update("UPDATE notes SET transcript_retry_count = ?, summary_retry_count = ?", c[2], c[3]);
            send(get(PATH + "/10"))
                    .andExpect(jsonPath("$.data.retrying").value(c[4]))
                    .andExpect(jsonPath("$.data.retryable").value(c[5]));
        }
    }

    @Test
    @DisplayName("없거나 다른 사람의 노트는 상세 조회할 수 없다")
    void detailNotFound() throws Exception {
        insertNote(20, OTHER, "2026-12-26T05:00:00Z");
        for (String id : new String[]{"20", "999"}) {
            expectNotFound(send(get(PATH + "/" + id)));
        }
        send(get(PATH + "/abc")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("제목을 고치면 앞뒤 공백을 지우고 사용자가 고친 제목으로 표시한다")
    void updateTitle() throws Exception {
        insertNote(10, ME, "2026-12-26T05:00:00Z");

        sendTitle(10, "  1차 출시 회의 ").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("10"))
                .andExpect(jsonPath("$.data.title").value("1차 출시 회의"));
        assertThat(jdbc.queryForMap("SELECT title, title_edited, duration_ms FROM notes WHERE id = 10"))
                .containsEntry("title", "1차 출시 회의")
                .containsEntry("title_edited", true)
                .containsEntry("duration_ms", 1800000L);

        sendTitle(10, " " + "가".repeat(100) + " ").andExpect(status().isOk());
    }

    @Test
    @DisplayName("제목이 비었거나 100자를 넘거나 저장할 수 없는 문자가 있으면 400, 없거나 다른 사람의 노트는 404")
    void updateTitleInvalid() throws Exception {
        insertNote(10, ME, "2026-12-26T05:00:00Z");
        insertNote(20, OTHER, "2026-12-26T05:00:00Z");

        for (String title : new String[]{"", "   ", "가".repeat(101), "a\\u0000b"}) {
            sendTitle(10, title).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        expectNotFound(sendTitle(20, "남의 노트"));
        expectNotFound(sendTitle(999, "없는 노트"));
        assertThat(jdbc.queryForList("SELECT DISTINCT title FROM notes", String.class)).containsExactly("출시 범위 회의");
    }

    private ResultActions sendTitle(long id, String title) throws Exception {
        return send(patch(PATH + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\": \"" + title + "\"}"));
    }

    @Test
    @DisplayName("처리 중인 노트도 원문, 요약, 할 일, 녹음 파일까지 삭제한다")
    void deleteNote() throws Exception {
        insertNote(10, ME, "2026-12-26T05:00:00Z");
        insertNote(11, ME, "2026-12-26T05:00:00Z");
        setStates(10, "STOPPED", "COMPLETED", "PROCESSING");
        jdbc.update("UPDATE notes SET audio_key = 'audio/10.webm' WHERE id = 10");
        jdbc.update("INSERT INTO transcript_sentences VALUES (1, 10, 1, 0, 1000, '문장')");
        jdbc.update("INSERT INTO summary_items (id, note_id, kind, position, content) VALUES (1, 10, 'POINT', 0, '주제')");
        jdbc.update("INSERT INTO tasks (id, note_id, content) VALUES (1, 10, '할 일')");

        send(delete(PATH + "/10")).andExpect(status().isOk());

        verify(audioStorage).delete("audio/10.webm");
        assertThat(jdbc.queryForList("SELECT id FROM notes", Long.class)).containsExactly(11L);
        for (String table : new String[]{"transcript_sentences", "summary_items", "tasks"}) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class)).isZero();
        }
        expectNotFound(send(delete(PATH + "/10")));
    }

    @Test
    @DisplayName("녹음 중이면 409, 다른 사람의 노트는 404이고 지우지 않는다")
    void deleteRejected() throws Exception {
        insertNote(10, ME, "2026-12-26T05:00:00Z");
        insertNote(20, OTHER, "2026-12-26T05:00:00Z");
        jdbc.update("UPDATE notes SET audio_key = 'audio.webm'");
        for (String state : new String[]{"RECORDING", "PAUSED"}) {
            setStates(10, state, "WAITING", "WAITING");
            send(delete(PATH + "/10")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("RECORDING_IN_PROGRESS"));
        }
        expectNotFound(send(delete(PATH + "/20")));

        verify(audioStorage, never()).delete(any());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notes", Integer.class)).isEqualTo(2);
    }

    @Test
    @DisplayName("녹음 파일을 지우지 못하면 노트도 남는다")
    void deleteAudioFailed() throws Exception {
        insertNote(10, ME, "2026-12-26T05:00:00Z");
        jdbc.update("UPDATE notes SET audio_key = 'audio/10.webm'");
        willThrow(new IllegalStateException("S3 오류")).given(audioStorage).delete("audio/10.webm");

        send(delete(PATH + "/10")).andExpect(status().isInternalServerError());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notes", Integer.class)).isEqualTo(1);
    }

    private static void expectNotFound(ResultActions result) throws Exception {
        result.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOTE_NOT_FOUND"));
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
