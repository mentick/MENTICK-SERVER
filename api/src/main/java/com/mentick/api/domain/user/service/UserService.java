package com.mentick.api.domain.user.service;

import com.mentick.api.domain.user.dto.MyInfoResponse;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.core.usage.UsageService;
import com.mentick.storage.user.User;
import com.mentick.storage.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository userRepository;
    private final UsageService usageService;

    public MyInfoResponse getMyInfo(Long userId) {
        User user = userRepository.findById(userId)
                .filter(found -> found.getDeletedAt() == null)
                .orElseThrow(() -> new CustomException(CommonErrorCode.UNAUTHORIZED));
        return MyInfoResponse.of(user, usageService.getBalance(userId));
    }
}
