package com.team12.hms.infrastructure.persistence.repository;

import com.team12.hms.infrastructure.persistence.entity.AuthTokenEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface AuthTokenRepository extends JpaRepository<AuthTokenEntity, String> {
    /** BR-72, BR-73: token còn hạn và chưa bị thu hồi. */
    Optional<AuthTokenEntity> findByTokenValueAndRevokedFalseAndExpiresAtAfter(String tokenValue, Instant now);
}
