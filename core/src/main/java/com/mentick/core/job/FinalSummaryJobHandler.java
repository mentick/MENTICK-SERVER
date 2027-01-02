package com.mentick.core.job;

import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.common.port.LlmClient;
import com.mentick.core.segment.SegmentSummaryService;
import com.mentick.core.text.Texts;
import com.mentick.storage.note.NoteRepository;
import com.mentick.storage.note.SummaryStatus;
import com.mentick.storage.summary.SegmentStatus;
import com.mentick.storage.summary.SegmentSummary;
import com.mentick.storage.summary.SegmentSummaryRepository;
import com.mentick.storage.summary.SummaryItem;
import com.mentick.storage.summary.SummaryItemRepository;
import com.mentick.storage.summary.SummaryKind;
import com.mentick.storage.task.Task;
import com.mentick.storage.task.TaskRepository;
import com.mentick.storage.transcript.TranscriptSentence;
import com.mentick.storage.transcript.TranscriptSentenceRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

// 녹음이 끝난 뒤 한 줄 요약 → 전체 요약·제목 → 할 일 순서로 만들어 저장한다. payload: {"noteId": 123}
// 화면 기준 상태는 notes.summary_status(WAITING → PROCESSING → COMPLETED/FAILED)이고, jobs 상태는 내부 실행용이다.
// 로그에는 noteId만 남긴다. payload와 원문, AI 응답에는 회의 내용이 들어 있기 때문이다.
@Slf4j
@Component
public class FinalSummaryJobHandler implements JobHandler {

    private static final int TITLE_MAX = 100;
    private static final int TOPIC_MAX = 200;
    private static final int ASSIGNEE_MAX = 100;

    private final NoteRepository noteRepository;
    private final TranscriptSentenceRepository sentenceRepository;
    private final SegmentSummaryRepository segmentRepository;
    private final SummaryItemRepository summaryItemRepository;
    private final TaskRepository taskRepository;
    private final LlmClient llmClient;
    private final SegmentSummaryService segmentSummaryService;
    private final TransactionTemplate transaction;
    private final JsonMapper jsonMapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    public FinalSummaryJobHandler(NoteRepository noteRepository, TranscriptSentenceRepository sentenceRepository,
                                  SegmentSummaryRepository segmentRepository,
                                  SummaryItemRepository summaryItemRepository, TaskRepository taskRepository,
                                  LlmClient llmClient, SegmentSummaryService segmentSummaryService,
                                  PlatformTransactionManager transactionManager) {
        this.noteRepository = noteRepository;
        this.sentenceRepository = sentenceRepository;
        this.segmentRepository = segmentRepository;
        this.summaryItemRepository = summaryItemRepository;
        this.taskRepository = taskRepository;
        this.llmClient = llmClient;
        this.segmentSummaryService = segmentSummaryService;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public JobType type() {
        return JobType.FINAL_SUMMARY;
    }

    @Override
    public void handle(String payloadJson) {
        Long noteId = parseNoteId(payloadJson);

        Optional<SummaryStatus> status = noteRepository.findSummaryStatus(noteId);
        if (status.isEmpty()) {
            log.info("노트가 없어 전체 요약을 건너뛴다(삭제됨): noteId={}", noteId);
            return;
        }
        if (status.get() == SummaryStatus.COMPLETED) {
            // 같은 작업이 다시 실행된 경우. 이미 결과가 있으므로 AI를 다시 부르지 않는다.
            log.info("이미 완료된 노트라 전체 요약을 건너뛴다: noteId={}", noteId);
            return;
        }
        noteRepository.changeSummaryStatus(noteId, SummaryStatus.PROCESSING, Instant.now());

        List<TranscriptSentence> sentences = sentenceRepository.findStartedBetween(noteId, 0, Long.MAX_VALUE);
        String transcript = numberedTranscript(sentences);
        if (transcript.isBlank()) {
            // 대화가 없거나 너무 적으면 요약 없이 완료한다. (AI를 부르지 않는다)
            boolean saved = saveResult(noteId, null, null, List.of());
            log.info("원문이 없어 요약 없이 완료한다: noteId={}, saved={}", noteId, saved);
            return;
        }

        // 3분을 못 채운 마지막 구간과 녹음 중에 놓친 구간을 채운다. 실패해도 전체 요약은 원문 전체로 만들 수 있어 작업을 멈추지 않는다.
        noteRepository.findDurationMs(noteId)
                .ifPresent(durationMs -> segmentSummaryService.summarizeAllSegments(noteId, durationMs));

        // AI 호출은 트랜잭션 밖에서 한다. (DB 연결과 잠금을 오래 쥐지 않기 위해)
        String finalSummaryJson = llmClient.createFinalSummary(rollingSummaryJson(noteId), transcript);
        FinalSummary summary = parse(finalSummaryJson, FinalSummary.class);
        if (summary == null || isBlank(summary.headline())) {
            throw new IllegalStateException("전체 요약 응답에 headline이 없다");
        }
        // 한 줄 요약은 할 일 추출을 기다리지 않고 먼저 저장한다.
        if (!saveHeadline(noteId, summary.headline().strip())) {
            log.info("저장하기 전에 노트가 삭제돼 결과를 버린다: noteId={}", noteId);
            return;
        }

        String tasksJson = llmClient.extractTasks(finalSummaryJson, transcript);
        TaskList taskList = parse(tasksJson, TaskList.class);
        boolean saved = saveResult(noteId, summary, taskList, sentences);
        log.info("전체 요약과 할 일 저장: noteId={}, saved={}", noteId, saved);
    }

    // 최종 실패로 끝났을 때만 불린다. 이미 완료된 노트는 실패로 바꾸지 않는다. (changeSummaryStatus가 걸러 낸다)
    @Override
    public void onFailed(String payloadJson) {
        Long noteId;
        try {
            noteId = parseNoteId(payloadJson);
        } catch (CustomException e) {
            log.error("payload를 읽을 수 없어 노트 상태를 바꾸지 못한다");
            return;
        }
        int changed = noteRepository.changeSummaryStatus(noteId, SummaryStatus.FAILED, Instant.now());
        log.info("전체 요약 최종 실패 반영: noteId={}, changed={}", noteId, changed > 0);
    }

    private boolean saveHeadline(Long noteId, String headline) {
        return Boolean.TRUE.equals(transaction.execute(status -> {
            if (!lockedAndWritable(noteId)) {
                return false;
            }
            summaryItemRepository.deleteByNoteIdAndKinds(noteId, EnumSet.of(SummaryKind.HEADLINE));
            summaryItemRepository.save(new SummaryItem(noteId, SummaryKind.HEADLINE, null, 1, headline));
            return true;
        }));
    }

    // 노트 기준으로 덮어쓴다. 삭제됐거나 이미 완료된 노트면 저장하지 않고 false. summary가 null이면 내용 없이 완료만 기록한다.
    // 한 줄 요약도 여기서 다시 저장한다. 두 실행이 교차해도 완료된 결과는 항상 한 응답의 세트가 된다.
    private boolean saveResult(Long noteId, FinalSummary summary, TaskList taskList,
                               List<TranscriptSentence> sentences) {
        return Boolean.TRUE.equals(transaction.execute(status -> {
            if (!lockedAndWritable(noteId)) {
                return false;
            }
            summaryItemRepository.deleteByNoteIdAndKinds(noteId, EnumSet.allOf(SummaryKind.class));
            taskRepository.deleteByNoteId(noteId);
            if (summary != null) {
                summaryItemRepository.saveAll(items(noteId, summary));
            }
            if (taskList != null) {
                taskRepository.saveAll(tasks(noteId, taskList, sentences));
            }
            String title = summary == null ? null : Texts.truncate(summary.title(), TITLE_MAX);
            noteRepository.completeSummary(noteId, title, Instant.now());
            return true;
        }));
    }

    // 노트를 잠근 뒤 최신 상태를 확인한다. 삭제됐거나 이미 COMPLETED면 저장하지 않는다.
    // (진입할 때의 확인은 AI를 기다리는 사이 낡은 정보가 된다. FAILED는 늦게 도착한 정상 결과이므로 저장을 허용한다)
    private boolean lockedAndWritable(Long noteId) {
        return noteRepository.findSummaryStatusForUpdate(noteId)
                .map(status -> !SummaryStatus.COMPLETED.name().equals(status))
                .orElse(false);
    }

    private List<SummaryItem> items(Long noteId, FinalSummary summary) {
        List<SummaryItem> items = new ArrayList<>();
        items.add(new SummaryItem(noteId, SummaryKind.HEADLINE, null, 1, summary.headline().strip()));
        int position = 1;
        for (Point point : nullToEmpty(summary.points())) {
            if (point != null && !isBlank(point.content())) {
                items.add(new SummaryItem(noteId, SummaryKind.POINT, Texts.truncate(point.topic(), TOPIC_MAX),
                        position++, point.content().strip()));
            }
        }
        position = 1;
        for (String decision : nullToEmpty(summary.decisions())) {
            if (!isBlank(decision)) {
                items.add(new SummaryItem(noteId, SummaryKind.DECISION, null, position++, decision.strip()));
            }
        }
        return items;
    }

    private List<Task> tasks(Long noteId, TaskList taskList, List<TranscriptSentence> sentences) {
        Map<Integer, Long> startBySeq = new HashMap<>();
        sentences.forEach(s -> startBySeq.put(s.getSeq(), s.getStartMs()));

        List<Task> tasks = new ArrayList<>();
        for (TaskItem item : nullToEmpty(taskList.tasks())) {
            if (item == null || isBlank(item.content())) {
                continue;
            }
            // 근거 문장이 실제로 있을 때만 시각을 남긴다. 없으면 추정하지 않고 비운다.
            Long sourceStartMs = item.sourceSeq() == null ? null : startBySeq.get(item.sourceSeq());
            Integer sourceSeq = sourceStartMs == null ? null : item.sourceSeq();
            LocalDate dueDate = parseDate(item.dueDate());
            LocalTime dueTime = dueDate == null ? null : parseTime(item.dueTime());
            tasks.add(new Task(noteId, item.content().strip(), Texts.truncate(blankToNull(item.assignee()), ASSIGNEE_MAX),
                    dueDate, dueTime, sourceSeq, sourceStartMs));
        }
        return tasks;
    }

    // 끝난 구간 요약을 AI에 넘길 흐름으로 쓴다. 무음 구간은 뺀다.
    private String rollingSummaryJson(Long noteId) {
        List<Map<String, Object>> segments = new ArrayList<>();
        for (SegmentSummary segment : segmentRepository.findByNoteIdOrderBySeq(noteId)) {
            if (segment.getStatus() == SegmentStatus.COMPLETED) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("seq", segment.getSeq());
                entry.put("startMs", segment.getStartMs());
                entry.put("topic", segment.getTopic());
                entry.put("content", segment.getContent());
                segments.add(entry);
            }
        }
        return jsonMapper.writeValueAsString(segments);
    }

    // 할 일의 근거 문장을 번호로 가리킬 수 있게 "[번호] 문장" 형태로 넘긴다.
    private String numberedTranscript(List<TranscriptSentence> sentences) {
        List<String> lines = new ArrayList<>();
        for (TranscriptSentence sentence : sentences) {
            if (!sentence.getContent().isBlank()) {
                lines.add("[" + sentence.getSeq() + "] " + sentence.getContent().strip());
            }
        }
        return String.join("\n", lines);
    }

    private Long parseNoteId(String payloadJson) {
        try {
            Payload payload = jsonMapper.readValue(payloadJson, Payload.class);
            if (payload.noteId() != null) {
                return payload.noteId();
            }
        } catch (RuntimeException e) {
            // 아래에서 같은 오류로 처리한다. (예외 메시지에 payload가 들어갈 수 있어 원인은 붙이지 않는다)
        }
        // 다시 실행해도 같은 오류이므로 재시도하지 않는다.
        throw new CustomException(CommonErrorCode.INVALID_REQUEST, "전체 요약 작업의 payload에 noteId가 없다");
    }

    // AI 응답 형식 검증과 재시도는 #30에서 다룬다. 여기서는 읽지 못하면 예외를 던져 작업을 실패로 기록한다.
    private <T> T parse(String json, Class<T> type) {
        try {
            return jsonMapper.readValue(json, type);
        } catch (RuntimeException e) {
            // 원인 예외에는 AI 응답 일부가 들어 있을 수 있어 메시지만 새로 만든다.
            throw new IllegalStateException(type.getSimpleName() + " 응답을 읽지 못했다");
        }
    }

    private static LocalDate parseDate(String value) {
        try {
            return isBlank(value) ? null : LocalDate.parse(value.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static LocalTime parseTime(String value) {
        try {
            return isBlank(value) ? null : LocalTime.parse(value.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String blankToNull(String value) {
        return isBlank(value) ? null : value.strip();
    }

    private static <T> List<T> nullToEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    private record Payload(Long noteId) {
    }

    // createFinalSummary 응답: {"title": "...", "headline": "...", "points": [{"topic","content"}], "decisions": ["..."]}
    private record FinalSummary(String title, String headline, List<Point> points, List<String> decisions) {
    }

    private record Point(String topic, String content) {
    }

    // extractTasks 응답: {"tasks": [{"content","assignee","dueDate":"2027-01-05","dueTime":"15:00","sourceSeq":12}]}
    private record TaskList(List<TaskItem> tasks) {
    }

    private record TaskItem(String content, String assignee, String dueDate, String dueTime, Integer sourceSeq) {
    }
}
