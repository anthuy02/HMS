package com.team12.hms.application.port.out;

import com.team12.hms.domain.auth.User;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;

public interface UserPort {
    List<User> findAll();
    Optional<User> findById(UUID id);
    Optional<User> findByUsername(String username);
    Optional<User> lockByUsername(String username);
    Optional<User> lockById(UUID id);
    Optional<User> findActiveByToken(UUID token, Instant now);
    void lockAccountAdministration();
    long countActiveAdmins();
    User save(User user);
}
