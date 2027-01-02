package com.mentick.core.segment;

import com.mentick.common.port.LlmClient;
import com.mentick.core.text.Texts;
import com.mentick.storage.summary.SegmentStatus;
import com.mentick.storage.summary.SegmentSummary;
import com.mentick.storage.summary.SegmentSummaryRepository;
import com.mentick.storage.transcript.TranscriptSentence;
import com.mentick.storage.transcript.TranscriptSentenceRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Service
public class SegmentSummaryService {

    private static final int TOPIC_MAX = 200;

    private final TranscriptSentenceRepository sentenceRepository;
    private final SegmentSummaryRepository summaryRepository;
    private final LlmClient llmClient;
    private final TransactionTemplate transaction;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public SegmentSummaryService(TranscriptSentenceRepository sentenceRepository,
                                 SegmentSummaryRepository summaryRepository,
                                 LlmClient llmClient, PlatformTransactionManager transactionManager) {
        this.sentenceRepository = sentenceRepository;
        this.summaryRepository = summaryRepository;
        this.llmClient = llmClient;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // 녹음 중: 녹음 시간이 elapsedMs일 때, 3분을 다 채웠는데 아직 요약이 없는 구간을 순서대로 만든다. 새로 만든 구간 수를 돌려준다.
    // 3분마다 불러도, 같은 시각으로 여러 번 불러도 구간마다 한 건만 저장된다.
    // 요약에 실패하면 거기서 멈춘다. 다음에 부르면 실패한 구간부터 다시 시도한다. (뒤 구간이 앞 구간 흐름을 이어받기 때문)
    public int summarizeCompletedSegments(Long noteId, long elapsedMs) {
        return summarizeUpTo(noteId, SegmentWindow.completedCount(elapsedMs), elapsedMs);
    }

    // 녹음 종료 뒤: 3분을 못 채운 마지막 구간까지 모두 만든다. 마지막 구간의 끝 시각은 녹음 길이(totalMs)다.
    // 녹음 중에 놓친 구간이 있으면 같이 채운다. 이미 있는 구간은 다시 만들지 않는다.
    public int summarizeAllSegments(Long noteId, long totalMs) {
        return summarizeUpTo(noteId, SegmentWindow.totalCount(totalMs), totalMs);
    }

    private int summarizeUpTo(Long noteId, int lastSeq, long elapsedMs) {
        int created = 0;
        // 이미 있는 구간 번호를 한 번에 읽어, 구간마다 존재 여부를 따로 조회하지 않는다. (녹음이 길수록 쿼리가 늘어나는 것을 막는다)
        Set<Integer> existing = new HashSet<>(summaryRepository.findSeqsByNoteId(noteId));
        for (int seq = 1; seq <= lastSeq; seq++) {
            if (existing.contains(seq)) {
                continue;
            }
            try {
                if (summarize(noteId, seq, elapsedMs)) {
                    created++;
                }
            } catch (RuntimeException e) {
                log.error("구간 요약 실패, 다음 호출에서 이 구간부터 다시 시도한다: noteId={}, seq={}", noteId, seq, e);
                break;
            }
        }
        return created;
    }

    private boolean summarize(Long noteId, int seq, long elapsedMs) {
        long startMs = SegmentWindow.startMs(seq);
        // 3분을 못 채운 마지막 구간은 녹음 길이에서 끝난다. 그 구간은 끝까지의 문장을 모두 담는다.
        boolean remainder = SegmentWindow.endMs(seq) > elapsedMs;
        long endMs = remainder ? elapsedMs : SegmentWindow.endMs(seq);
        long queryToMs = remainder ? Long.MAX_VALUE : endMs;
        String transcript = joinContent(sentenceRepository.findStartedBetween(noteId, startMs, queryToMs));

        // AI 호출은 트랜잭션 밖에서 한다. (DB 연결과 잠금을 오래 쥐지 않기 위해)
        SegmentSummary summary = transcript.isBlank()
                ? SegmentSummary.noSpeech(noteId, seq, startMs, endMs)
                : ask(noteId, seq, startMs, endMs, transcript);

        return Boolean.TRUE.equals(transaction.execute(status -> {
            summaryRepository.lockNoteSegments(noteId);
            if (summaryRepository.existsByNoteIdAndSeq(noteId, seq)) {
                return false;
            }
            summaryRepository.save(summary);
            return true;
        }));
    }

    private SegmentSummary ask(Long noteId, int seq, long startMs, long endMs, String transcript) {
        String previous = summaryRepository
                .findFirstByNoteIdAndSeqLessThanAndStatusOrderBySeqDesc(noteId, seq, SegmentStatus.COMPLETED)
                .map(this::toJson)
                .orElse(null);
        String answer = llmClient.updateRollingSummary(previous, transcript);
        Summary parsed = parse(answer);
        // topic은 VARCHAR(200)이라, 넘치면 저장이 실패해 이 구간에서 계속 멈추게 된다. 저장 전에 자른다.
        return SegmentSummary.completed(noteId, seq, startMs, endMs,
                Texts.truncate(parsed.topic(), TOPIC_MAX), parsed.content());
    }

    private String joinContent(List<TranscriptSentence> sentences) {
        List<String> lines = new ArrayList<>();
        for (TranscriptSentence sentence : sentences) {
            if (!sentence.getContent().isBlank()) {
                lines.add(sentence.getContent().strip());
            }
        }
        return String.join("\n", lines);
    }

    private String toJson(SegmentSummary summary) {
        return jsonMapper.writeValueAsString(Map.of(
                "topic", Optional.ofNullable(summary.getTopic()).orElse(""),
                "content", Optional.ofNullable(summary.getContent()).orElse("")));
    }

    // AI 응답 형식: {"topic": "...", "content": "..."}. 형식 검증과 재시도는 #30에서 다룬다.
    private Summary parse(String answer) {
        Summary parsed;
        try {
            parsed = jsonMapper.readValue(answer, Summary.class);
        } catch (RuntimeException e) {
            // 원인 예외에는 AI 응답 일부가 들어 있을 수 있어 로그로 새지 않도록 메시지만 새로 만든다. (FinalSummaryJobHandler와 같은 정책)
            throw new IllegalStateException("구간 요약 응답을 읽지 못했다");
        }
        if (parsed == null || parsed.content() == null || parsed.content().isBlank()) {
            throw new IllegalStateException("구간 요약 응답에 content가 없다");
        }
        return parsed;
    }

    private record Summary(String topic, String content) {
    }
}
