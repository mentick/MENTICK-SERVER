package com.mentick.api.domain.auth;

import static com.mentick.api.support.TestRequests.csrf;
import static com.mentick.api.support.TestRequests.loginAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mentick.api.domain.auth.controller.AuthController;
import com.mentick.api.domain.auth.controller.EmailAuthController;
import com.mentick.api.domain.auth.service.AuthService;
import com.mentick.api.global.security.LoginUser;
import com.mentick.api.support.ImportSecurity;
import com.mentick.storage.user.AuthProviderType;
import com.mentick.storage.user.ConsentType;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserConsent;
import com.mentick.storage.user.UserConsentRepository;
import com.mentick.storage.user.UserRepository;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(controllers = {AuthController.class, EmailAuthController.class},
        properties = "mentick.auth.google.client-id=")
@ActiveProfiles("local")
@ImportSecurity
@Import({AuthService.class, AuthControllerTest.ProtectedController.class})
class AuthControllerTest {

    private static final String CONSENTS = """
            [{"kind": "TERMS", "version": "2026-12"}, {"kind": "PRIVACY", "version": "2026-12"},
             {"kind": "RECORDING_CONSENT", "version": "2026-12"}]""";
    private static final String SIGNUP_BODY = signupBody("Mentick@gmail.com", "password123", "password123", CONSENTS);
    private static final String LOGIN_BODY = """
            {"email": "mentick@gmail.com", "password": "password123"}""";

    @Autowired MockMvc mockMvc;
    @Autowired PasswordEncoder passwordEncoder;
    @MockitoBean UserRepository userRepository;
    @MockitoBean UserConsentRepository userConsentRepository;

    @Test
    @DisplayName("회원가입하면 비밀번호를 해시로 저장하고 로그인한다")
    void signup() throws Exception {
        long userId = 843920174635028480L;
        given(userRepository.saveAndFlush(any())).willAnswer(invocation -> {
            User user = invocation.getArgument(0);
            ReflectionTestUtils.setField(user, "id", userId);
            return user;
        });

        MockHttpSession session = (MockHttpSession) send("/api/v1/auth/signup", SIGNUP_BODY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(201))
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.user.id").value(String.valueOf(userId)))
                .andExpect(jsonPath("$.data.user.name").value("mentick"))
                .andExpect(jsonPath("$.data.user.email").value("mentick@gmail.com"))
                .andExpect(jsonPath("$.data.user.provider").value("EMAIL"))
                .andExpect(jsonPath("$.data.accessToken").doesNotExist())
                .andReturn().getRequest().getSession(false);

        ArgumentCaptor<User> saved = ArgumentCaptor.captor();
        verify(userRepository).saveAndFlush(saved.capture());
        assertThat(passwordEncoder.matches("password123", saved.getValue().getPasswordHash())).isTrue();

        ArgumentCaptor<List<UserConsent>> consents = ArgumentCaptor.captor();
        verify(userConsentRepository).saveAll(consents.capture());
        assertThat(consents.getValue()).extracting(UserConsent::getType)
                .containsExactlyInAnyOrder(ConsentType.values());

        givenAccess(userId, ConsentType.values());
        mockMvc.perform(get("/api/v1/test/me").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(String.valueOf(userId)));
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
        given(userRepository.saveAndFlush(any())).willThrow(violation("uk_users_provider_subject"));

        send("/api/v1/auth/signup", SIGNUP_BODY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
    }

    @Test
    @DisplayName("이메일 중복이 아닌 DB 제약 위반은 409로 바꾸지 않고 500")
    void signupOtherViolation() throws Exception {
        for (String constraint : new String[]{"users_pkey", null}) {
            willThrow(violation(constraint)).given(userRepository).saveAndFlush(any());

            send("/api/v1/auth/signup", SIGNUP_BODY)
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));
        }
    }

    @Test
    @DisplayName("같은 약관을 두 번 보내면 버전 순서와 상관없이 400")
    void signupDuplicatedConsent() throws Exception {
        String oldTerms = "{\"kind\": \"TERMS\", \"version\": \"2025-01\"}";
        for (String consents : new String[]{
                CONSENTS.replaceFirst("\\[", "[" + oldTerms + ", "),
                CONSENTS.replaceFirst("]", ", " + oldTerms + "]")}) {
            send("/api/v1/auth/signup", signupBody("a@b.com", "password123", "password123", consents))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                    .andExpect(jsonPath("$.message").value("중복된 약관 동의 항목이 있습니다."));
        }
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
    @DisplayName("로그인하면 회원 정보를 응답하고, 틀린 비밀번호와 없는 이메일은 같은 401")
    void login() throws Exception {
        givenUser(1L);

        send("/api/v1/auth/login", LOGIN_BODY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.email").value("mentick@gmail.com"));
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
    @DisplayName("보호된 API: 세션이 없거나 없는 회원이면 401이고, 로그인했으면 회원 id를 읽을 수 있다")
    void protectedApi() throws Exception {
        mockMvc.perform(get("/api/v1/test/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mockMvc.perform(get("/api/v1/test/me").with(loginAs(7L)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        givenAccess(7L, ConsentType.values());
        mockMvc.perform(get("/api/v1/test/me").with(loginAs(7L)))
                .andExpect(status().isOk())
                .andExpect(content().string("7"));
    }

    @Test
    @DisplayName("구글 설정이 비어 있으면 구글로 보내지 않고 시작 화면에 이유를 전달한다")
    void googleNotConfigured() throws Exception {
        mockMvc.perform(get("/api/v1/auth/oauth/google"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("http://localhost:5173/sign-in?error=SERVICE_UNAVAILABLE"));
    }

    private ResultActions send(String path, String body) throws Exception {
        return mockMvc.perform(post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String signupBody(String email, String password, String passwordConfirm, String consents) {
        return """
                {"email": "%s", "password": "%s", "passwordConfirm": "%s", "consents": %s}"""
                .formatted(email, password, passwordConfirm, consents);
    }

    private void givenUser(Long id) {
        User user = User.createWithEmail("mentick@gmail.com", passwordEncoder.encode("password123"), "mentick");
        ReflectionTestUtils.setField(user, "id", id);
        given(userRepository.findByEmail("mentick@gmail.com")).willReturn(Optional.of(user));
    }

    private static DataIntegrityViolationException violation(String constraint) {
        return new DataIntegrityViolationException("violation",
                new ConstraintViolationException("violation", new SQLException(), constraint));
    }

    private void givenAccess(Long userId, ConsentType... agreedTypes) {
        given(userRepository.findAgreedTypesOfActiveUser(userId, "2026-12")).willReturn(List.of(agreedTypes));
    }

    @TestComponent
    @RestController
    static class ProtectedController {

        @GetMapping("/api/v1/test/me")
        String me(@AuthenticationPrincipal LoginUser loginUser) {
            return loginUser.getName();
        }
    }
}
