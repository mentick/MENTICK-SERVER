package com.mentick.storage.note;

import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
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
}
