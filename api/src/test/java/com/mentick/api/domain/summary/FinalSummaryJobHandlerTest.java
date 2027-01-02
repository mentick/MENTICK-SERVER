package com.mentick.api.domain.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.mentick.common.exception.CustomException;
import com.mentick.common.port.LlmClient;
import com.mentick.core.job.FinalSummaryJobHandler;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserRepository;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// 노트 기준 덮어쓰기와 삭제 경합은 실제 PostgreSQL이어야 확인할 수 있다.
@SpringBootTest(properties = "mentick.job.worker.enabled=false")
@ActiveProfiles("local")
@Testcontainers
class FinalSummaryJobHandlerTest {

    private static final long NOTE_ID = 1L;
    private static final String PAYLOAD = "{\"noteId\":1}";
    private static final String FINAL_SUMMARY = """
            {"title":"출시 회의","headline":"출시일을 1월 9일로 확정했다",
             "points":[{"topic":"일정","content":"출시는 1월 9일"},{"topic":"QA","content":"금요일까지 점검"}],
             "decisions":["출시일 1월 9일 유지"]}""";
    private static final String TASKS = """
            {"tasks":[
              {"content":"QA 점검","assignee":"민수","dueDate":"2027-01-08","dueTime":"15:00","sourceSeq":2},
              {"content":"배포 공지","assignee":null,"dueDate":null,"dueTime":"09:00","sourceSeq":99}]}""";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @Autowired FinalSummaryJobHandler handler;
    @Autowired UserRepository userRepository;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean LlmClient llm;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM notes");
        jdbc.update("DELETE FROM users");
        Long userId = userRepository.save(User.createWithGoogle("sub", "mentick@gmail.com", "멘틱")).getId();
        jdbc.update("INSERT INTO notes (id, user_id, title, summary_status) VALUES (?, ?, '임시 제목', 'WAITING')",
                NOTE_ID, userId);
        jdbc.update("INSERT INTO transcript_sentences (id, note_id, seq, start_ms, end_ms, content) VALUES "
                + "(1, ?, 1, 1000, 2000, '출시는 언제로 할까요'), (2, ?, 2, 5000, 7000, '민수님이 QA를 점검해 주세요')",
                NOTE_ID, NOTE_ID);
        given(llm.createFinalSummary(any(), any())).willReturn(FINAL_SUMMARY);
        given(llm.extractTasks(any(), any())).willReturn(TASKS);
    }

    @Test
    @DisplayName("한 줄 요약·핵심 내용·결정 사항·제목·할 일을 저장하고 노트를 COMPLETED로 바꾼다")
    void savesEverything() {
        handler.handle(PAYLOAD);

        assertThat(items("HEADLINE")).containsExactly("출시일을 1월 9일로 확정했다");
        assertThat(items("POINT")).containsExactly("출시는 1월 9일", "금요일까지 점검");
        assertThat(items("DECISION")).containsExactly("출시일 1월 9일 유지");
        Map<String, Object> note = jdbc.queryForMap("SELECT title, summary_status FROM notes WHERE id = ?", NOTE_ID);
        assertThat(note).containsEntry("title", "출시 회의").containsEntry("summary_status", "COMPLETED");

        List<Map<String, Object>> tasks = jdbc.queryForList("SELECT * FROM tasks WHERE note_id = ? ORDER BY content", NOTE_ID);
        assertThat(tasks).hasSize(2);
        Map<String, Object> qa = tasks.get(1);
        assertThat(qa).containsEntry("assignee_text", "민수").containsEntry("source_seq", 2)
                .containsEntry("source_start_ms", 5000L);
        assertThat(qa.get("due_date").toString()).isEqualTo("2027-01-08");
    }

    @Test
    @DisplayName("언급이 없는 값은 추정하지 않는다: 없는 근거 문장과 날짜 없는 시간은 비운다")
    void doesNotGuessMissingValues() {
        handler.handle(PAYLOAD);

        Map<String, Object> notice = jdbc.queryForMap(
                "SELECT * FROM tasks WHERE note_id = ? AND content = '배포 공지'", NOTE_ID);
        assertThat(notice.get("assignee_text")).isNull();
        assertThat(notice.get("due_date")).isNull();
        assertThat(notice.get("due_time")).isNull();
        assertThat(notice.get("source_seq")).isNull();
        assertThat(notice.get("source_start_ms")).isNull();
    }

    @Test
    @DisplayName("직접 고친 제목은 AI 제목으로 덮어쓰지 않는다")
    void keepsEditedTitle() {
        jdbc.update("UPDATE notes SET title = '내가 고친 제목', title_edited = TRUE WHERE id = ?", NOTE_ID);

        handler.handle(PAYLOAD);

        assertThat(jdbc.queryForObject("SELECT title FROM notes WHERE id = ?", String.class, NOTE_ID))
                .isEqualTo("내가 고친 제목");
    }

    @Test
    @DisplayName("같은 작업을 두 번 실행해도 결과가 한 번만 저장되고 AI는 한 번만 부른다")
    void runningTwiceStoresOnce() {
        handler.handle(PAYLOAD);
        handler.handle(PAYLOAD);

        assertThat(count("summary_items")).isEqualTo(4);
        assertThat(count("tasks")).isEqualTo(2);
        verify(llm, times(1)).createFinalSummary(any(), any());
    }

    @Test
    @DisplayName("완료 기록 없이 다시 실행돼도(상태가 PROCESSING으로 남은 경우) 노트 기준으로 덮어써서 한 번만 남는다")
    void overwritesWhenRerunBeforeCompletion() {
        handler.handle(PAYLOAD);
        jdbc.update("UPDATE notes SET summary_status = 'PROCESSING' WHERE id = ?", NOTE_ID);

        handler.handle(PAYLOAD);

        assertThat(count("summary_items")).isEqualTo(4);
        assertThat(count("tasks")).isEqualTo(2);
    }

    @Test
    @DisplayName("대화가 없으면 AI를 부르지 않고 요약 없이 완료한다")
    void completesWithoutSummaryWhenNoSpeech() {
        jdbc.update("DELETE FROM transcript_sentences");

        handler.handle(PAYLOAD);

        verify(llm, never()).createFinalSummary(any(), any());
        assertThat(count("summary_items")).isZero();
        assertThat(jdbc.queryForObject("SELECT summary_status FROM notes WHERE id = ?", String.class, NOTE_ID))
                .isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("할 일 추출이 실패하면 한 줄 요약은 남기되 노트는 완료로 바꾸지 않고, 다시 실행하면 이어서 완성한다")
    void headlineSavedFirstAndRetryCompletes() {
        given(llm.extractTasks(any(), any())).willThrow(new IllegalStateException("AI 오류"));

        assertThatThrownBy(() -> handler.handle(PAYLOAD)).isInstanceOf(IllegalStateException.class);

        assertThat(items("HEADLINE")).containsExactly("출시일을 1월 9일로 확정했다");
        assertThat(items("POINT")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT summary_status FROM notes WHERE id = ?", String.class, NOTE_ID))
                .isEqualTo("PROCESSING");

        willReturn(TASKS).given(llm).extractTasks(any(), any());
        handler.handle(PAYLOAD);

        assertThat(items("HEADLINE")).hasSize(1);
        assertThat(count("tasks")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT summary_status FROM notes WHERE id = ?", String.class, NOTE_ID))
                .isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("AI가 돌려준 원문 줄 번호를 붙여 넘기고, 끝난 구간 요약만 흐름으로 넘긴다")
    void passesNumberedTranscriptAndSegments() {
        jdbc.update("INSERT INTO segment_summaries (id, note_id, seq, start_ms, end_ms, status, topic, content) VALUES "
                + "(1, ?, 1, 0, 180000, 'COMPLETED', '일정', '출시일 논의'), (2, ?, 2, 180000, 360000, 'NO_SPEECH', NULL, NULL)",
                NOTE_ID, NOTE_ID);

        handler.handle(PAYLOAD);

        verify(llm).createFinalSummary(contains("출시일 논의"), contains("[2] 민수님이 QA를 점검해 주세요"));
    }

    @Test
    @DisplayName("3분을 못 채운 마지막 구간도 요약해서 전체 요약에 흐름으로 넘긴다")
    void summarizesRemainderBeforeFinalSummary() {
        jdbc.update("UPDATE notes SET duration_ms = 200000 WHERE id = ?", NOTE_ID);
        jdbc.update("UPDATE transcript_sentences SET start_ms = 190000, end_ms = 192000 WHERE seq = 2");
        given(llm.updateRollingSummary(any(), any())).willReturn("{\"topic\":\"구간 주제\",\"content\":\"구간 내용\"}");

        handler.handle(PAYLOAD);

        assertThat(count("segment_summaries")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT end_ms FROM segment_summaries WHERE seq = 2", Long.class))
                .isEqualTo(200_000L);
        verify(llm).createFinalSummary(contains("구간 내용"), any());
    }

    @Test
    @DisplayName("삭제된 노트의 작업은 AI를 부르지 않고 끝낸다")
    void skipsDeletedNote() {
        jdbc.update("DELETE FROM notes WHERE id = ?", NOTE_ID);

        handler.handle(PAYLOAD);

        verify(llm, never()).createFinalSummary(any(), any());
    }

    @Test
    @DisplayName("AI 응답을 기다리는 사이 노트가 삭제되면 결과를 저장하지 않는다")
    void dropsResultWhenNoteDeletedDuringCall() {
        given(llm.createFinalSummary(any(), any())).willAnswer(invocation -> {
            jdbc.update("DELETE FROM notes WHERE id = ?", NOTE_ID);
            return FINAL_SUMMARY;
        });

        handler.handle(PAYLOAD);

        verify(llm, never()).extractTasks(any(), any());
        assertThat(count("summary_items")).isZero();
        assertThat(count("tasks")).isZero();
    }

    @Test
    @DisplayName("AI를 기다리는 사이 다른 실행이 먼저 완료했다면 그 결과를 덮어쓰지 않는다")
    void doesNotOverwriteWhenAnotherRunCompletedFirst() {
        willAnswer(invocation -> {
            jdbc.update("UPDATE notes SET summary_status = 'COMPLETED' WHERE id = ?", NOTE_ID);
            return TASKS;
        }).given(llm).extractTasks(any(), any());

        handler.handle(PAYLOAD);

        // 한 줄 요약은 이미 저장했지만, 마지막 저장은 COMPLETED를 보고 건너뛴다.
        assertThat(items("POINT")).isEmpty();
        assertThat(count("tasks")).isZero();
    }

    @Test
    @DisplayName("다른 실행이 한 줄 요약을 바꿔 놓아도, 완료할 때 같은 응답의 한 줄 요약으로 맞춘다")
    void finalSaveRewritesHeadlineFromSameResponse() {
        willAnswer(invocation -> {
            jdbc.update("UPDATE summary_items SET content = '다른 실행의 한 줄 요약' WHERE kind = 'HEADLINE'");
            return TASKS;
        }).given(llm).extractTasks(any(), any());

        handler.handle(PAYLOAD);

        assertThat(items("HEADLINE")).containsExactly("출시일을 1월 9일로 확정했다");
        assertThat(items("POINT")).containsExactly("출시는 1월 9일", "금요일까지 점검");
    }

    @Test
    @DisplayName("최종 실패하면 노트를 FAILED로 바꾸지만, 이미 COMPLETED인 노트는 덮어쓰지 않는다")
    void onFailedDoesNotOverwriteCompleted() {
        handler.onFailed(PAYLOAD);
        assertThat(jdbc.queryForObject("SELECT summary_status FROM notes WHERE id = ?", String.class, NOTE_ID))
                .isEqualTo("FAILED");

        jdbc.update("UPDATE notes SET summary_status = 'COMPLETED' WHERE id = ?", NOTE_ID);
        handler.onFailed(PAYLOAD);
        assertThat(jdbc.queryForObject("SELECT summary_status FROM notes WHERE id = ?", String.class, NOTE_ID))
                .isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("payload에 noteId가 없으면 재시도하지 않는 오류로 실패하고, 메시지에 payload를 담지 않는다")
    void invalidPayloadIsNotRetryable() {
        assertThatThrownBy(() -> handler.handle("{\"secret\":\"회의 내용\"}"))
                .isInstanceOfSatisfying(CustomException.class, e -> {
                    assertThat(e.getErrorCode().retryable()).isFalse();
                    assertThat(e.getMessage()).doesNotContain("회의 내용");
                });
        handler.onFailed("not json");
    }

    private List<String> items(String kind) {
        return jdbc.queryForList(
                "SELECT content FROM summary_items WHERE note_id = ? AND kind = ? ORDER BY position",
                String.class, NOTE_ID, kind);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
