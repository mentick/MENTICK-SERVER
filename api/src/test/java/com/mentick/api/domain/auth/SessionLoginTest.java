package com.mentick.api.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.mentick.api.ApiApplication;
import com.mentick.api.support.FakeGoogle;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserRepository;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
@Import(SessionLoginTest.MeController.class)
@Testcontainers
class SessionLoginTest {

    private static final String WEB = "http://localhost:5173";
    private static final String START = "/api/v1/auth/oauth/google";
    private static final String CALLBACK = START + "/callback";
    private static final String LOGOUT = "/api/v1/auth/logout";
    private static final String CONSENTS = "/api/v1/users/me/consents";
    private static final String ME = "/api/v1/session-test/me";
    private static final String CONSENTS_BODY = """
            {"consents": ["TERMS", "PRIVACY", "RECORDING_CONSENT"], "termsVersion": "2026-12"}""";
    private static final FakeGoogle google = new FakeGoogle();

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @DynamicPropertySource
    static void googleProperties(DynamicPropertyRegistry registry) {
        googleSettings().forEach((name, value) -> registry.add(name, () -> value));
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository userRepository;

    private final HttpClient http = HttpClient.newHttpClient();
    private final Map<String, String> cookies = new HashMap<>();
    private HttpResponse<String> response;
    private HttpResponse<String> lastRedirect;
    private String state;

    @RestController
    static class MeController {

        @GetMapping(ME)
        String me(Principal principal) {
            return Long.valueOf(principal.getName()).toString();
        }
    }

    @BeforeEach
    void clean() {
        google.reset();
        jdbc.update("DELETE FROM spring_session");
        jdbc.update("DELETE FROM users");
    }

    @Test
    @DisplayName("구글로 처음 로그인하면 가입하고 동의 화면으로 이동하며, 동의하면 같은 세션으로 다른 API를 쓸 수 있다")
    void newUser() throws Exception {
        loginWithGoogle();

        assertThat(location()).isEqualTo(WEB + "/consent");
        User user = userRepository.findByEmail("mentick@gmail.com").orElseThrow();
        assertThat(user.getProviderSubject()).isEqualTo("google-sub");
        assertThat(user.getName()).isEqualTo("멘틱");

        get(ME);
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.body()).contains("CONSENT_REQUIRED");

        post(CONSENTS, CONSENTS_BODY);
        assertThat(response.statusCode()).isEqualTo(200);
        get(ME);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo(user.getId().toString());
    }

    @Test
    @DisplayName("다시 로그인하면 바뀐 구글 프로필 이미지가 내 정보에 보인다")
    void profileImage() throws Exception {
        google.claims.put("picture", "https://example.com/old.png");
        loginWithGoogle();
        post(CONSENTS, CONSENTS_BODY);
        get("/api/v1/users/me");
        assertThat(response.body()).contains("\"profileImageUrl\":\"https://example.com/old.png\"");

        google.claims.put("picture", "https://example.com/new.png");
        loginWithGoogle();
        get("/api/v1/users/me");
        assertThat(response.body()).contains("\"profileImageUrl\":\"https://example.com/new.png\"");
    }

    @Test
    @DisplayName("기존 회원은 전체 노트로 이동하고, 로그인할 때 세션 id와 CSRF 토큰이 바뀐다")
    void existingUser() throws Exception {
        loginWithGoogle();
        post(CONSENTS, CONSENTS_BODY);
        cookies.clear();

        startGoogleLogin();
        String sessionBefore = cookies.get("SESSION");
        String csrfBefore = cookies.get("XSRF-TOKEN");
        callback("code=ok&state=" + state);

        assertThat(location()).isEqualTo(WEB + "/notes");
        assertThat(cookies.get("SESSION")).isNotBlank().isNotEqualTo(sessionBefore);
        assertThat(cookies.get("XSRF-TOKEN")).isNotBlank().isNotEqualTo(csrfBefore);
        assertThat(count("users")).isEqualTo(1);

        cookies.put("SESSION", sessionBefore);
        get(ME);
        assertThat(response.statusCode()).as("로그인 전 세션 id로는 쓸 수 없다").isEqualTo(401);
    }

    @Test
    @DisplayName("세션 쿠키는 HttpOnly, SameSite=Lax이고 만료일이 길며, DB에는 회원 id만 있고 구글 토큰은 없다")
    void cookieAndStoredSession() throws Exception {
        loginWithGoogle();

        assertThat(setCookie("SESSION")).contains("HttpOnly", "SameSite=Lax", "Path=/", "Max-Age=34560000")
                .doesNotContain("Secure");
        assertThat(setCookie("XSRF-TOKEN")).contains("SameSite=Lax", "Path=/").doesNotContain("HttpOnly");

        Long userId = userRepository.findByEmail("mentick@gmail.com").orElseThrow().getId();
        Map<String, Object> session = jdbc.queryForMap("SELECT * FROM spring_session");
        assertThat(session.get("principal_name")).isEqualTo(userId.toString());
        assertThat(session.get("max_inactive_interval")).isEqualTo((int) Duration.ofDays(14).toSeconds());

        assertThat(jdbc.queryForList("SELECT attribute_name FROM spring_session_attributes", String.class))
                .containsExactly("SPRING_SECURITY_CONTEXT");
        String stored = new String(jdbc.queryForObject(
                "SELECT attribute_bytes FROM spring_session_attributes", byte[].class), StandardCharsets.ISO_8859_1);
        assertThat(stored).contains("LoginUser").doesNotContain("google", "Oidc", "gmail");
    }

    @Test
    @DisplayName("구글로 보낼 때 state, nonce, PKCE를 넣고, 콜백 뒤 code_verifier를 구글에 보낸다")
    void authorizationRequest() throws Exception {
        startGoogleLogin();

        Map<String, String> params = locationParams();
        assertThat(location()).startsWith(google.url("/auth"));
        assertThat(params).containsKeys("state", "nonce", "code_challenge")
                .containsEntry("code_challenge_method", "S256")
                .containsEntry("redirect_uri", "http://localhost:" + port + CALLBACK);

        callback("code=ok&state=" + params.get("state"));
        assertThat(google.tokenRequest).contains("code=ok", "code_verifier=");
    }

    @Test
    @DisplayName("리버스 프록시가 넘긴 프로토콜과 호스트로 콜백 주소를 만든다")
    void forwardedHeaders() throws Exception {
        startGoogleLoginBehindProxy();

        assertThat(locationParams().get("redirect_uri")).isEqualTo("https://api.example.com" + CALLBACK);
    }

    @Test
    @DisplayName("state가 없거나, 다르거나, 다른 브라우저의 것이면 구글에 묻지 않고 실패한다")
    void invalidState() throws Exception {
        for (String query : new String[]{"code=ok", "code=ok&state=", "code=ok&state=other", ""}) {
            startGoogleLogin();
            callback(query);
            assertLoginFailed("OAUTH_EXPIRED");
        }

        startGoogleLogin();
        cookies.clear();
        callback("code=ok&state=" + state);
        assertLoginFailed("OAUTH_EXPIRED");

        assertThat(google.tokenRequest).isNull();
        assertThat(count("users")).isZero();
    }

    @Test
    @DisplayName("같은 state는 한 번만 쓸 수 있다")
    void reusedState() throws Exception {
        loginWithGoogle();
        callback("code=ok&state=" + state);

        assertThat(location()).isEqualTo(WEB + "/sign-in?error=OAUTH_EXPIRED");
    }

    @ParameterizedTest
    @CsvSource({"access_denied, OAUTH_CANCELLED", "server_error, OAUTH_FAILED", "<script>, OAUTH_FAILED"})
    @DisplayName("구글이 에러로 돌려보내면 정해진 코드로만 바꿔 시작 화면으로 보낸다")
    void googleError(String error, String expected) throws Exception {
        startGoogleLogin();
        callback("error=" + URLEncoder.encode(error, StandardCharsets.UTF_8) + "&state=" + state);

        assertLoginFailed(expected);
    }

    @ParameterizedTest
    @CsvSource({"400, invalid_grant, OAUTH_EXPIRED", "401, invalid_client, OAUTH_FAILED", "500, oops, OAUTH_FAILED"})
    @DisplayName("인가 코드가 만료됐는지, 설정이나 구글 장애인지 구분한다")
    void tokenError(int status, String error, String expected) throws Exception {
        google.tokenStatus = status;
        google.tokenError = error;
        loginWithGoogle();

        assertLoginFailed(expected);
    }

    @Test
    @DisplayName("nonce가 다른 ID 토큰은 거부한다")
    void invalidNonce() throws Exception {
        startGoogleLogin();
        google.nonce = "other";
        callback("code=ok&state=" + state);

        assertLoginFailed("OAUTH_FAILED");
        assertThat(count("users")).isZero();
    }

    @Test
    @DisplayName("이메일로 가입된 계정, 다른 구글 계정이 쓰는 이메일, 인증 안 된 이메일, 탈퇴하고 30일이 지난 회원은 이유를 구분한다")
    void rejectedUsers() throws Exception {
        userRepository.save(User.createWithEmail("mentick@gmail.com", "hash", "mentick"));
        loginWithGoogle();
        assertLoginFailed("EMAIL_REGISTERED_WITH_PASSWORD");
        assertThat(location()).doesNotContain("gmail");

        jdbc.update("DELETE FROM users");
        userRepository.save(User.createWithGoogle("other-sub", "mentick@gmail.com", "다른 회원", null));
        loginWithGoogle();
        assertLoginFailed("EMAIL_ALREADY_EXISTS");

        jdbc.update("DELETE FROM users");
        google.claims.put("email_verified", false);
        loginWithGoogle();
        assertLoginFailed("EMAIL_NOT_VERIFIED");
        assertThat(count("users")).isZero();

        google.claims.put("email_verified", true);
        loginWithGoogle();
        jdbc.update("UPDATE users SET deleted_at = now() - interval '31 days'");
        cookies.clear();
        loginWithGoogle();
        assertLoginFailed("WITHDRAWN_USER");
    }

    @Test
    @DisplayName("이메일 가입과 로그인도 같은 방식으로 세션을 발급한다")
    void emailLogin() throws Exception {
        signUpWithConsents();
        String userId = userRepository.findByEmail("user@example.com").orElseThrow().getId().toString();
        get(ME);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo(userId);

        cookies.clear();
        get(ME);
        post("/api/v1/auth/login", """
                {"email": "user@example.com", "password": "password123"}""");
        assertThat(response.statusCode()).isEqualTo(200);
        get(ME);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo(userId);
    }

    @Test
    @DisplayName("로그아웃하면 세션과 쿠키를 지우고, 이전 쿠키로는 401")
    void logout() throws Exception {
        signUpWithConsents();
        String session = cookies.get("SESSION");

        post(LOGOUT, "");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("SUCCESS");
        assertThat(setCookie("SESSION")).contains("Max-Age=0");
        assertThat(count("spring_session")).isZero();

        post(LOGOUT, "");
        assertUnauthorized();
        cookies.put("SESSION", session);
        get(ME);
        assertUnauthorized();
        post("/api/v1/auth/login", """
                {"email": "user@example.com", "password": "password123"}""");
        assertThat(response.statusCode()).as("새 CSRF 토큰으로 바로 로그인할 수 있다").isEqualTo(200);
    }

    @Test
    @DisplayName("13일 동안 안 쓴 세션은 유지되고, 14일이 지나면 401")
    void expiration() throws Exception {
        signUpWithConsents();

        setLastAccess(Duration.ofDays(13));
        get(ME);
        assertThat(response.statusCode()).isEqualTo(200);

        setLastAccess(Duration.ofDays(14).plusSeconds(1));
        get(ME);
        assertUnauthorized();
    }

    @Test
    @DisplayName("CSRF 토큰이 없거나 다른 변경 요청은 403")
    void csrf() throws Exception {
        signUpWithConsents();

        for (String path : new String[]{LOGOUT, CONSENTS, "/api/v1/auth/login", "/api/v1/auth/signup"}) {
            for (String token : new String[]{null, "other"}) {
                HttpRequest.Builder request = HttpRequest.newBuilder(uri(path))
                        .header("Content-Type", "application/json").POST(BodyPublishers.ofString("{}"));
                if (token != null) {
                    request.header("X-XSRF-TOKEN", token);
                }
                send(request);
                assertThat(response.statusCode()).isEqualTo(403);
                assertThat(response.body()).contains("\"FORBIDDEN\"");
            }
        }
        get(ME);
        assertThat(response.statusCode()).as("로그아웃되지 않는다").isEqualTo(200);
    }

    @Test
    @DisplayName("로그인한 뒤 탈퇴한 회원의 요청은 401이고 세션도 지운다")
    void withdrawnAfterLogin() throws Exception {
        signUpWithConsents();
        jdbc.update("UPDATE users SET deleted_at = now()");

        post(CONSENTS, CONSENTS_BODY);
        assertUnauthorized();
        get(ME);
        assertUnauthorized();
        assertThat(count("spring_session")).isZero();
    }

    @Test
    @DisplayName("탈퇴하면 모든 기기에서 로그아웃되고, 30일 안에 다시 로그인하면 같은 회원으로 복구된다")
    void withdrawAndRestore() throws Exception {
        loginWithGoogle();
        post(CONSENTS, CONSENTS_BODY);
        String otherDevice = cookies.get("SESSION");
        cookies.clear();
        loginWithGoogle();
        get(ME);
        String userId = response.body();

        withdraw();
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(setCookie("SESSION")).contains("Max-Age=0");
        assertThat(count("spring_session")).isZero();
        cookies.put("SESSION", otherDevice);
        get(ME);
        assertUnauthorized();

        jdbc.update("UPDATE users SET deleted_at = now() - interval '29 days'");
        cookies.clear();
        loginWithGoogle();
        assertThat(location()).isEqualTo(WEB + "/notes");
        get(ME);
        assertThat(response.body()).isEqualTo(userId);
        assertThat(count("users")).isEqualTo(1);
    }

    @Test
    @DisplayName("복구하면 탈퇴할 때 지우지 못한 세션도 쓸 수 없고, 그 세션의 브라우저로 로그인해도 새 세션을 받는다")
    void restoreEndsRemainingSessions() throws Exception {
        loginWithGoogle();
        post(CONSENTS, CONSENTS_BODY);
        String otherDevice = cookies.get("SESSION");
        cookies.clear();
        loginWithGoogle();
        String thisDevice = cookies.get("SESSION");
        jdbc.update("UPDATE users SET deleted_at = now()");

        loginWithGoogle();
        get(ME);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(count("spring_session")).isEqualTo(1);
        for (String session : new String[]{otherDevice, thisDevice}) {
            cookies.put("SESSION", session);
            get(ME);
            assertUnauthorized();
        }
    }

    @Test
    @DisplayName("약관에 동의하지 않은 회원도 탈퇴할 수 있지만, 내 정보는 조회할 수 없다")
    void withdrawWithoutConsent() throws Exception {
        loginWithGoogle();
        get("/api/v1/users/me");
        assertThat(response.statusCode()).isEqualTo(403);

        withdraw();
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(userRepository.findByEmail("mentick@gmail.com").orElseThrow().getDeletedAt()).isNotNull();
    }

    @Test
    @DisplayName("로그인하지 않은 요청은 401이고 세션을 만들지 않는다")
    void anonymous() throws Exception {
        get(ME);
        assertUnauthorized();
        get("/login");
        assertUnauthorized();
        assertThat(cookies).containsKey("XSRF-TOKEN").doesNotContainKey("SESSION");
        assertThat(count("spring_session")).isZero();
    }

    @Test
    @DisplayName("지원하지 않는 소셜 로그인 주소는 구글로 보내지 않는다")
    void unknownProvider() throws Exception {
        get("/api/v1/auth/oauth/kakao");

        assertThat(response.statusCode()).isBetween(400, 499);
    }

    @Test
    @DisplayName("서버를 다시 켜도 로그인이 유지된다")
    void restart() throws Exception {
        signUpWithConsents();

        try (ConfigurableApplicationContext restarted = startServer("local")) {
            get(ME);
            assertThat(response.statusCode()).isEqualTo(200);
        }
    }

    @Test
    @DisplayName("dev: 이메일 로그인과 상태 확인이 열려 있고, 쿠키는 Secure이며, 프록시 뒤에서 구글 로그인이 된다")
    void devProfile() throws Exception {
        try (ConfigurableApplicationContext dev = startServer("dev")) {
            get("/actuator/health");
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(cookies).doesNotContainKey("SESSION");

            signUpWithConsents();
            assertThat(setCookie("SESSION")).contains("Secure", "HttpOnly", "SameSite=Lax");
            get(ME);
            assertThat(response.statusCode()).isEqualTo(200);

            cookies.clear();
            startGoogleLoginBehindProxy();
            assertThat(locationParams().get("redirect_uri")).isEqualTo("https://api.example.com" + CALLBACK);
            google.nonce = locationParams().get("nonce");
            send(behindProxy(CALLBACK + "?code=ok&state=" + locationParams().get("state")));
            assertThat(location()).isEqualTo("https://app.example.com/consent");
            assertThat(google.tokenRequest).contains("redirect_uri=https://api.example.com" + CALLBACK);
        }
    }

    @Test
    @DisplayName("CORS는 설정한 주소만 쿠키와 함께 허용한다")
    void cors() throws Exception {
        for (String origin : new String[]{WEB, "http://evil.example"}) {
            send(HttpRequest.newBuilder(uri(LOGOUT)).method("OPTIONS", BodyPublishers.noBody())
                    .header("Origin", origin)
                    .header("Access-Control-Request-Method", "POST")
                    .header("Access-Control-Request-Headers", "content-type, x-xsrf-token"));
            if (origin.equals(WEB)) {
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).contains(WEB);
                assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).contains("true");
            } else {
                assertThat(response.statusCode()).isEqualTo(403);
                assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
            }
        }
    }

    private void loginWithGoogle() throws Exception {
        startGoogleLogin();
        callback("code=ok&state=" + state);
    }

    private void startGoogleLogin() throws Exception {
        get(START);
        assertThat(response.statusCode()).isEqualTo(302);
        google.nonce = locationParams().get("nonce");
        state = locationParams().get("state");
    }

    // 이후 요청은 여기서 켠 서버로 보낸다.
    private ConfigurableApplicationContext startServer(String profile) {
        Map<String, String> settings = googleSettings();
        settings.put("server.port", "0");
        settings.put("spring.profiles.active", profile);
        settings.put("DB_URL", postgres.getJdbcUrl());
        settings.put("DB_USERNAME", postgres.getUsername());
        settings.put("DB_PASSWORD", postgres.getPassword());
        if (!profile.equals("local")) {
            settings.put("WEB_BASE_URL", "https://app.example.com");
        }
        String[] args = settings.entrySet().stream()
                .map(setting -> "--" + setting.getKey() + "=" + setting.getValue()).toArray(String[]::new);
        ConfigurableApplicationContext server = new SpringApplicationBuilder(
                ApiApplication.class, MeController.class).run(args);
        port = server.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
        return server;
    }

    private void startGoogleLoginBehindProxy() throws Exception {
        send(behindProxy(START));
        assertThat(response.statusCode()).isEqualTo(302);
    }

    private HttpRequest.Builder behindProxy(String path) {
        return HttpRequest.newBuilder(uri(path))
                .header("X-Forwarded-For", "203.0.113.10")
                .header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-Host", "api.example.com");
    }

    private void callback(String query) throws Exception {
        get(CALLBACK + "?" + query);
        assertThat(response.statusCode()).isEqualTo(302);
    }

    private void signUpWithConsents() throws Exception {
        get(ME);
        post("/api/v1/auth/signup", """
                {"email": "user@example.com", "password": "password123", "passwordConfirm": "password123",
                 "consents": [{"kind": "TERMS", "version": "2026-12"}, {"kind": "PRIVACY", "version": "2026-12"},
                              {"kind": "RECORDING_CONSENT", "version": "2026-12"}]}""");
        assertThat(response.statusCode()).isEqualTo(201);
    }

    private void assertLoginFailed(String errorCode) throws Exception {
        assertThat(location()).isEqualTo(WEB + "/sign-in?error=" + errorCode);
        get(ME);
        assertThat(response.statusCode()).as("실패하면 로그인되지 않는다").isEqualTo(401);
        response = lastRedirect;
    }

    private void assertUnauthorized() {
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.body()).contains("\"status\":401", "\"code\":\"UNAUTHORIZED\"");
    }

    private void withdraw() throws Exception {
        send(HttpRequest.newBuilder(uri("/api/v1/users/me"))
                .header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN")).DELETE());
    }

    private void get(String path) throws Exception {
        send(HttpRequest.newBuilder(uri(path)));
    }

    private void post(String path, String body) throws Exception {
        send(HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", cookies.getOrDefault("XSRF-TOKEN", "none"))
                .POST(BodyPublishers.ofString(body)));
    }

    private void send(HttpRequest.Builder request) throws IOException, InterruptedException {
        if (!cookies.isEmpty()) {
            request.header("Cookie", cookies.entrySet().stream()
                    .map(cookie -> cookie.getKey() + "=" + cookie.getValue()).collect(Collectors.joining("; ")));
        }
        response = http.send(request.build(), BodyHandlers.ofString());
        if (response.statusCode() == 302) {
            lastRedirect = response;
        }
        for (String header : response.headers().allValues("Set-Cookie")) {
            String[] cookie = header.split(";", 2)[0].split("=", 2);
            if (cookie[1].isEmpty() || header.contains("Max-Age=0")) {
                cookies.remove(cookie[0]);
            } else {
                cookies.put(cookie[0], cookie[1]);
            }
        }
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private String location() {
        return response.headers().firstValue("Location").orElseThrow();
    }

    private Map<String, String> locationParams() {
        return UriComponentsBuilder.fromUriString(location()).build().getQueryParams().toSingleValueMap()
                .entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                        param -> URLDecoder.decode(param.getValue(), StandardCharsets.UTF_8)));
    }

    // 같은 쿠키가 두 번 오면 브라우저는 마지막 값을 쓴다.
    private String setCookie(String name) {
        return response.headers().allValues("Set-Cookie").stream()
                .filter(header -> header.startsWith(name + "=")).reduce((first, last) -> last).orElseThrow();
    }

    private void setLastAccess(Duration ago) {
        long lastAccess = System.currentTimeMillis() - ago.toMillis();
        jdbc.update("UPDATE spring_session SET last_access_time = ?, expiry_time = ?",
                lastAccess, lastAccess + Duration.ofDays(14).toMillis());
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private static Map<String, String> googleSettings() {
        return new HashMap<>(Map.of(
                "mentick.auth.google.client-id", FakeGoogle.CLIENT_ID,
                "mentick.auth.google.client-secret", "test-secret",
                "mentick.auth.google.authorization-uri", google.url("/auth"),
                "mentick.auth.google.token-uri", google.url("/token"),
                "mentick.auth.google.jwk-set-uri", google.url("/certs")));
    }
}
