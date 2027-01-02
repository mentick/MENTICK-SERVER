package com.mentick.storage.transcript;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TranscriptSentenceRepository extends JpaRepository<TranscriptSentence, Long> {

    // 문장이 시작한 시각으로 구간을 나눈다. 경계에 걸친 문장은 시작한 구간에 들어간다.
    @Query("""
            select s from TranscriptSentence s
            where s.noteId = :noteId and s.startMs >= :fromMs and s.startMs < :toMs
            order by s.seq
            """)
    List<TranscriptSentence> findStartedBetween(Long noteId, long fromMs, long toMs);
}
