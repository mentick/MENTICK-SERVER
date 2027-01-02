package com.mentick.storage.summary;

import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface SummaryItemRepository extends JpaRepository<SummaryItem, Long> {

    // 같은 작업이 다시 실행돼도 결과가 한 번만 남도록, 저장 전에 노트의 해당 종류를 지운다.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SummaryItem i where i.noteId = :noteId and i.kind in :kinds")
    int deleteByNoteIdAndKinds(Long noteId, Collection<SummaryKind> kinds);
}
