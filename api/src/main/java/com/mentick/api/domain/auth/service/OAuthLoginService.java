package com.mentick.api.domain.auth.service;

import com.mentick.api.domain.auth.dto.EmailAlreadyExistsResponse;
import com.mentick.api.domain.auth.dto.OAuthLoginRequest;
import com.mentick.api.domain.auth.dto.OAuthLoginResponse;
import com.mentick.api.domain.auth.exception.AuthErrorCode;
import com.mentick.api.domain.user.service.ConsentService;
import com.mentick.api.global.security.JwtProvider;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.common.port.AuthProvider;
import com.mentick.common.port.AuthProvider.ExternalUser;
import com.mentick.storage.user.AuthProviderType;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserRepository;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

// 구글 응답을 기다리는 동안 DB 커넥션을 잡고 있지 않도록 @Transactional을 붙이지 않는다.
@Service
@RequiredArgsConstructor
public class OAuthLoginService {

    private static final String GOOGLE = "google";
    private static final int MAX_NAME_LENGTH = 100;

    private final AuthProvider authProvider;
    private final UserRepository userRepository;
    private final ConsentService consentService;
    private final JwtProvider jwtProvider;

    public OAuthLoginResponse login(String provider, OAuthLoginRequest request) {
        if (!GOOGLE.equals(provider)) {
            throw new CustomException(AuthErrorCode.UNSUPPORTED_PROVIDER);
        }
        ExternalUser googleUser = authProvider.authenticate(request.code(), request.redirectUri())
                .orElseThrow(() -> new CustomException(AuthErrorCode.INVALID_OAUTH_CODE));

        // 이메일은 바뀔 수 있으므로 구글이 준 사용자 ID로 회원을 찾는다.
        Optional<User> found = findUser(googleUser);
        User user = found.orElseGet(() -> register(googleUser));
        if (user.getDeletedAt() != null) {
            throw new CustomException(CommonErrorCode.FORBIDDEN, "탈퇴한 계정입니다.");
        }
        return OAuthLoginResponse.of(
                jwtProvider.createAccessToken(user.getId()),
                found.isEmpty(),
                consentService.isConsentRequired(user.getId()),
                user);
    }

    private User register(ExternalUser googleUser) {
        String email = googleUser.email().toLowerCase(Locale.ROOT);
        requireUnusedEmail(email);
        try {
            return userRepository.saveAndFlush(
                    User.createWithGoogle(googleUser.subject(), email, nameOf(googleUser, email)));
        } catch (DataIntegrityViolationException e) {
            // 동시에 가입해 유니크 제약에 걸리면, 같은 구글 계정은 먼저 만들어진 회원으로 로그인한다.
            return findUser(googleUser).orElseThrow(() -> {
                requireUnusedEmail(email);
                return e;
            });
        }
    }

    private Optional<User> findUser(ExternalUser googleUser) {
        return userRepository.findByProviderAndProviderSubject(AuthProviderType.GOOGLE, googleUser.subject());
    }

    // 이메일 하나에 계정 하나이고, 가입 방식이 달라도 계정을 자동으로 합치지 않는다.
    private void requireUnusedEmail(String email) {
        userRepository.findByEmail(email).ifPresent(user -> {
            AuthErrorCode errorCode = user.getProvider() == AuthProviderType.EMAIL
                    ? AuthErrorCode.EMAIL_REGISTERED_WITH_PASSWORD
                    : AuthErrorCode.EMAIL_ALREADY_EXISTS;
            throw new CustomException(
                    errorCode, errorCode.message(), new EmailAlreadyExistsResponse(user.getProvider()));
        });
    }

    private static String nameOf(ExternalUser googleUser, String email) {
        String name = googleUser.name() == null || googleUser.name().isBlank()
                ? email.substring(0, email.indexOf('@'))
                : googleUser.name();
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }
}
