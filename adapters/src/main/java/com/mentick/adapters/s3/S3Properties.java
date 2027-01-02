package com.mentick.adapters.s3;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("mentick.adapters.s3")
public record S3Properties(
        String bucket,
        @DefaultValue("ap-northeast-2") String region,
        // 로컬 SeaweedFS처럼 기본 AWS 주소가 아닌 곳을 쓸 때만 넣는다. 운영에서는 비워 둔다.
        String endpoint,
        @DefaultValue("false") boolean pathStyleAccess,
        // 로컬 S3용. 운영에서는 비워 두고 IAM 역할을 쓴다.
        String accessKey,
        String secretKey
) {

    // 로그에 접속 키가 찍히지 않게 뺀다.
    @Override
    public String toString() {
        return "S3Properties[bucket=%s, region=%s, endpoint=%s, pathStyleAccess=%s]"
                .formatted(bucket, region, endpoint, pathStyleAccess);
    }
}
