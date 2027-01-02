package com.mentick.storage.note;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface NoteRepository extends JpaRepository<Note, Long> {

    @Query("select n from Note n where n.user.id = :userId order by n.recordedAt desc, n.id desc")
    List<Note> findLatest(Long userId, Limit limit);

    // 녹음 시각이 같은 노트가 빠지지 않도록 id도 비교한다.
    @Query("""
            select n from Note n
            where n.user.id = :userId
              and (n.recordedAt < :recordedAt or (n.recordedAt = :recordedAt and n.id < :id))
            order by n.recordedAt desc, n.id desc
            """)
    List<Note> findLatestAfter(Long userId, Instant recordedAt, Long id, Limit limit);

    Optional<Note> findByIdAndUserId(Long id, Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from Note n where n.id = :id and n.user.id = :userId")
    Optional<Note> findByIdAndUserIdForUpdate(Long id, Long userId);

    @Query(value = """
            SELECT content FROM summary_items
            WHERE note_id = :noteId AND kind = 'HEADLINE'
            ORDER BY position
            LIMIT 1
            """, nativeQuery = true)
    Optional<String> findHeadline(Long noteId);

    // 녹음 서버와 워커가 같은 행의 다른 값을 동시에 바꾸므로 제목만 수정한다.
    @Modifying
    @Query("""
            update Note n set n.title = :title, n.titleEdited = true, n.updatedAt = :updatedAt
            where n.id = :id and n.user.id = :userId
            """)
    int updateTitle(Long id, Long userId, String title, Instant updatedAt);
    @Query("select n.summaryStatus from Note n where n.id = :id")
    Optional<SummaryStatus> findSummaryStatus(Long id);

    // 일시정지를 뺀 녹음 길이(밀리초). 노트가 없으면 빈 값.
    @Query("select n.durationMs from Note n where n.id = :id")
    Optional<Long> findDurationMs(Long id);

    // 노트 행을 잠그고 그 시점의 요약 상태를 돌려준다. 삭제된 노트면 빈 값.
    // 삭제·다른 실행의 완료와 결과 저장이 겹치지 않게 하고, 잠근 뒤의 최신 상태를 보게 한다.
    @Query(value = "select summary_status from notes where id = :id for update", nativeQuery = true)
    Optional<String> findSummaryStatusForUpdate(Long id);

    // 요약 상태만 바꾼다. 녹음 서버가 같은 행의 다른 값을 동시에 바꾸기 때문이다.
    // 이미 완료된 노트는 건드리지 않는다. (같은 작업이 두 번 실행되거나, 완료 기록만 실패한 경우)
    @Transactional
    @Modifying
    @Query("""
            update Note n set n.summaryStatus = :status, n.updatedAt = :now
            where n.id = :id and n.summaryStatus <> com.mentick.storage.note.SummaryStatus.COMPLETED
            """)
    int changeSummaryStatus(Long id, SummaryStatus status, Instant now);

    // 완료로 바꾸면서 제목을 채운다. 사용자가 직접 고친 제목은 덮어쓰지 않는다. title이 null이면 제목은 그대로 둔다.
    @Transactional
    @Modifying
    @Query("""
            update Note n set n.summaryStatus = com.mentick.storage.note.SummaryStatus.COMPLETED,
                n.title = case when n.titleEdited = true then n.title else coalesce(:title, n.title) end,
                n.updatedAt = :now
            where n.id = :id
            """)
    int completeSummary(Long id, String title, Instant now);
}
