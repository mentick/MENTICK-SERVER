package com.mentick.storage.usage;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RecordingUsageRepository extends JpaRepository<RecordingUsage, Long> {

    Optional<RecordingUsage> findByNoteId(Long noteId);

    @Query(value = "select user_id as userId, recorded_at as recordedAt from notes where id = :noteId",
            nativeQuery = true)
    Optional<RecordedNote> findNote(Long noteId);
}
