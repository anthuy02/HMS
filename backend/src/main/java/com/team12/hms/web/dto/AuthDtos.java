package com.team12.hms.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public class AuthDtos {
    public record LoginRequest(String username, String email, String password) {}

    public record UserDto(
            UUID id,
            String username,
            String fullName,
            String email,
            String phone,
            String role,
            boolean active
    ) {}

    public record LoginResponse(
            String token,
            UserDto user
    ) {}

    public record ResetPasswordRequest(String password) {}

    public record CreateUserRequest(
            String username,
            @Size(max = 100) String fullName,
            String role,
            @Email @Size(max = 254) String email,
            @Size(max = 30) String phone,
            String password
    ) {
        public CreateUserRequest {
            fullName = optionalText(fullName);
            email = optionalText(email);
            phone = optionalText(phone);
        }

        private static String optionalText(String value) {
            return value == null || value.isBlank() ? null : value.strip();
        }
    }

    public record UpdateUserRequest(
            String role,
            String fullName,
            String phone,
            String email
    ) {}
}
