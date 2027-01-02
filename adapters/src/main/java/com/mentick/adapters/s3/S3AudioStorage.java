package com.mentick.adapters.s3;

import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.common.port.AudioStorage;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.core.exception.SdkException;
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

    private static final Pattern NOTE_FOLDER = Pattern.compile("notes/[^/]+/");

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
        return call(() -> s3Presigner.presignPutObject(PutObjectPresignRequest.builder()
                        .signatureDuration(ttl)
                        .putObjectRequest(PutObjectRequest.builder().bucket(bucket).key(objectKey).build())
                        .build())
                .url()
                .toString());
    }

    @Override
    public String createDownloadUrl(String objectKey, Duration ttl) {
        return call(() -> s3Presigner.presignGetObject(GetObjectPresignRequest.builder()
                        .signatureDuration(ttl)
                        .getObjectRequest(GetObjectRequest.builder().bucket(bucket).key(objectKey).build())
                        .build())
                .url()
                .toString());
    }

    @Override
    public void delete(String objectKey) {
        call(() -> s3Client.deleteObject(DeleteObjectRequest.builder()
                .bucket(bucket)
                .key(objectKey)
                .build()));
    }

    @Override
    public void deleteAllUnderPrefix(String prefix) {
        // "notes/"처럼 넓은 경로가 들어오면 모든 사용자의 녹음이 지워지므로 노트 폴더 하나만 허용한다.
        if (prefix == null || !NOTE_FOLDER.matcher(prefix).matches()) {
            throw new IllegalArgumentException("삭제 prefix는 notes/{noteId}/ 형태여야 합니다.");
        }

        String continuationToken = null;
        do {
            ListObjectsV2Request request = ListObjectsV2Request.builder()
                    .bucket(bucket)
                    .prefix(prefix)
                    .continuationToken(continuationToken)
                    .build();
            ListObjectsV2Response page = call(() -> s3Client.listObjectsV2(request));

            // 목록 한 페이지와 삭제 요청 한 번의 최대 개수가 1000개로 같다.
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
        DeleteObjectsRequest request = DeleteObjectsRequest.builder()
                .bucket(bucket)
                .delete(Delete.builder().objects(identifiers).quiet(true).build())
                .build();
        DeleteObjectsResponse response = call(() -> s3Client.deleteObjects(request));

        if (!response.errors().isEmpty()) {
            log.error("S3 파일 삭제 실패. 실패 건수={}, 첫 번째 에러 코드={}",
                    response.errors().size(), response.errors().get(0).code());
            throw new CustomException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
    }

    private <T> T call(Supplier<T> s3Call) {
        if (!StringUtils.hasText(bucket)) {
            log.error("S3_BUCKET이 비어 있습니다.");
            throw new CustomException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
        try {
            return s3Call.get();
        } catch (SdkException e) {
            log.error("S3 요청 실패", e);
            throw new CustomException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
    }
}
