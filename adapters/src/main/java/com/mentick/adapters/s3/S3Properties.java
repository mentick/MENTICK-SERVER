package com.mentick.adapters.s3;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("mentick.adapters.s3")
public record S3Properties(
        String bucket,
        @DefaultValue("ap-northeast-2") String region,
        // 로컬 MinIO처럼 기본 AWS 주소가 아닌 곳을 쓸 때만 넣는다. 운영에서는 비워 둔다.
        String endpoint,
        @DefaultValue("false") boolean pathStyleAccess
) {
}
