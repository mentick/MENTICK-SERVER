package com.mentick.storage.usage;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecordingUsageRepository extends JpaRepository<RecordingUsage, Long> {

    Optional<RecordingUsage> findByNoteId(Long noteId);
}
