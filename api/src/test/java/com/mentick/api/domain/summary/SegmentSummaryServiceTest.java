package com.mentick.api.domain.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.mentick.common.port.LlmClient;
import com.mentick.core.segment.SegmentSummaryService;
import com.mentick.storage.summary.SegmentStatus;
import com.mentick.storage.summary.SegmentSummary;
import com.mentick.storage.summary.SegmentSummaryRepository;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserRepository;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// 유니크 제약과 잠금을 확인하려고 실제 PostgreSQL을 쓴다.
@SpringBootTest
@ActiveProfiles("local")
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class SegmentSummaryServiceTest {

    private static final long MINUTE = 60_000;
    private static final long NOTE_ID = 1L;

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @Autowired SegmentSummaryService service;
    @Autowired SegmentSummaryRepository summaries;
    @Autowired UserRepository userRepository;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean LlmClient llm;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM notes");
        jdbc.update("DELETE FROM users");
        Long userId = userRepository.save(User.createWithGoogle("sub", "mentick@gmail.com", "멘틱")).getId();
        jdbc.update("INSERT INTO notes (id, user_id, title) VALUES (?, ?, '테스트')", NOTE_ID, userId);
        given(llm.updateRollingSummary(any(), any()))
                .willReturn("{\"topic\":\"주제\",\"content\":\"요약\"}");
    }

    @Test
    @DisplayName("3분을 채운 구간마다 요약을 만들고, 3분이 안 된 마지막 구간은 만들지 않는다")
    void onlyCompletedSegments() {
        sentence(1, 10_000, "첫 구간 발언");
        sentence(2, 3 * MINUTE + 5_000, "둘째 구간 발언");
        sentence(3, 6 * MINUTE + 1_000, "아직 끝나지 않은 구간");

        int created = service.summarizeCompletedSegments(NOTE_ID, 6 * MINUTE + 30_000);

        assertThat(created).isEqualTo(2);
        List<SegmentSummary> saved = summaries.findByNoteIdOrderBySeq(NOTE_ID);
        assertThat(saved).extracting(SegmentSummary::getSeq).containsExactly(1, 2);
        assertThat(saved.get(0).getStartMs()).isZero();
        assertThat(saved.get(0).getEndMs()).isEqualTo(3 * MINUTE);
        assertThat(saved.get(0).getTopic()).isEqualTo("주제");
    }

    @Test
    @DisplayName("문장이 없는 구간은 AI를 부르지 않고 NO_SPEECH로 저장하며, 다음 구간 요약은 계속 만든다")
    void noSpeechSegment() {
        sentence(1, 3 * MINUTE + 1_000, "둘째 구간에만 발언");

        service.summarizeCompletedSegments(NOTE_ID, 6 * MINUTE);

        List<SegmentSummary> saved = summaries.findByNoteIdOrderBySeq(NOTE_ID);
        assertThat(saved).extracting(SegmentSummary::getStatus)
                .containsExactly(SegmentStatus.NO_SPEECH, SegmentStatus.COMPLETED);
        verify(llm).updateRollingSummary(isNull(), any());
    }

    @Test
    @DisplayName("구간 경계에 걸친 문장은 시작한 구간에 들어가고, 바로 앞 요약을 이어서 AI에 넘긴다")
    void boundarySentenceAndPreviousSummary() {
        sentence(1, 3 * MINUTE - 1_000, "경계 직전에 시작한 긴 문장");
        sentence(2, 3 * MINUTE + 1_000, "다음 구간 문장");

        service.summarizeCompletedSegments(NOTE_ID, 6 * MINUTE);

        verify(llm).updateRollingSummary(isNull(), org.mockito.ArgumentMatchers.eq("경계 직전에 시작한 긴 문장"));
        verify(llm).updateRollingSummary(
                org.mockito.ArgumentMatchers.contains("요약"), org.mockito.ArgumentMatchers.eq("다음 구간 문장"));
    }

    @Test
    @DisplayName("같은 시각으로 여러 번 불러도 구간마다 한 건만 저장하고 AI를 다시 부르지 않는다")
    void repeatedCallIsIdempotent() {
        sentence(1, 1_000, "발언");

        service.summarizeCompletedSegments(NOTE_ID, 3 * MINUTE);
        int again = service.summarizeCompletedSegments(NOTE_ID, 3 * MINUTE);

        assertThat(again).isZero();
        assertThat(summaries.findByNoteIdOrderBySeq(NOTE_ID)).hasSize(1);
        verify(llm, org.mockito.Mockito.times(1)).updateRollingSummary(any(), any());
    }

    @Test
    @DisplayName("동시에 불러도 구간마다 한 건만 저장된다")
    void concurrentCallsStoreOnce() throws Exception {
        sentence(1, 1_000, "발언");
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return service.summarizeCompletedSegments(NOTE_ID, 3 * MINUTE);
            }));
        }
        start.countDown();
        int totalCreated = 0;
        for (Future<Integer> result : results) {
            totalCreated += result.get();
        }
        pool.shutdown();

        assertThat(totalCreated).isEqualTo(1);
        assertThat(summaries.findByNoteIdOrderBySeq(NOTE_ID)).hasSize(1);
    }

    @Test
    @DisplayName("AI 응답이 잘못되면 저장하지 않고 멈추며, 다음 호출에서 그 구간부터 다시 시도한다")
    void failureStopsAndResumes() {
        sentence(1, 1_000, "첫 구간");
        sentence(2, 3 * MINUTE + 1_000, "둘째 구간");
        given(llm.updateRollingSummary(any(), any())).willReturn("형식이 아닌 응답");

        assertThat(service.summarizeCompletedSegments(NOTE_ID, 6 * MINUTE)).isZero();
        assertThat(summaries.findByNoteIdOrderBySeq(NOTE_ID)).isEmpty();

        given(llm.updateRollingSummary(any(), any())).willReturn("{\"topic\":\"주제\",\"content\":\"요약\"}");
        assertThat(service.summarizeCompletedSegments(NOTE_ID, 6 * MINUTE)).isEqualTo(2);
    }

    @Test
    @DisplayName("AI 응답을 읽지 못해도 응답 내용을 로그에 남기지 않고, 저장 없이 멈춘다")
    void unreadableResponseIsNotLogged(CapturedOutput output) {
        sentence(1, 1_000, "발언");
        given(llm.updateRollingSummary(any(), any())).willReturn("극비 회의 내용 {깨진 응답");

        assertThat(service.summarizeCompletedSegments(NOTE_ID, 3 * MINUTE)).isZero();

        assertThat(summaries.findByNoteIdOrderBySeq(NOTE_ID)).isEmpty();
        assertThat(output.getAll()).contains("구간 요약 실패").doesNotContain("극비 회의 내용");
    }

    @Test
    @DisplayName("AI가 null 응답을 줘도 예외로 터지지 않고 저장 없이 멈춘다")
    void nullResponseStopsWithoutSaving() {
        sentence(1, 1_000, "발언");
        given(llm.updateRollingSummary(any(), any())).willReturn("null");

        assertThat(service.summarizeCompletedSegments(NOTE_ID, 3 * MINUTE)).isZero();
        assertThat(summaries.findByNoteIdOrderBySeq(NOTE_ID)).isEmpty();
    }

    @Test
    @DisplayName("AI가 200자를 넘는 주제를 줘도 잘라서 저장하고, 뒤 구간도 계속 만든다")
    void longTopicIsTruncated() {
        sentence(1, 1_000, "첫 구간");
        sentence(2, 3 * MINUTE + 1_000, "둘째 구간");
        given(llm.updateRollingSummary(any(), any()))
                .willReturn("{\"topic\":\"" + "가".repeat(198) + "😀😀😀\",\"content\":\"요약\"}");

        int created = service.summarizeCompletedSegments(NOTE_ID, 6 * MINUTE);

        assertThat(created).isEqualTo(2);
        List<SegmentSummary> saved = summaries.findByNoteIdOrderBySeq(NOTE_ID);
        // 198자 + 이모지 한 개(2칸) = 200칸. 다음 이모지는 잘린다.
        assertThat(saved.get(0).getTopic()).isEqualTo("가".repeat(198) + "😀");
    }

    @Test
    @DisplayName("3분이 안 된 녹음은 아무것도 만들지 않는다")
    void shortRecording() {
        sentence(1, 1_000, "짧은 발언");

        assertThat(service.summarizeCompletedSegments(NOTE_ID, 2 * MINUTE)).isZero();
        verify(llm, never()).updateRollingSummary(any(), any());
    }

    @Test
    @DisplayName("녹음이 끝나면 3분을 못 채운 마지막 구간도 요약하고, 끝 시각은 녹음 길이로 저장한다")
    void summarizesRemainderAtEnd() {
        sentence(1, 1_000, "첫 구간");
        sentence(2, 3 * MINUTE + 1_000, "남은 끝부분");

        int created = service.summarizeAllSegments(NOTE_ID, 4 * MINUTE);

        assertThat(created).isEqualTo(2);
        List<SegmentSummary> saved = summaries.findByNoteIdOrderBySeq(NOTE_ID);
        assertThat(saved).extracting(SegmentSummary::getSeq).containsExactly(1, 2);
        assertThat(saved.get(1).getStartMs()).isEqualTo(3 * MINUTE);
        assertThat(saved.get(1).getEndMs()).isEqualTo(4 * MINUTE);
        verify(llm).updateRollingSummary(org.mockito.ArgumentMatchers.contains("요약"),
                org.mockito.ArgumentMatchers.eq("남은 끝부분"));
    }

    @Test
    @DisplayName("끝부분에 발언이 없으면 AI를 부르지 않고 NO_SPEECH로 저장한다")
    void silentRemainderIsNoSpeech() {
        sentence(1, 1_000, "첫 구간");

        service.summarizeAllSegments(NOTE_ID, 4 * MINUTE);

        assertThat(summaries.findByNoteIdOrderBySeq(NOTE_ID)).extracting(SegmentSummary::getStatus)
                .containsExactly(SegmentStatus.COMPLETED, SegmentStatus.NO_SPEECH);
        verify(llm, org.mockito.Mockito.times(1)).updateRollingSummary(any(), any());
    }

    @Test
    @DisplayName("녹음 길이가 3분의 배수면 끝부분 구간은 없고, 같은 시각으로 다시 불러도 중복 저장하지 않는다")
    void exactMultipleHasNoRemainderAndIsIdempotent() {
        sentence(1, 1_000, "첫 구간");
        sentence(2, 3 * MINUTE + 1_000, "둘째 구간");

        assertThat(service.summarizeAllSegments(NOTE_ID, 6 * MINUTE)).isEqualTo(2);
        assertThat(service.summarizeAllSegments(NOTE_ID, 6 * MINUTE)).isZero();
        assertThat(summaries.findByNoteIdOrderBySeq(NOTE_ID)).hasSize(2);
    }

    @Test
    @DisplayName("녹음 중 호출은 끝부분을 만들지 않는다 (종료 뒤에만 만든다)")
    void recordingCallSkipsRemainder() {
        sentence(1, 3 * MINUTE + 1_000, "아직 진행 중인 구간");

        assertThat(service.summarizeCompletedSegments(NOTE_ID, 4 * MINUTE)).isEqualTo(1);
        assertThat(summaries.findByNoteIdOrderBySeq(NOTE_ID)).hasSize(1);
    }

    private void sentence(int seq, long startMs, String content) {
        jdbc.update("INSERT INTO transcript_sentences (id, note_id, seq, start_ms, end_ms, content) "
                + "VALUES (?, ?, ?, ?, ?, ?)", 1000L + seq, NOTE_ID, seq, startMs, startMs + 2_000, content);
    }
}
