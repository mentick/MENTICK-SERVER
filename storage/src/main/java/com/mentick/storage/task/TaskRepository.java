package com.mentick.storage.task;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface TaskRepository extends JpaRepository<Task, Long> {

    // 같은 작업이 다시 실행돼도 결과가 한 번만 남도록, 저장 전에 노트의 할 일을 지운다.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Task t where t.noteId = :noteId")
    int deleteByNoteId(Long noteId);
}
