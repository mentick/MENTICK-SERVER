package com.mentick.storage.user;

import com.mentick.storage.global.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "users")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AuthProviderType provider;

    // EMAIL이면 이메일, 외부 로그인이면 제공자가 준 사용자 식별자
    @Column(nullable = false)
    private String providerSubject;

    @Column(length = 100)
    private String passwordHash;

    @Column(nullable = false)
    private String email;

    @Column(length = 100)
    private String name;

    private Instant deletedAt;

    public static User createWithEmail(String email, String passwordHash, String name) {
        User user = new User();
        user.provider = AuthProviderType.EMAIL;
        user.providerSubject = email;
        user.email = email;
        user.name = name;
        user.passwordHash = passwordHash;
        return user;
    }
}
