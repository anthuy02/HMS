package com.team12.hms.infrastructure.persistence.adapter;

import com.team12.hms.application.port.out.AuthTokenPort;
import com.team12.hms.domain.auth.AuthToken;
import com.team12.hms.infrastructure.persistence.entity.AuthTokenEntity;
import com.team12.hms.infrastructure.persistence.entity.UserEntity;
import com.team12.hms.infrastructure.persistence.repository.AuthTokenRepository;
import com.team12.hms.infrastructure.persistence.repository.UserRepository;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Component
public class AuthTokenPersistenceAdapter implements AuthTokenPort {

    /** BR-72: phiên 30 phút; CSDL bắt buộc expires_at = issued_at + 30 phút (ck_token_ttl). */
    private static final Duration TOKEN_TTL = Duration.ofMinutes(30);

    private final AuthTokenRepository authTokenRepository;
    private final UserRepository userRepository;

    public AuthTokenPersistenceAdapter(AuthTokenRepository authTokenRepository, UserRepository userRepository) {
        this.authTokenRepository = authTokenRepository;
        this.userRepository = userRepository;
    }

    @Override
    public void saveToken(AuthToken token) {
        UserEntity user = userRepository.findById(token.getUserId())
                .orElseThrow(() -> new IllegalStateException("user not found: " + token.getUserId()));
        // Domain cũ chỉ lộ expiresAt; issued_at suy ngược để khớp ck_token_ttl.
        Instant expiresAt = token.getExpiresAt();
        AuthTokenEntity entity = new AuthTokenEntity(
                token.getToken().toString(),
                token.getUserId(),
                user.getRole(),
                expiresAt.minus(TOKEN_TTL),
                expiresAt);
        authTokenRepository.save(entity);
    }

    @Override
    public Optional<AuthToken> findValidToken(UUID token, Instant now) {
        return authTokenRepository.findByTokenValueAndRevokedFalseAndExpiresAtAfter(token.toString(), now)
                .map(e -> new AuthToken(e.getUserId(), e.getIssuedAt()));
    }

    /** BR-73: đăng xuất là thu hồi (revoked = TRUE), giữ dòng để truy vết. */
    @Override
    public void deleteToken(UUID token) {
        authTokenRepository.findById(token.toString()).ifPresent(e -> {
            e.setRevoked(true);
            authTokenRepository.save(e);
        });
    }
}
