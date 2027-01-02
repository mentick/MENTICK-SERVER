package com.mentick.adapters.s3;

import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.common.port.AudioStorage;
import java.time.Duration;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.Delete;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

@Slf4j
@Component
@ConditionalOnProperty(prefix = "mentick.adapters.s3", name = "enabled", havingValue = "true")
public class S3AudioStorage implements AudioStorage {

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final String bucket;

    public S3AudioStorage(S3Client s3Client, S3Presigner s3Presigner, S3Properties properties) {
        this.s3Client = s3Client;
        this.s3Presigner = s3Presigner;
        this.bucket = properties.bucket();
    }

    @Override
    public String createUploadUrl(String objectKey, Duration ttl) {
        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucket)
                .key(objectKey)
                .build();
        return s3Presigner.presignPutObject(PutObjectPresignRequest.builder()
                        .signatureDuration(ttl)
                        .putObjectRequest(request)
                        .build())
                .url()
                .toString();
    }

    @Override
    public String createDownloadUrl(String objectKey, Duration ttl) {
        GetObjectRequest request = GetObjectRequest.builder()
                .bucket(bucket)
                .key(objectKey)
                .build();
        return s3Presigner.presignGetObject(GetObjectPresignRequest.builder()
                        .signatureDuration(ttl)
                        .getObjectRequest(request)
                        .build())
                .url()
                .toString();
    }

    @Override
    public void delete(String objectKey) {
        s3Client.deleteObject(DeleteObjectRequest.builder()
                .bucket(bucket)
                .key(objectKey)
                .build());
    }

    // 버킷 전체를 지우는 사고를 막으려고 prefix는 반드시 "notes/{noteId}/" 같이 슬래시로 끝나야 한다.
    @Override
    public void deleteAllUnderPrefix(String prefix) {
        if (prefix == null || prefix.isBlank() || !prefix.endsWith("/")) {
            throw new IllegalArgumentException("삭제 prefix는 '/'로 끝나야 합니다.");
        }

        String continuationToken = null;
        do {
            ListObjectsV2Response page = s3Client.listObjectsV2(ListObjectsV2Request.builder()
                    .bucket(bucket)
                    .prefix(prefix)
                    .continuationToken(continuationToken)
                    .build());

            // S3 목록은 한 페이지에 최대 1000개이고, DeleteObjects도 한 번에 최대 1000개라 페이지 단위로 지우면 된다.
            List<ObjectIdentifier> identifiers = page.contents().stream()
                    .map(object -> ObjectIdentifier.builder().key(object.key()).build())
                    .toList();
            if (!identifiers.isEmpty()) {
                deleteBatch(identifiers);
            }

            continuationToken = page.isTruncated() ? page.nextContinuationToken() : null;
        } while (continuationToken != null);
    }

    private void deleteBatch(List<ObjectIdentifier> identifiers) {
        DeleteObjectsResponse response = s3Client.deleteObjects(DeleteObjectsRequest.builder()
                .bucket(bucket)
                .delete(Delete.builder().objects(identifiers).quiet(true).build())
                .build());

        // quiet 모드라서 실패한 키만 errors에 담겨 온다. 키 목록은 로그에 남기지 않는다.
        if (response.hasErrors() && !response.errors().isEmpty()) {
            log.error("S3 파일 삭제 실패. 실패 건수={}, 첫 번째 에러 코드={}",
                    response.errors().size(), response.errors().get(0).code());
            throw new CustomException(CommonErrorCode.INTERNAL_SERVER_ERROR, "S3 파일 삭제에 실패했습니다.");
        }
    }
}
