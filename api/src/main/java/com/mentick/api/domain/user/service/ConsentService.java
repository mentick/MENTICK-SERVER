package com.mentick.api.domain.user.service;

import com.mentick.api.domain.auth.exception.AuthErrorCode;
import com.mentick.api.domain.user.dto.SaveConsentsRequest;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.storage.user.ConsentType;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserConsent;
import com.mentick.storage.user.UserConsentRepository;
import com.mentick.storage.user.UserRepository;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ConsentService {

    // 약관을 개정하면 함께 바꾼다. 바꾸면 기존 회원도 다시 동의해야 다른 API를 쓸 수 있다.
    public static final String CURRENT_TERMS_VERSION = "2026-12";

    private static final List<ConsentType> REQUIRED_TYPES = List.of(ConsentType.values());

    private final UserRepository userRepository;
    private final UserConsentRepository userConsentRepository;

    public boolean isConsentRequired(Long userId) {
        return !agreedTypes(userId).containsAll(REQUIRED_TYPES);
    }

    // API 요청마다 호출되므로 쿼리 한 번으로 확인한다.
    public UserAccess checkAccess(Long userId) {
        List<ConsentType> agreedTypes = userRepository.findAgreedTypesOfActiveUser(userId, CURRENT_TERMS_VERSION);
        if (agreedTypes.isEmpty()) {
            return UserAccess.INACTIVE;
        }
        return agreedTypes.containsAll(REQUIRED_TYPES) ? UserAccess.ALLOWED : UserAccess.CONSENT_REQUIRED;
    }

    @Transactional
    public void save(Long userId, SaveConsentsRequest request) {
        if (request.consents() == null || !request.consents().containsAll(REQUIRED_TYPES)) {
            throw new CustomException(AuthErrorCode.CONSENT_REQUIRED);
        }
        if (!CURRENT_TERMS_VERSION.equals(request.termsVersion())) {
            throw new CustomException(CommonErrorCode.INVALID_REQUEST, "약관 버전이 현재 버전과 다릅니다.");
        }
        // 동시에 요청해도 앞 요청이 저장한 동의를 보고 중복 없이 저장하도록 회원을 잠근다.
        User user = userRepository.findByIdForUpdate(userId)
                .filter(found -> found.getDeletedAt() == null)
                .orElseThrow(() -> new CustomException(CommonErrorCode.UNAUTHORIZED));

        // 다시 보내도 처음 동의한 기록을 유지하고, 없는 항목만 저장한다.
        Set<ConsentType> agreedTypes = agreedTypes(userId);
        Instant agreedAt = Instant.now();
        userConsentRepository.saveAll(Arrays.stream(ConsentType.values())
                .filter(type -> !agreedTypes.contains(type))
                .map(type -> new UserConsent(user, type, CURRENT_TERMS_VERSION, agreedAt))
                .toList());
    }

    private Set<ConsentType> agreedTypes(Long userId) {
        return userConsentRepository.findAgreedTypes(userId, CURRENT_TERMS_VERSION);
    }

    public enum UserAccess {
        ALLOWED,
        CONSENT_REQUIRED,
        INACTIVE
    }
}
