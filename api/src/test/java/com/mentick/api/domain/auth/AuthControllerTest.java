package com.mentick.api.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mentick.api.domain.auth.controller.AuthController;
import com.mentick.api.domain.auth.service.AuthService;
import com.mentick.api.global.config.SecurityConfig;
import com.mentick.api.global.security.JwtConfig;
import com.mentick.api.global.security.JwtProvider;
import com.mentick.api.global.security.SecurityErrorHandler;
import com.mentick.storage.user.AuthProviderType;
import com.mentick.storage.user.ConsentType;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserConsent;
import com.mentick.storage.user.UserConsentRepository;
import com.mentick.storage.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(AuthController.class)
@ActiveProfiles("local")
@Import({SecurityConfig.class, JwtConfig.class, JwtProvider.class, SecurityErrorHandler.class, AuthService.class})
class AuthControllerTest {

    private static final String CONSENTS = """
            [{"kind": "TERMS", "version": "2026-12"}, {"kind": "PRIVACY", "version": "2026-12"},
             {"kind": "RECORDING_CONSENT", "version": "2026-12"}]""";
    private static final String SIGNUP_BODY = signupBody("Mentick@gmail.com", "password123", "password123", CONSENTS);
    private static final String LOGIN_BODY = """
            {"email": "mentick@gmail.com", "password": "password123"}""";

    @Autowired MockMvc mockMvc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtEncoder jwtEncoder;
    @Autowired JwtDecoder jwtDecoder;
    @Autowired JwtProvider jwtProvider;
    @MockitoBean UserRepository userRepository;
    @MockitoBean UserConsentRepository userConsentRepository;

    @Test
    @DisplayName("회원가입하면 비밀번호를 해시로 저장하고 액세스 토큰을 발급한다")
    void signup() throws Exception {
        UUID userId = UUID.randomUUID();
        given(userRepository.saveAndFlush(any())).willAnswer(invocation -> {
            User user = invocation.getArgument(0);
            ReflectionTestUtils.setField(user, "id", userId);
            return user;
        });

        String body = send("/api/v1/auth/signup", SIGNUP_BODY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(201))
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.user.id").value(userId.toString()))
                .andExpect(jsonPath("$.data.user.name").value("mentick"))
                .andExpect(jsonPath("$.data.user.email").value("mentick@gmail.com"))
                .andExpect(jsonPath("$.data.user.provider").value("EMAIL"))
                .andReturn().getResponse().getContentAsString();

        ArgumentCaptor<User> saved = ArgumentCaptor.captor();
        verify(userRepository).saveAndFlush(saved.capture());
        assertThat(passwordEncoder.matches("password123", saved.getValue().getPasswordHash())).isTrue();

        ArgumentCaptor<List<UserConsent>> consents = ArgumentCaptor.captor();
        verify(userConsentRepository).saveAll(consents.capture());
        assertThat(consents.getValue()).extracting(UserConsent::getType)
                .containsExactlyInAnyOrder(ConsentType.values());

        String token = body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");
        assertThat(jwtDecoder.decode(token).getSubject()).isEqualTo(userId.toString());
    }

    @Test
    @DisplayName("이미 가입된 이메일이면 409와 가입 방식을 응답한다")
    void signupDuplicate() throws Exception {
        User google = User.createWithEmail("mentick@gmail.com", null, "mentick");
        ReflectionTestUtils.setField(google, "provider", AuthProviderType.GOOGLE);
        given(userRepository.findByEmail("mentick@gmail.com")).willReturn(Optional.of(google));

        send("/api/v1/auth/signup", SIGNUP_BODY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"))
                .andExpect(jsonPath("$.data.provider").value("GOOGLE"));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("동시에 가입해 DB 유니크 제약에 걸려도 409")
    void signupRace() throws Exception {
        given(userRepository.saveAndFlush(any())).willThrow(new DataIntegrityViolationException("duplicate"));

        send("/api/v1/auth/signup", SIGNUP_BODY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
    }

    @Test
    @DisplayName("이메일·비밀번호 형식, 비밀번호 확인, 약관 버전, JSON이 틀리면 400")
    void signupInvalid() throws Exception {
        for (String body : new String[]{
                signupBody("not-email", "password123", "password123", CONSENTS),
                signupBody("a@b.com", "short", "short", CONSENTS),
                signupBody("a@b.com", "password123", "password124", CONSENTS),
                signupBody("a@b.com", "password123", "password123", CONSENTS.replaceFirst("2026-12", "2025-01")),
                signupBody("a@b.com", "password123", "password123", "[null]"),
                signupBody("a@b.com", "password123", "password123", "[{\"kind\": \"OTHER\", \"version\": \"1\"}]"),
                "{"}) {
            send("/api/v1/auth/signup", body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
    }

    @Test
    @DisplayName("필수 동의가 하나라도 없으면 400 CONSENT_REQUIRED")
    void signupWithoutConsent() throws Exception {
        for (String consents : new String[]{"null", "[]", "[{\"kind\": \"TERMS\", \"version\": \"2026-12\"}]"}) {
            send("/api/v1/auth/signup", signupBody("a@b.com", "password123", "password123", consents))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));
        }
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("로그인하면 토큰을 발급하고, 틀린 비밀번호와 없는 이메일은 같은 401")
    void login() throws Exception {
        givenUser(UUID.randomUUID());

        send("/api/v1/auth/login", LOGIN_BODY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.email").value("mentick@gmail.com"))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());
        for (String body : new String[]{
                "{\"email\": \"mentick@gmail.com\", \"password\": \"wrong-password\"}",
                "{\"email\": \"nobody@gmail.com\", \"password\": \"password123\"}"}) {
            send("/api/v1/auth/login", body)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
    }

    @Test
    @DisplayName("로그인 이메일 형식이 틀리면 400")
    void loginInvalid() throws Exception {
        for (String email : new String[]{"not-email", "a\\u0000@b.com"}) {
            send("/api/v1/auth/login", "{\"email\": \"" + email + "\", \"password\": \"password123\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        verify(userRepository, never()).findByEmail(any());
    }

    @Test
    @DisplayName("보호된 API: 토큰 없음, 만료, 위조는 401이고 정상 토큰은 인증을 통과한다")
    void protectedApi() throws Exception {
        mockMvc.perform(get("/api/v1/none"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        for (String token : new String[]{expiredToken(), "not-a-jwt"}) {
            mockMvc.perform(get("/api/v1/none").header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }

        int status = mockMvc.perform(get("/api/v1/none")
                        .header("Authorization", "Bearer " + jwtProvider.createAccessToken(UUID.randomUUID())))
                .andReturn().getResponse().getStatus();
        assertThat(status).isNotIn(401, 403);
    }

    @Test
    @DisplayName("만료된 토큰이 헤더에 있어도 로그인할 수 있다")
    void loginWithExpiredToken() throws Exception {
        givenUser(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY)
                        .header("Authorization", "Bearer " + expiredToken()))
                .andExpect(status().isOk());
    }

    private ResultActions send(String path, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String signupBody(String email, String password, String passwordConfirm, String consents) {
        return """
                {"email": "%s", "password": "%s", "passwordConfirm": "%s", "consents": %s}"""
                .formatted(email, password, passwordConfirm, consents);
    }

    private void givenUser(UUID id) {
        User user = User.createWithEmail("mentick@gmail.com", passwordEncoder.encode("password123"), "mentick");
        ReflectionTestUtils.setField(user, "id", id);
        given(userRepository.findByEmail("mentick@gmail.com")).willReturn(Optional.of(user));
    }

    private String expiredToken() {
        Instant now = Instant.now();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwtClaimsSet.builder()
                .subject(UUID.randomUUID().toString())
                .issuedAt(now.minusSeconds(7200))
                .expiresAt(now.minusSeconds(3600))
                .build())).getTokenValue();
    }
}
