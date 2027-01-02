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

    // 로그에 설정값 전체가 남지 않게 버킷과 리전만 보여 준다.
    @Override
    public String toString() {
        return "S3Properties[bucket=" + bucket + ", region=" + region + "]";
    }
}
