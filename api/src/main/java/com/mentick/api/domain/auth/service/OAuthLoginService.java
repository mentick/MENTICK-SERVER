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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

// 구글 응답을 기다리는 동안 DB 커넥션을 잡고 있지 않도록 @Transactional을 붙이지 않는다.
@Service
@RequiredArgsConstructor
public class OAuthLoginService {

    private static final String GOOGLE = "google";
    private static final int MAX_NAME_LENGTH = 100;

    // 설정으로 구글 어댑터를 끄면 빈이 없다. 그래도 서버는 켜지고 구글 로그인만 503으로 응답한다.
    private final ObjectProvider<AuthProvider> authProvider;
    private final UserRepository userRepository;
    private final ConsentService consentService;
    private final JwtProvider jwtProvider;

    public OAuthLoginResponse login(String provider, OAuthLoginRequest request) {
        if (!GOOGLE.equals(provider)) {
            throw new CustomException(AuthErrorCode.UNSUPPORTED_PROVIDER);
        }
        AuthProvider google = authProvider.getIfAvailable();
        if (google == null) {
            throw new CustomException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
        ExternalUser googleUser = google.authenticate(request.code(), request.redirectUri())
                .orElseThrow(() -> new CustomException(AuthErrorCode.INVALID_OAUTH_CODE));

        // 이메일은 바뀔 수 있으므로 구글이 준 사용자 ID로 회원을 찾는다.
        LoginUser loginUser = findUser(googleUser)
                .map(user -> new LoginUser(user, false))
                .orElseGet(() -> register(googleUser));
        User user = loginUser.user();
        if (user.getDeletedAt() != null) {
            throw new CustomException(CommonErrorCode.FORBIDDEN, "탈퇴한 계정입니다.");
        }
        return OAuthLoginResponse.of(
                jwtProvider.createAccessToken(user.getId()),
                loginUser.isNewUser(),
                consentService.isConsentRequired(user.getId()),
                user);
    }

    private LoginUser register(ExternalUser googleUser) {
        String email = googleUser.email().toLowerCase(Locale.ROOT);
        Optional<User> emailOwner = userRepository.findByEmail(email);
        if (emailOwner.isPresent()) {
            return loginAsSameUser(emailOwner.get(), googleUser);
        }
        try {
            User user = userRepository.saveAndFlush(
                    User.createWithGoogle(googleUser.subject(), email, nameOf(googleUser, email)));
            return new LoginUser(user, true);
        } catch (DataIntegrityViolationException e) {
            // 동시에 가입해 유니크 제약에 걸리면 먼저 만들어진 회원을 찾는다.
            User winner = findUser(googleUser)
                    .or(() -> userRepository.findByEmail(email))
                    .orElseThrow(() -> e);
            return loginAsSameUser(winner, googleUser);
        }
    }

    // 동시에 들어온 다른 요청이 같은 구글 계정으로 먼저 가입했으면 그 회원으로 로그인한다.
    // 그 외에는 이메일이 겹친 것이고, 가입 방식이 달라도 계정을 자동으로 합치지 않는다.
    private static LoginUser loginAsSameUser(User user, ExternalUser googleUser) {
        if (user.getProvider() == AuthProviderType.GOOGLE
                && user.getProviderSubject().equals(googleUser.subject())) {
            return new LoginUser(user, false);
        }
        AuthErrorCode errorCode = user.getProvider() == AuthProviderType.EMAIL
                ? AuthErrorCode.EMAIL_REGISTERED_WITH_PASSWORD
                : AuthErrorCode.EMAIL_ALREADY_EXISTS;
        throw new CustomException(errorCode, errorCode.message(), new EmailAlreadyExistsResponse(user.getProvider()));
    }

    private Optional<User> findUser(ExternalUser googleUser) {
        return userRepository.findByProviderAndProviderSubject(AuthProviderType.GOOGLE, googleUser.subject());
    }

    private static String nameOf(ExternalUser googleUser, String email) {
        String name = googleUser.name() == null || googleUser.name().isBlank()
                ? email.substring(0, email.indexOf('@'))
                : googleUser.name();
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }

    private record LoginUser(User user, boolean isNewUser) {
    }
}
