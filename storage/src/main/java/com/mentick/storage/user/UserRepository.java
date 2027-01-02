package com.mentick.storage.user;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    Optional<User> findByProviderAndProviderSubject(AuthProviderType provider, String providerSubject);

    // 회원이 없거나 탈퇴했으면 빈 목록이고, 동의한 항목이 없으면 null 하나만 들어 있다.
    @Query("""
            select c.type from User u
            left join UserConsent c on c.user = u and c.termsVersion = :termsVersion
            where u.id = :id and u.deletedAt is null""")
    List<ConsentType> findAgreedTypesOfActiveUser(Long id, String termsVersion);

    // 트랜잭션이 끝날 때까지 회원 행을 잠가, 같은 회원의 동시 요청을 차례로 처리한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(Long id);

    // 엔티티를 저장하면 그사이 바뀐 탈퇴 여부까지 예전 값으로 덮어쓸 수 있어 이미지 주소만 수정한다.
    @Transactional
    @Modifying
    @Query("update User u set u.profileImageUrl = :profileImageUrl, u.updatedAt = :updatedAt where u.id = :id")
    void updateProfileImageUrl(Long id, String profileImageUrl, Instant updatedAt);

    // 동시에 로그인해 이미 복구된 경우도 성공으로 본다.
    @Transactional
    @Modifying
    @Query("""
            update User u set u.deletedAt = null, u.updatedAt = :updatedAt
            where u.id = :id and (u.deletedAt is null or u.deletedAt > :expiredBefore)""")
    int restore(Long id, Instant expiredBefore, Instant updatedAt);

    @Query("select u.id from User u where u.deletedAt <= :expiredBefore")
    List<Long> findExpiredIds(Instant expiredBefore);
}
