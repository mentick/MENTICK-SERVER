package com.mentick.api.domain.auth.service;

import com.mentick.api.domain.auth.exception.AuthErrorCode;
import com.mentick.api.domain.user.service.ConsentService;
import com.mentick.common.exception.CustomException;
import com.mentick.storage.user.AuthProviderType;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserRepository;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

// 동시 가입으로 저장이 실패한 뒤에도 다시 조회해야 하므로 전체를 @Transactional로 묶지 않는다.
@Service
@RequiredArgsConstructor
public class OAuthLoginService {

    private static final int MAX_NAME_LENGTH = 100;

    private final UserRepository userRepository;
    private final ConsentService consentService;

    public LoginResult login(OidcUser googleUser) {
        // 인증되지 않은 이메일을 받으면 남의 이메일로 계정을 먼저 만들 수 있다.
        if (googleUser.getEmail() == null || !Boolean.TRUE.equals(googleUser.getEmailVerified())) {
            throw new CustomException(AuthErrorCode.EMAIL_NOT_VERIFIED);
        }
        // 이메일은 바뀔 수 있으므로 구글이 준 사용자 ID로 회원을 찾는다.
        User user = findUser(googleUser).orElseGet(() -> register(googleUser));
        boolean restored = user.getDeletedAt() != null;
        if (restored) {
            restore(user);
        }
        refreshProfileImage(user, googleUser.getPicture());
        return new LoginResult(user.getId(), consentService.isConsentRequired(user.getId()), restored);
    }

    private void restore(User user) {
        Instant now = Instant.now();
        if (userRepository.restore(user.getId(), now.minus(User.WITHDRAWAL_RETENTION), now) == 0) {
            throw new CustomException(AuthErrorCode.WITHDRAWN_USER);
        }
    }

    // 구글이 이미지를 항상 보내 주지는 않으므로, 없으면 저장한 주소를 유지한다.
    private void refreshProfileImage(User user, String picture) {
        if (picture != null && !picture.equals(user.getProfileImageUrl())) {
            userRepository.updateProfileImageUrl(user.getId(), picture, Instant.now());
        }
    }

    private User register(OidcUser googleUser) {
        String email = googleUser.getEmail().toLowerCase(Locale.ROOT);
        Optional<User> emailOwner = userRepository.findByEmail(email);
        if (emailOwner.isPresent()) {
            return requireSameUser(emailOwner.get(), googleUser);
        }
        try {
            return userRepository.saveAndFlush(User.createWithGoogle(
                    googleUser.getSubject(), email, nameOf(googleUser, email), googleUser.getPicture()));
        } catch (DataIntegrityViolationException e) {
            // 동시에 가입해 유니크 제약에 걸리면 먼저 만들어진 회원을 찾는다.
            User winner = findUser(googleUser)
                    .or(() -> userRepository.findByEmail(email))
                    .orElseThrow(() -> e);
            return requireSameUser(winner, googleUser);
        }
    }

    // 동시에 들어온 다른 요청이 같은 구글 계정으로 먼저 가입했으면 그 회원으로 로그인한다.
    // 그 외에는 이메일이 겹친 것이고, 가입 방식이 달라도 계정을 자동으로 합치지 않는다.
    private static User requireSameUser(User user, OidcUser googleUser) {
        if (user.getProvider() == AuthProviderType.GOOGLE
                && user.getProviderSubject().equals(googleUser.getSubject())) {
            return user;
        }
        throw new CustomException(user.getProvider() == AuthProviderType.EMAIL
                ? AuthErrorCode.EMAIL_REGISTERED_WITH_PASSWORD
                : AuthErrorCode.EMAIL_ALREADY_EXISTS);
    }

    private Optional<User> findUser(OidcUser googleUser) {
        return userRepository.findByProviderAndProviderSubject(AuthProviderType.GOOGLE, googleUser.getSubject());
    }

    private static String nameOf(OidcUser googleUser, String email) {
        String fullName = googleUser.getFullName();
        String name = fullName == null || fullName.isBlank() ? email.substring(0, email.indexOf('@')) : fullName;
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }

    public record LoginResult(Long userId, boolean consentRequired, boolean restored) {
    }
}
