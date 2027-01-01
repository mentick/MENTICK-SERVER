package com.mentick.storage.usage;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UsagePeriodRepository extends JpaRepository<UsagePeriod, Long> {

    Optional<UsagePeriod> findByUserIdAndStartedAt(Long userId, Instant startedAt);

    // 엔티티로 읽으면 이어서 차감할 때 잠그기 전 값을 쓸 수 있어 값만 조회한다.
    @Query("""
            select new com.mentick.storage.usage.UsageAmount(p.limitMs, p.usedMs)
            from UsagePeriod p where p.user.id = :userId and p.startedAt = :startedAt""")
    Optional<UsageAmount> findAmount(Long userId, Instant startedAt);
}
