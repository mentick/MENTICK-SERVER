package com.mentick.adapters.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.common.port.AuthProvider.ExternalUser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GoogleAuthProviderTest {

    private static final String REDIRECT_URI = "http://localhost:5173/login/callback";

    private HttpServer google;
    private GoogleAuthProvider provider;

    private int tokenStatus = 200;
    private String tokenBody = "{\"access_token\": \"google-token\", \"expires_in\": 3599}";
    private int userStatus = 200;
    private String userBody = """
            {"sub": "1234", "email": "Mentick@gmail.com", "email_verified": true, "name": "멘틱", "picture": "p"}""";
    private String tokenRequest;
    private String userAuthorization;

    @BeforeEach
    void startFakeGoogle() throws IOException {
        google = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        google.createContext("/token", exchange -> {
            tokenRequest = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            respond(exchange, tokenStatus, tokenBody);
        });
        google.createContext("/userinfo", exchange -> {
            userAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
            respond(exchange, userStatus, userBody);
        });
        google.start();
        String url = "http://localhost:" + google.getAddress().getPort();
        provider = new GoogleAuthProvider(
                new GoogleProperties("test-client", "test-secret", url + "/token", url + "/userinfo"));
    }

    @AfterEach
    void stopFakeGoogle() {
        google.stop(0);
    }

    @Test
    @DisplayName("인가 코드를 토큰으로 바꾸고 사용자 정보를 가져온다")
    void authenticate() {
        assertThat(provider.authenticate("4/0A+b", REDIRECT_URI))
                .contains(new ExternalUser("1234", "Mentick@gmail.com", "멘틱"));

        assertThat(URLDecoder.decode(tokenRequest, StandardCharsets.UTF_8).split("&")).containsExactlyInAnyOrder(
                "code=4/0A+b", "client_id=test-client", "client_secret=test-secret",
                "redirect_uri=" + REDIRECT_URI, "grant_type=authorization_code");
        assertThat(userAuthorization).isEqualTo("Bearer google-token");
    }

    @Test
    @DisplayName("코드가 틀렸거나 만료됐거나 redirectUri가 다르면 비어 있다")
    void invalidCode() {
        tokenStatus = 400;
        for (String error : new String[]{"invalid_grant", "redirect_uri_mismatch"}) {
            tokenBody = "{\"error\": \"" + error + "\", \"error_description\": \"Bad Request\"}";
            assertThat(provider.authenticate("code", REDIRECT_URI)).isEmpty();
        }
    }

    @Test
    @DisplayName("이메일이 없거나 인증되지 않은 구글 계정은 INVALID_REQUEST")
    void unverifiedEmail() {
        for (String body : new String[]{
                "{\"sub\": \"1234\", \"email\": \"a@b.com\", \"email_verified\": false}",
                "{\"sub\": \"1234\", \"email\": \"a@b.com\"}",
                "{\"sub\": \"1234\"}"}) {
            userBody = body;
            assertFailsWith(CommonErrorCode.INVALID_REQUEST);
        }
    }

    @Test
    @DisplayName("서버 설정 오류나 구글 장애는 SERVICE_UNAVAILABLE")
    void googleFailure() {
        tokenStatus = 401;
        tokenBody = "{\"error\": \"invalid_client\"}";
        assertFailsWith(CommonErrorCode.SERVICE_UNAVAILABLE);

        tokenStatus = 502;
        tokenBody = "<html>Bad Gateway</html>";
        assertFailsWith(CommonErrorCode.SERVICE_UNAVAILABLE);

        tokenStatus = 200;
        tokenBody = "{}";
        assertFailsWith(CommonErrorCode.SERVICE_UNAVAILABLE);

        tokenBody = "{\"access_token\": \"google-token\"}";
        userStatus = 500;
        assertFailsWith(CommonErrorCode.SERVICE_UNAVAILABLE);

        google.stop(0);
        assertFailsWith(CommonErrorCode.SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("클라이언트 ID나 시크릿이 비어 있으면 구글을 호출하지 않고 SERVICE_UNAVAILABLE")
    void missingCredentials() {
        String url = "http://localhost:" + google.getAddress().getPort();
        for (String[] credentials : new String[][]{{"", "test-secret"}, {"test-client", " "}, {null, null}}) {
            provider = new GoogleAuthProvider(new GoogleProperties(
                    credentials[0], credentials[1], url + "/token", url + "/userinfo"));
            assertFailsWith(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
        assertThat(tokenRequest).isNull();
    }

    private void assertFailsWith(CommonErrorCode errorCode) {
        assertThatThrownBy(() -> provider.authenticate("code", REDIRECT_URI))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(errorCode));
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type",
                body.startsWith("<") ? "text/html" : "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
