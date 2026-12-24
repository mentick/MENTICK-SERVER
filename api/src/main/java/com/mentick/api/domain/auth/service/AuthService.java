package com.mentick.api.domain.auth.service;

import com.mentick.api.domain.auth.dto.ConsentRequest;
import com.mentick.api.domain.auth.dto.EmailAlreadyExistsResponse;
import com.mentick.api.domain.auth.dto.LoginRequest;
import com.mentick.api.domain.auth.dto.LoginResponse;
import com.mentick.api.domain.auth.dto.SignupRequest;
import com.mentick.api.domain.auth.exception.AuthErrorCode;
import com.mentick.api.global.security.JwtProvider;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.storage.user.AuthProviderType;
import com.mentick.storage.user.ConsentType;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserConsent;
import com.mentick.storage.user.UserConsentRepository;
import com.mentick.storage.user.UserRepository;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {

    // 약관을 개정하면 함께 바꾼다.
    private static final String CURRENT_TERMS_VERSION = "2026-12";

    // 이메일 가입은 이메일을 provider_subject에도 저장해서 둘 중 어느 제약에 먼저 걸려도 이메일 중복이다.
    private static final Set<String> EMAIL_UNIQUE_CONSTRAINTS = Set.of("uk_users_email", "uk_users_provider_subject");

    private final UserRepository userRepository;
    private final UserConsentRepository userConsentRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;

    @Transactional
    public LoginResponse signup(SignupRequest request) {
        if (!request.password().equals(request.passwordConfirm())) {
            throw new CustomException(CommonErrorCode.INVALID_REQUEST, "비밀번호가 서로 일치하지 않습니다.");
        }
        Map<ConsentType, String> consents = requireAllConsents(request.consents());

        String email = normalize(request.email());
        userRepository.findByEmail(email).ifPresent(user -> {
            throw emailAlreadyExists(user.getProvider());
        });

        User user = saveUser(email, request.password());
        saveConsents(user, consents);
        return toResponse(user);
    }

    public LoginResponse login(LoginRequest request) {
        // 이메일이 없는 경우와 비밀번호가 틀린 경우를 같은 에러로 응답한다.
        User user = userRepository.findByEmail(normalize(request.email()))
                .filter(found -> found.getProvider() == AuthProviderType.EMAIL && found.getDeletedAt() == null)
                .filter(found -> passwordEncoder.matches(request.password(), found.getPasswordHash()))
                .orElseThrow(() -> new CustomException(AuthErrorCode.INVALID_CREDENTIALS));
        return toResponse(user);
    }

    private User saveUser(String email, String password) {
        // 가입 요청에 이름이 없어서 이메일 앞부분을 이름으로 쓴다.
        String name = email.substring(0, email.indexOf('@'));
        try {
            return userRepository.saveAndFlush(
                    User.createWithEmail(email, passwordEncoder.encode(password), name));
        } catch (DataIntegrityViolationException e) {
            // 같은 이메일로 동시에 가입하면 조회를 둘 다 통과하므로 DB 유니크 제약으로 한 번 더 막는다.
            if (isEmailDuplicated(e)) {
                throw emailAlreadyExists(AuthProviderType.EMAIL);
            }
            throw e;
        }
    }

    private static boolean isEmailDuplicated(DataIntegrityViolationException e) {
        return e.getCause() instanceof ConstraintViolationException cause
                && cause.getConstraintName() != null
                && EMAIL_UNIQUE_CONSTRAINTS.contains(cause.getConstraintName());
    }

    // 어떤 방식으로 가입한 이메일인지 클라이언트가 안내할 수 있게 provider를 함께 응답한다.
    private static CustomException emailAlreadyExists(AuthProviderType provider) {
        AuthErrorCode errorCode = AuthErrorCode.EMAIL_ALREADY_EXISTS;
        return new CustomException(errorCode, errorCode.message(), new EmailAlreadyExistsResponse(provider));
    }

    private void saveConsents(User user, Map<ConsentType, String> consents) {
        Instant agreedAt = Instant.now();
        userConsentRepository.saveAll(consents.entrySet().stream()
                .map(consent -> new UserConsent(user, consent.getKey(), consent.getValue(), agreedAt))
                .toList());
    }

    private static Map<ConsentType, String> requireAllConsents(List<ConsentRequest> requests) {
        Map<ConsentType, String> consents = new EnumMap<>(ConsentType.class);
        if (requests != null) {
            for (ConsentRequest consent : requests) {
                if (consents.putIfAbsent(consent.kind(), consent.version()) != null) {
                    throw new CustomException(CommonErrorCode.INVALID_REQUEST, "중복된 약관 동의 항목이 있습니다.");
                }
            }
        }
        if (consents.size() != ConsentType.values().length) {
            throw new CustomException(AuthErrorCode.CONSENT_REQUIRED);
        }
        if (!consents.values().stream().allMatch(CURRENT_TERMS_VERSION::equals)) {
            throw new CustomException(CommonErrorCode.INVALID_REQUEST, "약관 버전이 현재 버전과 다릅니다.");
        }
        return consents;
    }

    private LoginResponse toResponse(User user) {
        return LoginResponse.of(jwtProvider.createAccessToken(user.getId()), user);
    }

    // 대소문자만 다른 이메일로 계정이 두 개 생기지 않게 한다.
    private static String normalize(String email) {
        return email.toLowerCase(Locale.ROOT);
    }
}
