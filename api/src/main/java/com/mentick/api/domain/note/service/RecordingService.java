package com.mentick.api.domain.note.service;

import com.mentick.api.domain.note.dto.StartRecordingResponse;
import com.mentick.api.domain.note.exception.NoteErrorCode;
import com.mentick.api.global.config.RealtimeProperties;
import com.mentick.api.global.util.SeoulTime;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.core.recording.RecordingTicketService;
import com.mentick.core.usage.UsageService;
import com.mentick.storage.note.Note;
import com.mentick.storage.note.NoteRepository;
import com.mentick.storage.note.RecordingState;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RecordingService {

    private static final long MAX_RECORDING_MS = Duration.ofMinutes(180).toMillis();

    private final UserRepository userRepository;
    private final NoteRepository noteRepository;
    private final UsageService usageService;
    private final RecordingTicketService recordingTicketService;
    private final RealtimeProperties realtimeProperties;

    @Transactional
    public StartRecordingResponse start(Long userId) {
        // 같은 회원의 동시 요청을 차례로 처리해, 중복 녹음과 같은 번호의 제목을 막는다.
        // 잠금을 기다리는 사이에 탈퇴했을 수 있어 여기서 다시 확인한다.
        User user = userRepository.findByIdForUpdate(userId)
                .filter(found -> found.getDeletedAt() == null)
                .orElseThrow(() -> new CustomException(CommonErrorCode.UNAUTHORIZED));
        if (noteRepository.existsByUserIdAndRecordingStateNot(userId, RecordingState.STOPPED)) {
            throw new CustomException(NoteErrorCode.RECORDING_ALREADY_IN_PROGRESS);
        }
        long remainingMs = usageService.getBalance(userId).remainingMs();
        if (remainingMs == 0) {
            throw new CustomException(NoteErrorCode.USAGE_LIMIT_EXCEEDED);
        }

        Note note = noteRepository.save(newNote(user));
        return new StartRecordingResponse(
                note.getId().toString(),
                note.getTitle(),
                realtimeProperties.wsUrl(),
                recordingTicketService.issue(note.getId()),
                Math.min(remainingMs, MAX_RECORDING_MS));
    }

    private Note newNote(User user) {
        Instant now = Instant.now();
        LocalDate today = SeoulTime.dateOf(now);
        List<String> todayTitles = noteRepository.findTitlesRecordedBetween(
                user.getId(), SeoulTime.startOfDay(today), SeoulTime.startOfDay(today.plusDays(1)));
        return Note.startRecording(user, DefaultNoteTitle.next(today, todayTitles), now);
    }
}
