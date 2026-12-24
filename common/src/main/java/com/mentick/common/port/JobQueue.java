package com.mentick.common.port;

import java.util.Optional;
import java.util.UUID;

public interface JobQueue {

    void enqueue(String type, String idempotencyKey, String payloadJson);

    Optional<Job> poll();

    void complete(UUID jobId);

    void fail(UUID jobId, String error);

    record Job(UUID id, String type, String payloadJson, int attempts) {
    }
}
