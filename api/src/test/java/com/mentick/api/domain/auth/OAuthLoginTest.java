package com.mentick.api.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.mentick.api.domain.auth.exception.AuthErrorCode;
import com.mentick.api.domain.auth.service.OAuthLoginService;
import com.mentick.api.domain.auth.service.OAuthLoginService.LoginResult;
import com.mentick.api.domain.user.service.ConsentService;
import com.mentick.common.exception.CustomException;
import com.mentick.storage.user.AuthProviderType;
import com.mentick.storage.user.ConsentType;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserConsentRepository;
import com.mentick.storage.user.UserRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OAuthLoginTest {

    private final Map<String, Object> claims = new HashMap<>(Map.of(
            "sub", "google-sub", "email", "Mentick@gmail.com", "email_verified", true, "name", "멘틱",
            "picture", "https://example.com/new.png"));

    @Mock UserRepository userRepository;
    @Mock UserConsentRepository userConsentRepository;
    private OAuthLoginService service;

    @BeforeEach
    void setUp() {
        service = new OAuthLoginService(userRepository, new ConsentService(userRepository, userConsentRepository));
        given(userRepository.saveAndFlush(any())).willAnswer(invocation -> withId(invocation.getArgument(0)));
    }

    @Test
    @DisplayName("처음 로그인하면 구글 회원으로 가입하고 필수 동의가 필요하다")
    void newUser() {
        assertThat(login()).isEqualTo(new LoginResult(7L, true, false));

        User saved = savedUser();
        assertThat(saved.getProvider()).isEqualTo(AuthProviderType.GOOGLE);
        assertThat(saved.getProviderSubject()).isEqualTo("google-sub");
        assertThat(saved.getEmail()).isEqualTo("mentick@gmail.com");
        assertThat(saved.getName()).isEqualTo("멘틱");
        assertThat(saved.getProfileImageUrl()).isEqualTo("https://example.com/new.png");
        assertThat(saved.getPasswordHash()).isNull();
    }

    @Test
    @DisplayName("구글 이름이 없으면 이메일 앞부분을 쓰고, 100자가 넘으면 자른다")
    void userName() {
        claims.remove("name");
        login();
        assertThat(savedUser().getName()).isEqualTo("mentick");

        claims.put("name", "가".repeat(101));
        login();
        assertThat(savedUser().getName()).isEqualTo("가".repeat(100));
    }

    @Test
    @DisplayName("기존 구글 회원은 다시 저장하지 않고, 동의를 마쳤으면 consentRequired가 false")
    void existingUser() {
        givenExistingGoogleUser();
        given(userConsentRepository.findAgreedTypes(7L, "2026-12")).willReturn(Set.of(ConsentType.values()));

        assertThat(login()).isEqualTo(new LoginResult(7L, false, false));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("로그인할 때 프로필 이미지가 바뀌었으면 저장하고, 같거나 구글이 보내지 않으면 그대로 둔다")
    void profileImage() {
        User user = givenExistingGoogleUser();
        login();
        verify(userRepository).updateProfileImageUrl(eq(7L), eq("https://example.com/new.png"), any());

        ReflectionTestUtils.setField(user, "profileImageUrl", "https://example.com/new.png");
        login();
        claims.remove("picture");
        login();
        verify(userRepository, times(1)).updateProfileImageUrl(any(), any(), any());
    }

    @Test
    @DisplayName("이메일로 이미 가입했으면 합치지 않고 거부한다")
    void registeredWithPassword() {
        given(userRepository.findByEmail("mentick@gmail.com"))
                .willReturn(Optional.of(User.createWithEmail("mentick@gmail.com", "hash", "mentick")));

        assertRejected(AuthErrorCode.EMAIL_REGISTERED_WITH_PASSWORD);
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("동시에 가입해 유니크 제약에 걸리면 먼저 만들어진 회원으로 로그인한다")
    void signupRace() {
        User existing = googleUser();
        given(userRepository.findByProviderAndProviderSubject(AuthProviderType.GOOGLE, "google-sub"))
                .willReturn(Optional.empty())
                .willReturn(Optional.of(existing));
        willThrow(new DataIntegrityViolationException("duplicate")).given(userRepository).saveAndFlush(any());

        assertThat(login().userId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("이메일을 확인하기 직전에 같은 구글 계정이 가입했으면 거부하지 않고 로그인한다")
    void signupRaceBeforeEmailCheck() {
        User existing = googleUser();
        given(userRepository.findByEmail("mentick@gmail.com")).willReturn(Optional.of(existing));

        assertThat(login().userId()).isEqualTo(7L);
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("같은 이메일을 다른 구글 계정이 쓰고 있으면 거부한다")
    void emailUsedByOtherGoogleUser() {
        User other = withId(User.createWithGoogle("other-sub", "mentick@gmail.com", "다른 회원", null));
        given(userRepository.findByEmail("mentick@gmail.com")).willReturn(Optional.of(other));

        assertRejected(AuthErrorCode.EMAIL_ALREADY_EXISTS);
    }

    @Test
    @DisplayName("탈퇴한 회원은 복구되면 로그인하고, 보관 기간이 지났으면 거부한다")
    void withdrawnUser() {
        givenExistingGoogleUser().withdraw(Instant.now());
        given(userRepository.restore(eq(7L), any(), any())).willReturn(1).willReturn(0);

        assertThat(login()).isEqualTo(new LoginResult(7L, true, true));
        assertRejected(AuthErrorCode.WITHDRAWN_USER);
    }

    @Test
    @DisplayName("이메일이 없거나 인증되지 않았으면 회원을 찾지 않고 거부한다")
    void emailNotVerified() {
        claims.put("email_verified", false);
        assertRejected(AuthErrorCode.EMAIL_NOT_VERIFIED);
        claims.remove("email_verified");
        assertRejected(AuthErrorCode.EMAIL_NOT_VERIFIED);
        claims.put("email_verified", true);
        claims.remove("email");
        assertRejected(AuthErrorCode.EMAIL_NOT_VERIFIED);

        verify(userRepository, never()).findByProviderAndProviderSubject(any(), any());
    }

    private LoginResult login() {
        Instant now = Instant.now();
        OidcUser googleUser = new DefaultOidcUser(
                List.of(), new OidcIdToken("token", now, now.plusSeconds(60), claims));
        return service.login(googleUser);
    }

    private void assertRejected(AuthErrorCode expected) {
        assertThatThrownBy(this::login).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }

    private User givenExistingGoogleUser() {
        User user = googleUser();
        given(userRepository.findByProviderAndProviderSubject(AuthProviderType.GOOGLE, "google-sub"))
                .willReturn(Optional.of(user));
        return user;
    }

    private User savedUser() {
        ArgumentCaptor<User> saved = ArgumentCaptor.captor();
        verify(userRepository, atLeastOnce()).saveAndFlush(saved.capture());
        return saved.getValue();
    }

    private static User googleUser() {
        return withId(User.createWithGoogle("google-sub", "mentick@gmail.com", "멘틱", null));
    }

    private static User withId(User user) {
        ReflectionTestUtils.setField(user, "id", 7L);
        return user;
    }
}
