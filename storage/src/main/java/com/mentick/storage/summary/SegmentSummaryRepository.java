package com.mentick.storage.summary;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SegmentSummaryRepository extends JpaRepository<SegmentSummary, Long> {

    boolean existsByNoteIdAndSeq(Long noteId, int seq);

    List<SegmentSummary> findByNoteIdOrderBySeq(Long noteId);

    // 이미 만들어진 구간 번호만 읽는다. (엔티티 전체를 읽지 않는다)
    @Query("select s.seq from SegmentSummary s where s.noteId = :noteId")
    List<Integer> findSeqsByNoteId(Long noteId);

    // 바로 앞에서 내용이 있는 구간 (이어지는 흐름을 요약에 넘기려고 쓴다)
    Optional<SegmentSummary> findFirstByNoteIdAndSeqLessThanAndStatusOrderBySeqDesc(
            Long noteId, int seq, SegmentStatus status);

    // 같은 노트의 구간 저장을 한 줄로 세운다. 현재 트랜잭션이 끝나면 풀린다.
    @Query(value = "select 1 from (select pg_advisory_xact_lock(:noteId)) locked", nativeQuery = true)
    int lockNoteSegments(Long noteId);
}
