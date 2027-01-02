package com.mentick.common.port;

import java.time.Duration;

public interface AudioStorage {

    String createUploadUrl(String objectKey, Duration ttl);

    String createDownloadUrl(String objectKey, Duration ttl);

    void delete(String objectKey);

    // prefix 아래의 파일을 전부 지운다. 이미 없는 파일은 실패로 보지 않아서 같은 요청을 다시 보내도 안전하다.
    void deleteAllUnderPrefix(String prefix);
}
