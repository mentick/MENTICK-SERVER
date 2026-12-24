package com.mentick.common.port;

import java.util.Optional;

public interface AuthProvider {

    // 인가 코드를 사용자 정보로 바꾼다. 코드가 틀렸거나 만료됐으면 비어 있다.
    // redirectUri는 프론트가 인가 코드를 받을 때 쓴 주소와 같아야 한다.
    Optional<ExternalUser> authenticate(String code, String redirectUri);

    record ExternalUser(String subject, String email, String name) {
    }
}
