package com.team12.hms.application.port.in;

import com.team12.hms.domain.auth.User;

import java.util.List;
import java.util.UUID;

public interface AuthUseCase {
    record LoginResult(String token, User user) {}

    LoginResult login(String username, String password);
    void logout(String tokenStr);
    List<User> getAllUsers();
    User createUser(UUID actorId, String username, String role, String password,
                    String fullName, String email, String phone);
    User toggleActive(UUID actorId, UUID userId);
    User updateRole(UUID actorId, UUID userId, String role);
    void resetPassword(UUID actorId, UUID userId, String password);
}
