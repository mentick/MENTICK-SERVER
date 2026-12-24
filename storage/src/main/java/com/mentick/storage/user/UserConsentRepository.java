package com.mentick.storage.user;

import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserConsentRepository extends JpaRepository<UserConsent, Long> {

    @Query("select c.type from UserConsent c where c.user.id = :userId and c.termsVersion = :termsVersion")
    Set<ConsentType> findAgreedTypes(Long userId, String termsVersion);
}
