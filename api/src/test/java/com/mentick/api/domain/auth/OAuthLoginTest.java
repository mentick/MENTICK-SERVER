package com.mentick.api.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mentick.api.domain.auth.controller.AuthController;
import com.mentick.api.domain.auth.dto.OAuthLoginRequest;
import com.mentick.api.domain.auth.service.AuthService;
import com.mentick.api.domain.auth.service.OAuthLoginService;
import com.mentick.api.domain.user.service.ConsentService;
import com.mentick.api.global.config.SecurityConfig;
import com.mentick.api.global.security.JwtConfig;
import com.mentick.api.global.security.JwtProvider;
import com.mentick.api.global.security.SecurityErrorHandler;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.common.port.AuthProvider;
import com.mentick.common.port.AuthProvider.ExternalUser;
import com.mentick.storage.user.AuthProviderType;
import com.mentick.storage.user.ConsentType;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserConsentRepository;
import com.mentick.storage.user.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(AuthController.class)
@ActiveProfiles("local")
@Import({SecurityConfig.class, JwtConfig.class, JwtProvider.class, SecurityErrorHandler.class, AuthService.class,
        OAuthLoginService.class, ConsentService.class})
class OAuthLoginTest {

    private static final String PATH = "/api/v1/auth/oauth/google";
    private static final String REDIRECT_URI = "http://localhost:5173/login/callback";
    private static final String BODY = """
            {"code": "4/0AbCD", "redirectUri": "%s"}""".formatted(REDIRECT_URI);

    @Autowired MockMvc mockMvc;
    @MockitoBean AuthProvider authProvider;
    @MockitoBean UserRepository userRepository;
    @MockitoBean UserConsentRepository userConsentRepository;

    @BeforeEach
    void setUp() {
        givenGoogleUser("멘틱");
        given(userRepository.saveAndFlush(any())).willAnswer(invocation -> withId(invocation.getArgument(0)));
    }

    @Test
    @DisplayName("처음 로그인하면 구글 회원으로 가입하고 필수 동의가 필요하다고 응답한다")
    void newUser() throws Exception {
        send(PATH, BODY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.isNewUser").value(true))
                .andExpect(jsonPath("$.data.consentRequired").value(true))
                .andExpect(jsonPath("$.data.user.id").value("7"))
                .andExpect(jsonPath("$.data.user.name").value("멘틱"))
                .andExpect(jsonPath("$.data.user.email").value("mentick@gmail.com"))
                .andExpect(jsonPath("$.data.user.provider").value("GOOGLE"));

        User saved = savedUser();
        assertThat(saved.getProviderSubject()).isEqualTo("google-sub");
        assertThat(saved.getPasswordHash()).isNull();
    }

    @Test
    @DisplayName("구글 이름이 없으면 이메일 앞부분을 쓰고, 100자가 넘으면 자른다")
    void userName() throws Exception {
        givenGoogleUser(null);
        send(PATH, BODY).andExpect(jsonPath("$.data.user.name").value("mentick"));

        givenGoogleUser("가".repeat(101));
        send(PATH, BODY).andExpect(jsonPath("$.data.user.name").value("가".repeat(100)));
    }

    @Test
    @DisplayName("기존 구글 회원은 다시 저장하지 않고, 동의를 마쳤으면 consentRequired가 false")
    void existingUser() throws Exception {
        givenExistingGoogleUser();
        given(userConsentRepository.findAgreedTypes(7L, "2026-12")).willReturn(Set.of(ConsentType.values()));

        send(PATH, BODY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isNewUser").value(false))
                .andExpect(jsonPath("$.data.consentRequired").value(false));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("이메일로 이미 가입했으면 합치지 않고 409와 가입 방식을 응답한다")
    void registeredWithPassword() throws Exception {
        given(userRepository.findByEmail("mentick@gmail.com"))
                .willReturn(Optional.of(User.createWithEmail("mentick@gmail.com", "hash", "mentick")));

        send(PATH, BODY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_REGISTERED_WITH_PASSWORD"))
                .andExpect(jsonPath("$.data.provider").value("EMAIL"));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("동시에 가입해 유니크 제약에 걸리면 먼저 만들어진 회원으로 로그인한다")
    void signupRace() throws Exception {
        User existing = googleUser();
        given(userRepository.findByProviderAndProviderSubject(AuthProviderType.GOOGLE, "google-sub"))
                .willReturn(Optional.empty())
                .willReturn(Optional.of(existing));
        willThrow(new DataIntegrityViolationException("duplicate")).given(userRepository).saveAndFlush(any());

        send(PATH, BODY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isNewUser").value(false))
                .andExpect(jsonPath("$.data.user.id").value("7"));
    }

    @Test
    @DisplayName("이메일을 확인하기 직전에 같은 구글 계정이 가입했으면 409가 아니라 로그인한다")
    void signupRaceBeforeEmailCheck() throws Exception {
        User existing = googleUser();
        given(userRepository.findByEmail("mentick@gmail.com")).willReturn(Optional.of(existing));

        send(PATH, BODY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isNewUser").value(false))
                .andExpect(jsonPath("$.data.user.id").value("7"));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("같은 이메일을 다른 구글 계정이 쓰고 있으면 409")
    void emailUsedByOtherGoogleUser() throws Exception {
        User other = withId(User.createWithGoogle("other-sub", "mentick@gmail.com", "다른 회원"));
        given(userRepository.findByEmail("mentick@gmail.com")).willReturn(Optional.of(other));

        send(PATH, BODY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"))
                .andExpect(jsonPath("$.data.provider").value("GOOGLE"));
    }

    @Test
    @DisplayName("탈퇴한 회원은 토큰을 받을 수 없다")
    void deletedUser() throws Exception {
        ReflectionTestUtils.setField(givenExistingGoogleUser(), "deletedAt", Instant.now());

        send(PATH, BODY).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("코드가 틀리면 INVALID_OAUTH_CODE, 구글 장애면 SERVICE_UNAVAILABLE")
    void googleRejects() throws Exception {
        given(authProvider.authenticate(anyString(), anyString())).willReturn(Optional.empty());
        send(PATH, BODY).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_OAUTH_CODE"));

        given(authProvider.authenticate(anyString(), anyString()))
                .willThrow(new CustomException(CommonErrorCode.SERVICE_UNAVAILABLE));
        send(PATH, BODY).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }

    @Test
    @DisplayName("구글 어댑터를 끄면 SERVICE_UNAVAILABLE")
    void googleDisabled() {
        OAuthLoginService service = new OAuthLoginService(
                new StaticListableBeanFactory().getBeanProvider(AuthProvider.class), userRepository, null, null);

        assertThatThrownBy(() -> service.login("google", new OAuthLoginRequest("code", REDIRECT_URI)))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("지원하지 않는 provider와 빠진 값은 구글을 호출하지 않고 400")
    void invalidRequest() throws Exception {
        for (String provider : new String[]{"kakao", "email"}) {
            send("/api/v1/auth/oauth/" + provider, BODY)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("UNSUPPORTED_PROVIDER"));
        }
        for (String body : new String[]{"{}", "{\"code\": \"a\"}", "{\"code\": \" \", \"redirectUri\": \"b\"}"}) {
            send(PATH, body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        verify(authProvider, never()).authenticate(any(), any());
    }

    @Test
    @DisplayName("잘못된 토큰이 헤더에 남아 있어도 로그인할 수 있다")
    void loginWithInvalidToken() throws Exception {
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY)
                        .header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isOk());
    }

    private ResultActions send(String path, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void givenGoogleUser(String name) {
        given(authProvider.authenticate("4/0AbCD", REDIRECT_URI))
                .willReturn(Optional.of(new ExternalUser("google-sub", "Mentick@gmail.com", name)));
    }

    private User givenExistingGoogleUser() {
        User user = googleUser();
        given(userRepository.findByProviderAndProviderSubject(AuthProviderType.GOOGLE, "google-sub"))
                .willReturn(Optional.of(user));
        return user;
    }

    private User savedUser() {
        ArgumentCaptor<User> saved = ArgumentCaptor.captor();
        verify(userRepository).saveAndFlush(saved.capture());
        return saved.getValue();
    }

    private static User googleUser() {
        return withId(User.createWithGoogle("google-sub", "mentick@gmail.com", "멘틱"));
    }

    private static User withId(User user) {
        ReflectionTestUtils.setField(user, "id", 7L);
        return user;
    }
}
