package com.mentick.storage.user;

import com.mentick.storage.global.BaseTimeEntity;
import com.mentick.storage.global.Tsid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "users")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User extends BaseTimeEntity {

    // 탈퇴한 뒤 이 기간 안에는 복구할 수 있고, 지나면 모든 데이터를 삭제한다.
    public static final Duration WITHDRAWAL_RETENTION = Duration.ofDays(30);

    @Id
    @Tsid
    private Long id;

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

    private String profileImageUrl;

    private Instant deletedAt;

    public void withdraw(Instant now) {
        deletedAt = now;
    }

    public static User createWithEmail(String email, String passwordHash, String name) {
        User user = new User();
        user.provider = AuthProviderType.EMAIL;
        user.providerSubject = email;
        user.email = email;
        user.name = name;
        user.passwordHash = passwordHash;
        return user;
    }

    public static User createWithGoogle(String subject, String email, String name, String profileImageUrl) {
        User user = new User();
        user.provider = AuthProviderType.GOOGLE;
        user.providerSubject = subject;
        user.email = email;
        user.name = name;
        user.profileImageUrl = profileImageUrl;
        return user;
    }
}
