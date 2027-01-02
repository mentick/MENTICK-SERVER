package com.mentick.common.port;

import java.time.Duration;

public interface AudioStorage {

    String createUploadUrl(String objectKey, Duration ttl);

    String createDownloadUrl(String objectKey, Duration ttl);

    void delete(String objectKey);

    // prefix("notes/{noteId}/") 아래의 파일을 전부 지운다. 이미 없는 파일은 실패가 아니라서 다시 호출해도 된다.
    void deleteAllUnderPrefix(String prefix);
}
