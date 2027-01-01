package com.mentick.core.usage;

import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.core.usage.UsagePolicy.Period;
import com.mentick.storage.usage.RecordedNote;
import com.mentick.storage.usage.RecordingUsage;
import com.mentick.storage.usage.RecordingUsageRepository;
import com.mentick.storage.usage.UsageAmount;
import com.mentick.storage.usage.UsagePeriod;
import com.mentick.storage.usage.UsagePeriodRepository;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserRepository;
import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UsageService {

    private final UserRepository userRepository;
    private final UsagePeriodRepository usagePeriodRepository;
    private final RecordingUsageRepository recordingUsageRepository;
    private final Clock clock;

    public UsageService(UserRepository userRepository, UsagePeriodRepository usagePeriodRepository,
                        RecordingUsageRepository recordingUsageRepository, @Qualifier("usageClock") Clock clock) {
        this.userRepository = userRepository;
        this.usagePeriodRepository = usagePeriodRepository;
        this.recordingUsageRepository = recordingUsageRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public UsageBalance getBalance(Long userId) {
        Period period = UsagePolicy.periodAt(clock.instant());
        UsageAmount amount = usagePeriodRepository.findAmount(userId, period.startedAt())
                .orElseGet(() -> new UsageAmount(UsagePolicy.MONTHLY_LIMIT_MS, 0));
        return new UsageBalance(amount.limitMs(), amount.usedMs(), period.endsAt());
    }

    /**
     * 같은 값을 다시 보내거나 순서가 뒤바뀌어도 늘어난 만큼만 차감하고, 한도를 넘는 만큼은 차감하지 않는다.
     * 달을 넘겨 녹음해도 시작한 달에서 차감한다.
     *
     * @param totalReceivedMs 이번에 추가된 길이가 아니라, 이 녹음에서 지금까지 받은 소리의 총 길이(일시정지 제외)
     */
    @Transactional
    public UsageBalance charge(Long noteId, long totalReceivedMs) {
        if (totalReceivedMs < 0) {
            throw new IllegalArgumentException("totalReceivedMs는 0 이상이어야 합니다.");
        }
        RecordedNote note = recordingUsageRepository.findNote(noteId)
                .orElseThrow(() -> new CustomException(CommonErrorCode.NOT_FOUND));
        // 같은 회원의 차감을 차례로 처리한다. 아래 조회는 모두 잠근 뒤에 해야 앞 요청의 결과를 본다.
        User user = userRepository.findByIdForUpdate(note.getUserId())
                .orElseThrow(() -> new CustomException(CommonErrorCode.NOT_FOUND));

        RecordingUsage recording = recordingUsageRepository.findByNoteId(noteId)
                .orElseGet(() -> recordingUsageRepository.save(
                        new RecordingUsage(noteId, findOrCreatePeriod(user, note.getRecordedAt()))));
        recording.chargeUpTo(totalReceivedMs);

        UsagePeriod period = recording.getPeriod();
        return new UsageBalance(period.getLimitMs(), period.getUsedMs(), period.getEndsAt());
    }

    private UsagePeriod findOrCreatePeriod(User user, Instant recordedAt) {
        Period period = UsagePolicy.periodAt(recordedAt);
        return usagePeriodRepository.findByUserIdAndStartedAt(user.getId(), period.startedAt())
                .orElseGet(() -> usagePeriodRepository.save(new UsagePeriod(
                        user, period.startedAt(), period.endsAt(), UsagePolicy.MONTHLY_LIMIT_MS)));
    }
}
