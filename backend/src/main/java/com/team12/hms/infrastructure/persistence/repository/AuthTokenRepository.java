package com.team12.hms.infrastructure.persistence.repository;

import com.team12.hms.infrastructure.persistence.entity.AuthTokenEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.util.UUID;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface AuthTokenRepository extends JpaRepository<AuthTokenEntity, String> {
    /** BR-72, BR-73: token còn hạn và chưa bị thu hồi. */
    Optional<AuthTokenEntity> findByTokenValueAndRevokedFalseAndExpiresAtAfter(String tokenValue, Instant now);

    @Modifying
    @Query("update AuthTokenEntity t set t.revoked = true where t.tokenValue = :token and t.revoked = false")
    int revoke(String token);

    @Modifying
    @Query("update AuthTokenEntity t set t.revoked = true where t.userId = :userId and t.revoked = false")
    int revokeAllByUserId(UUID userId);
}
