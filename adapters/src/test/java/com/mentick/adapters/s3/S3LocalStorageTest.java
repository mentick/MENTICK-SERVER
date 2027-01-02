package com.mentick.adapters.s3;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@Testcontainers
class S3LocalStorageTest {

    private static final String BUCKET = "mentick-test";
    private static final String ACCESS_KEY = "test-access-key";
    private static final String SECRET_KEY = "test-secret-key";
    private static final Duration TTL = Duration.ofMinutes(5);
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(10);

    // 이미지 버전은 docker-compose.yml과 맞춘다.
    @Container
    static final GenericContainer<?> SEAWEEDFS = new GenericContainer<>("chrislusf/seaweedfs:4.57")
            .withCommand("mini", "-dir=/data", "-bucket=" + BUCKET)
            .withEnv("AWS_ACCESS_KEY_ID", ACCESS_KEY)
            .withEnv("AWS_SECRET_ACCESS_KEY", SECRET_KEY)
            .withExposedPorts(8333)
            .waitingFor(Wait.forLogMessage(".*created bucket " + BUCKET + ".*", 1));

    private static S3Client s3Client;
    private static S3Presigner s3Presigner;
    private static S3AudioStorage storage;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @BeforeAll
    static void setUp() {
        String endpoint = "http://" + SEAWEEDFS.getHost() + ":" + SEAWEEDFS.getMappedPort(8333);
        S3Properties properties =
                new S3Properties(BUCKET, "ap-northeast-2", endpoint, true, ACCESS_KEY, SECRET_KEY);
        S3Config config = new S3Config();
        s3Client = config.s3Client(properties);
        s3Presigner = config.s3Presigner(properties);
        storage = new S3AudioStorage(s3Client, s3Presigner, properties);
    }

    @AfterAll
    static void tearDown() {
        s3Client.close();
        s3Presigner.close();
    }

    @Test
    @DisplayName("발급한 주소로 올리고 내려받은 뒤 노트 폴더째 지운다")
    void uploadsDownloadsAndDeletesThroughPresignedUrls() throws Exception {
        String key = "notes/1/chunks/1.wav";
        byte[] audio = {1, 2, 3, 4};

        assertThat(upload(storage.createUploadUrl(key, TTL), audio)).isEqualTo(200);
        assertThat(download(storage.createDownloadUrl(key, TTL)).body()).isEqualTo(audio);

        storage.deleteAllUnderPrefix("notes/1/");

        assertThat(download(storage.createDownloadUrl(key, TTL)).statusCode()).isEqualTo(404);
    }

    private int upload(String url, byte[] body) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(HTTP_TIMEOUT)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private HttpResponse<byte[]> download(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(HTTP_TIMEOUT).GET().build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }
}
