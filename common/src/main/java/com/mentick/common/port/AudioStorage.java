package com.mentick.common.port;

import java.time.Duration;

public interface AudioStorage {

    String createUploadUrl(String objectKey, Duration ttl);

    String createDownloadUrl(String objectKey, Duration ttl);

    void delete(String objectKey);
}
