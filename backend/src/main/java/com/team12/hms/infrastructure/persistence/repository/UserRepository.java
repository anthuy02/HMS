package com.team12.hms.infrastructure.persistence.repository;

import com.team12.hms.infrastructure.persistence.entity.UserEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<UserEntity, UUID> {
    Optional<UserEntity> findByUsername(String username);
    Optional<UserEntity> findByUsernameIgnoreCase(String username);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserEntity u where lower(u.username) = lower(:username)")
    Optional<UserEntity> lockByUsername(String username);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserEntity u where u.userId = :id")
    Optional<UserEntity> lockById(UUID id);

    @Query("""
            select u from UserEntity u where u.active = true and exists (
                select t.tokenValue from AuthTokenEntity t where t.userId = u.userId
                  and t.tokenValue = :token and t.revoked = false
                  and t.expiresAt > :now and t.roleSnapshot = u.role
            )
            """)
    Optional<UserEntity> findActiveByToken(String token, Instant now);

    @Query(value = "select 1 from pg_advisory_xact_lock(1201, 94)", nativeQuery = true)
    int lockAccountAdministration();

    long countByRoleAndActiveTrue(String role);
}
