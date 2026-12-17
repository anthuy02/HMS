package com.team12.hms.infrastructure.persistence.adapter;

import com.team12.hms.application.port.out.UserPort;
import com.team12.hms.domain.auth.Role;
import com.team12.hms.domain.auth.User;
import com.team12.hms.infrastructure.persistence.entity.UserEntity;
import com.team12.hms.infrastructure.persistence.repository.UserRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.time.Instant;

@Component
public class UserPersistenceAdapter implements UserPort {

    private final UserRepository userRepository;

    public UserPersistenceAdapter(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public List<User> findAll() {
        return userRepository.findAll().stream().map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public Optional<User> findById(UUID id) {
        return userRepository.findById(id).map(this::toDomain);
    }

    @Override
    public Optional<User> findByUsername(String username) {
        return userRepository.findByUsernameIgnoreCase(username).map(this::toDomain);
    }

    @Override
    public Optional<User> lockByUsername(String username) {
        return userRepository.lockByUsername(username).map(this::toDomain);
    }

    @Override
    public Optional<User> lockById(UUID id) {
        return userRepository.lockById(id).map(this::toDomain);
    }

    @Override
    public Optional<User> findActiveByToken(UUID token, Instant now) {
        return userRepository.findActiveByToken(token.toString(), now).map(this::toDomain);
    }

    @Override
    public void lockAccountAdministration() {
        userRepository.lockAccountAdministration();
    }

    @Override
    public long countActiveAdmins() {
        return userRepository.countByRoleAndActiveTrue(Role.ADMIN.name());
    }

    @Override
    public User save(User user) {
        UserEntity saved = userRepository.save(toEntity(user));
        return toDomain(saved);
    }

    private User toDomain(UserEntity e) {
        if (e == null) return null;
        Role r = Role.valueOf(e.getRole());
        User u = new User(e.getUserId(), e.getUsername(), e.getPasswordHash(), e.getFullName(), r);
        u.setEmail(e.getEmail());
        u.setPhone(e.getPhone());
        u.setActive(e.isActive());
        u.setFailedAttempts(e.getFailedLoginAttempts());
        u.setLockedUntil(e.getLockedUntil());
        return u;
    }

    private UserEntity toEntity(User d) {
        if (d == null) return null;
        UserEntity e = (d.getId() != null)
                ? userRepository.findById(d.getId()).orElseGet(UserEntity::new)
                : new UserEntity();
        if (d.getId() != null) e.setUserId(d.getId());
        e.setUsername(d.getUsername());
        e.setFullName(d.getFullName());
        e.setEmail(d.getEmail());
        e.setPhone(d.getPhone());
        if (d.getPasswordHash() != null) e.setPasswordHash(d.getPasswordHash());
        if (d.getRole() != null) e.setRole(d.getRole().name());
        e.setActive(d.isActive());
        e.setFailedLoginAttempts((short) d.getFailedAttempts());
        e.setLockedUntil(d.getLockedUntil());
        return e;
    }
}
