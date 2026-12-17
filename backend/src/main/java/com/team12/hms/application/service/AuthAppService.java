package com.team12.hms.application.service;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.service.AdminProtectionPolicy;
import com.team12.hms.application.port.in.AuthUseCase;
import com.team12.hms.application.port.out.AuthTokenPort;
import com.team12.hms.application.port.out.UserPort;
import com.team12.hms.domain.auth.AuthToken;
import com.team12.hms.domain.auth.Role;
import com.team12.hms.domain.auth.User;
import com.team12.hms.domain.common.ClockProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Service
public class AuthAppService implements AuthUseCase {
    private static final Logger AUDIT = LoggerFactory.getLogger("hms.auth.audit");
    private static final String BCRYPT_SHA256 = "{bcrypt-sha256}";

    private final UserPort userPort;
    private final AuthTokenPort authTokenPort;
    private final PasswordEncoder passwordEncoder;
    private final ClockProvider clockProvider;
    private final AdminProtectionPolicy adminProtection = new AdminProtectionPolicy();

    public AuthAppService(UserPort userPort, AuthTokenPort authTokenPort,
                          PasswordEncoder passwordEncoder, ClockProvider clockProvider) {
        this.userPort = userPort;
        this.authTokenPort = authTokenPort;
        this.passwordEncoder = passwordEncoder;
        this.clockProvider = clockProvider;
    }

    @Override
    @Transactional(noRollbackFor = LoginDenied.class)
    public LoginResult login(String username, String password) {
        if (username == null || password == null) {
            throw denied("AUTH_INVALID_CREDENTIALS", "Tài khoản hoặc mật khẩu không chính xác.", null);
        }
        User account = userPort.lockByUsername(username)
                .orElseThrow(() -> denied("AUTH_INVALID_CREDENTIALS", "Tài khoản hoặc mật khẩu không chính xác.", null));
        var user = com.hms.domain.model.User.reconstitute(account.getId(), account.getUsername(), account.getPasswordHash(),
                domainRole(account.getRole()), account.isActive(), account.getFailedAttempts(), account.getLockedUntil(), 0);
        Instant now = clockProvider.now();
        if (!user.isActive()) throw denied("AUTH_ACCOUNT_DISABLED", "Tài khoản đã bị vô hiệu hóa.", account.getId());
        if (user.isLocked(now)) throw denied("AUTH_ACCOUNT_LOCKED", "Tài khoản đang bị tạm khóa.", account.getId());

        boolean matches = matches(password, user.getPasswordHash());
        if (matches) user.resetFailedAttempts();
        else user.recordFailedAttempt(now);
        account.setFailedAttempts(user.getFailedLoginAttempts());
        account.setLockedUntil(user.getLockedUntil());
        userPort.save(account);
        if (!matches) {
            if (user.isLocked(now)) throw denied("AUTH_ACCOUNT_LOCKED", "Tài khoản đang bị tạm khóa.", account.getId());
            throw denied("AUTH_INVALID_CREDENTIALS", "Tài khoản hoặc mật khẩu không chính xác.", account.getId());
        }
        AuthToken token = new AuthToken(account.getId(), now);
        authTokenPort.saveToken(token);
        audit("LOGIN", account.getId(), account.getId());
        return new LoginResult(token.getToken().toString(), account);
    }

    @Override
    @Transactional
    public void logout(String tokenStr) {
        UUID token = UUID.fromString(tokenStr);
        userPort.findActiveByToken(token, clockProvider.now()).ifPresent(user -> {
            authTokenPort.deleteToken(token);
            audit("LOGOUT", user.getId(), user.getId());
        });
    }

    @Override
    public List<User> getAllUsers() {
        return userPort.findAll();
    }

    @Override
    @Transactional
    public User createUser(UUID actorId, String username, String role, String password,
                           String fullName, String email, String phone) {
        lockAdminAction(actorId);
        com.hms.domain.model.User.validateUsername(username);
        if (userPort.findByUsername(username).isPresent()) {
            throw new ValidationException(ErrorCode.INVALID_USER_DATA, "Tên đăng nhập đã tồn tại.");
        }
        User user = new User(UUID.randomUUID(), username, encode(password), fullName, parseRole(role));
        user.setEmail(email);
        user.setPhone(phone);
        User saved = userPort.save(user);
        audit("CREATE_USER", actorId, saved.getId());
        return saved;
    }

    @Override
    @Transactional
    public User toggleActive(UUID actorId, UUID userId) {
        lockAdminAction(actorId);
        User user = lockedUser(userId);
        if (user.isActive()) {
            adminProtection.validateDeactivate(actorId, userId, domainRole(user.getRole()), true, activeAdminCount());
        }
        user.setActive(!user.isActive());
        User saved = userPort.save(user);
        if (!saved.isActive()) authTokenPort.revokeUserTokens(userId);
        audit(saved.isActive() ? "ENABLE_USER" : "DISABLE_USER", actorId, userId);
        return saved;
    }

    @Override
    @Transactional
    public User updateRole(UUID actorId, UUID userId, String requestedRole) {
        lockAdminAction(actorId);
        User user = lockedUser(userId);
        Role role = parseRole(requestedRole);
        if (user.getRole() == role) return user;
        adminProtection.validateRoleChange(actorId, userId, domainRole(user.getRole()), user.isActive(),
                domainRole(role), activeAdminCount());
        user.setRole(role);
        User saved = userPort.save(user);
        authTokenPort.revokeUserTokens(userId);
        audit("CHANGE_ROLE", actorId, userId);
        return saved;
    }

    @Override
    @Transactional
    public void resetPassword(UUID actorId, UUID userId, String password) {
        lockAdminAction(actorId);
        User user = lockedUser(userId);
        user.setPasswordHash(encode(password));
        user.resetFailedLogins();
        userPort.save(user);
        authTokenPort.revokeUserTokens(userId);
        audit("RESET_PASSWORD", actorId, userId);
    }

    private void lockAdminAction(UUID actorId) {
        userPort.lockAccountAdministration();
        if (userPort.findById(actorId).filter(user -> user.isActive() && user.getRole() == Role.ADMIN).isEmpty()) {
            throw new AccessDeniedException("Tài khoản hiện tại không có quyền quản lý tài khoản.");
        }
    }

    private User lockedUser(UUID id) {
        return userPort.lockById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản."));
    }

    private int activeAdminCount() {
        return Math.toIntExact(userPort.countActiveAdmins());
    }

    private static Role parseRole(String role) {
        if (role != null) {
            try {
                return Role.valueOf(role);
            } catch (IllegalArgumentException ignored) {
                // Unsupported roles are rejected by BR-93.
            }
        }
        throw new ValidationException(ErrorCode.INVALID_USER_DATA, "Vai trò không hợp lệ.");
    }

    private static com.hms.domain.model.Role domainRole(Role role) {
        return com.hms.domain.model.Role.valueOf(role.name());
    }

    private String encode(String password) {
        com.hms.domain.model.User.validatePasswordNFC(password);
        return BCRYPT_SHA256 + passwordEncoder.encode(bcryptInput(password));
    }

    private boolean matches(String password, String hash) {
        try {
            com.hms.domain.model.User.validatePasswordNFC(password);
        } catch (ValidationException ex) {
            return false;
        }
        if (hash.startsWith(BCRYPT_SHA256)) {
            return passwordEncoder.matches(bcryptInput(password), hash.substring(BCRYPT_SHA256.length()));
        }
        String normalized = Normalizer.normalize(password, Normalizer.Form.NFC);
        return normalized.getBytes(StandardCharsets.UTF_8).length <= 72 && passwordEncoder.matches(normalized, hash);
    }

    private static String bcryptInput(String password) {
        // Encode all NFC bytes while staying within BCrypt's 72-byte input limit.
        byte[] bytes = Normalizer.normalize(password, Normalizer.Form.NFC).getBytes(StandardCharsets.UTF_8);
        try {
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private LoginDenied denied(String code, String message, UUID id) {
        audit(code, id, id);
        return new LoginDenied(code, message);
    }

    private void audit(String action, UUID actor, UUID target) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                AUDIT.info("action={} actorId={} targetId={}", action, actor, target);
            }
        });
    }

    public static final class LoginDenied extends RuntimeException {
        private final String code;

        public LoginDenied(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() { return code; }
    }
}
