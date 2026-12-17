package com.team12.hms.web.controller;

import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import com.team12.hms.application.port.in.AuthUseCase;
import com.team12.hms.domain.auth.User;
import com.team12.hms.web.dto.AuthDtos;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthUseCase authUseCase;

    public AuthController(AuthUseCase authUseCase) {
        this.authUseCase = authUseCase;
    }

    @PostMapping("/login")
    public ResponseEntity<AuthDtos.LoginResponse> login(@RequestBody AuthDtos.LoginRequest req) {
        String username = req.username() != null ? req.username() : req.email();
        var result = authUseCase.login(username, req.password());
        return ResponseEntity.ok(new AuthDtos.LoginResponse(result.token(), toDto(result.user())));
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(@RequestHeader(value = "Authorization", required = false) String authHeader) {
        authUseCase.logout(authHeader.substring(7).trim());
        return ResponseEntity.ok(Map.of("message", "Đăng xuất thành công."));
    }

    @GetMapping("/me")
    public AuthDtos.UserDto me(@AuthenticationPrincipal User user) {
        return toDto(user);
    }

    @GetMapping("/users")
    public ResponseEntity<List<AuthDtos.UserDto>> getUsers() {
        List<AuthDtos.UserDto> dtoList = authUseCase.getAllUsers().stream()
                .map(this::toDto)
                .collect(Collectors.toList());
        return ResponseEntity.ok(dtoList);
    }

    @PostMapping("/users")
    public ResponseEntity<AuthDtos.UserDto> createUser(@AuthenticationPrincipal User actor,
                                                       @Valid @RequestBody AuthDtos.CreateUserRequest req,
                                                       BindingResult validation) {
        if (validation.hasErrors()) {
            String fields = validation.getFieldErrors().stream()
                    .map(error -> switch (error.getField()) {
                        case "fullName" -> "Họ tên";
                        case "email" -> "Email";
                        case "phone" -> "Số điện thoại";
                        default -> error.getField();
                    })
                    .distinct()
                    .collect(Collectors.joining(", "));
            throw new ValidationException(ErrorCode.INVALID_USER_DATA, fields + " không hợp lệ.");
        }
        User user = authUseCase.createUser(actor.getId(), req.username(), req.role(), req.password(),
                req.fullName(), req.email(), req.phone());
        return ResponseEntity.status(201).body(toDto(user));
    }

    @PatchMapping("/users/{id}/toggle-active")
    public ResponseEntity<AuthDtos.UserDto> toggleActive(@AuthenticationPrincipal User actor, @PathVariable UUID id) {
        User user = authUseCase.toggleActive(actor.getId(), id);
        return ResponseEntity.ok(toDto(user));
    }

    @PutMapping("/users/{id}")
    public ResponseEntity<AuthDtos.UserDto> updateUser(@AuthenticationPrincipal User actor,
                                                       @PathVariable UUID id, @RequestBody AuthDtos.UpdateUserRequest req) {
        User user = authUseCase.updateRole(actor.getId(), id, req.role());
        return ResponseEntity.ok(toDto(user));
    }

    @PutMapping("/users/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@AuthenticationPrincipal User actor, @PathVariable UUID id,
                              @RequestBody AuthDtos.ResetPasswordRequest req) {
        authUseCase.resetPassword(actor.getId(), id, req.password());
    }

    private AuthDtos.UserDto toDto(User u) {
        return new AuthDtos.UserDto(
                u.getId(),
                u.getUsername(),
                u.getDisplayName(),
                u.getEmail(),
                u.getPhone(),
                u.getRole() != null ? u.getRole().name() : "RECEPTIONIST",
                u.isActive()
        );
    }
}
