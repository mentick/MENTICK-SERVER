package com.mentick.common.port;

public interface AuthProvider {

    ExternalUser verify(String externalToken);

    record ExternalUser(String provider, String subject, String email, String name) {
    }
}
