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

    boolean existsByUserIdAndRecordingStateNot(Long userId, RecordingState recordingState);

    @Query("select n.title from Note n where n.user.id = :userId and n.recordedAt >= :from and n.recordedAt < :to")
    List<String> findTitlesRecordedBetween(Long userId, Instant from, Instant to);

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
}
