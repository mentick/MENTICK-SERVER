package com.mentick.adapters.s3;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mentick.common.exception.CustomException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.S3Error;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class S3AudioStorageTest {

    private static final String BUCKET = "mentick-test";
    private static final String PREFIX = "notes/01NOTE/";

    private S3Client s3Client;
    private S3AudioStorage storage;

    @BeforeEach
    void setUp() {
        s3Client = mock(S3Client.class);
        S3Presigner presigner = mock(S3Presigner.class);
        S3Properties properties = new S3Properties(BUCKET, "ap-northeast-2", null, false, null, null);
        storage = new S3AudioStorage(s3Client, presigner, properties);
    }

    @Test
    @DisplayName("목록을 페이지마다 끝까지 읽어서 모든 파일을 지운다")
    void deletesEveryPageUntilListingEnds() {
        when(s3Client.listObjectsV2(any(ListObjectsV2Request.class))).thenReturn(
                page(List.of("notes/01NOTE/chunks/1.wav", "notes/01NOTE/chunks/2.wav"), "token-1"),
                page(List.of("notes/01NOTE/chunks/3.wav"), null));
        when(s3Client.deleteObjects(any(DeleteObjectsRequest.class))).thenReturn(success());

        storage.deleteAllUnderPrefix(PREFIX);

        ArgumentCaptor<DeleteObjectsRequest> captor = ArgumentCaptor.forClass(DeleteObjectsRequest.class);
        verify(s3Client, times(2)).deleteObjects(captor.capture());
        List<DeleteObjectsRequest> requests = captor.getAllValues();
        assertThat(keysOf(requests.get(0))).containsExactly(
                "notes/01NOTE/chunks/1.wav", "notes/01NOTE/chunks/2.wav");
        assertThat(keysOf(requests.get(1))).containsExactly("notes/01NOTE/chunks/3.wav");
        assertThat(requests.get(0).bucket()).isEqualTo(BUCKET);
    }

    @Test
    @DisplayName("지울 파일이 없으면 삭제 요청을 보내지 않는다")
    void skipsDeleteWhenNothingIsFound() {
        when(s3Client.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(page(List.of(), null));

        storage.deleteAllUnderPrefix(PREFIX);

        verify(s3Client, never()).deleteObjects(any(DeleteObjectsRequest.class));
    }

    @Test
    @DisplayName("S3가 일부 파일 삭제에 실패하면 예외를 던진다")
    void throwsWhenS3ReportsDeleteErrors() {
        when(s3Client.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(page(List.of("notes/01NOTE/chunks/1.wav"), null));
        when(s3Client.deleteObjects(any(DeleteObjectsRequest.class))).thenReturn(
                DeleteObjectsResponse.builder()
                        .errors(S3Error.builder().key("notes/01NOTE/chunks/1.wav").code("AccessDenied").build())
                        .build());

        assertThatThrownBy(() -> storage.deleteAllUnderPrefix(PREFIX))
                .isInstanceOf(CustomException.class);
    }

    @Test
    @DisplayName("노트 폴더가 아닌 prefix는 거부해서 여러 노트가 지워지지 않게 한다")
    void rejectsPrefixThatIsNotANoteFolder() {
        assertThatThrownBy(() -> storage.deleteAllUnderPrefix(""))
                .isInstanceOf(IllegalArgumentException.class);
        for (String prefix : List.of("/", "notes/", "notes/01NOTE", "notes//", "notes/01NOTE/chunks/")) {
            assertThatThrownBy(() -> storage.deleteAllUnderPrefix(prefix))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        verify(s3Client, never()).listObjectsV2(any(ListObjectsV2Request.class));
    }

    @Test
    @DisplayName("파일 하나를 지울 때 버킷과 키를 그대로 보낸다")
    void deletesSingleObject() {
        storage.delete("notes/01NOTE/merged.wav");

        ArgumentCaptor<DeleteObjectRequest> captor = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3Client).deleteObject(captor.capture());
        assertThat(captor.getValue().bucket()).isEqualTo(BUCKET);
        assertThat(captor.getValue().key()).isEqualTo("notes/01NOTE/merged.wav");
    }

    @Test
    @DisplayName("S3 접속 오류는 CustomException으로 바꿔 던진다")
    void wrapsSdkException() {
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenThrow(SdkClientException.create("connection failed"));

        assertThatThrownBy(() -> storage.delete("notes/01NOTE/merged.wav"))
                .isInstanceOf(CustomException.class);
    }

    @Test
    @DisplayName("버킷 설정이 없으면 S3를 호출하지 않는다")
    void failsWithoutBucket() {
        S3AudioStorage unconfigured = new S3AudioStorage(
                s3Client, mock(S3Presigner.class), new S3Properties("", "ap-northeast-2", null, false, null, null));

        assertThatThrownBy(() -> unconfigured.delete("notes/01NOTE/merged.wav"))
                .isInstanceOf(CustomException.class);
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    @DisplayName("업로드와 다운로드 임시 주소에 키와 만료 시간이 담긴다")
    void createsPresignedUrls() {
        try (S3Presigner presigner = S3Presigner.builder()
                .region(Region.AP_NORTHEAST_2)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
                .build()) {
            S3AudioStorage signing = new S3AudioStorage(
                    s3Client, presigner, new S3Properties(BUCKET, "ap-northeast-2", null, false, null, null));

            String upload = signing.createUploadUrl("notes/01NOTE/chunks/1.wav", Duration.ofMinutes(5));
            String download = signing.createDownloadUrl("notes/01NOTE/chunks/1.wav", Duration.ofMinutes(15));

            assertThat(upload).contains("notes/01NOTE/chunks/1.wav", "X-Amz-Expires=300", "X-Amz-Signature");
            assertThat(download).contains("notes/01NOTE/chunks/1.wav", "X-Amz-Expires=900", "X-Amz-Signature");
        }
    }

    private static ListObjectsV2Response page(List<String> keys, String nextToken) {
        return ListObjectsV2Response.builder()
                .contents(keys.stream().map(key -> S3Object.builder().key(key).build()).toList())
                .isTruncated(nextToken != null)
                .nextContinuationToken(nextToken)
                .build();
    }

    private static DeleteObjectsResponse success() {
        return DeleteObjectsResponse.builder().build();
    }

    private static List<String> keysOf(DeleteObjectsRequest request) {
        return request.delete().objects().stream().map(ObjectIdentifier::key).toList();
    }
}
