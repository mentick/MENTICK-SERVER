package com.mentick.storage.usage;

import java.time.Instant;

public interface RecordedNote {

    Long getUserId();

    Instant getRecordedAt();
}
