package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.Role;

import java.util.Objects;
import java.util.UUID;

/**
 * Pure Domain Service bảo vệ tài khoản Admin theo BR-94.
 */
public class AdminProtectionPolicy {

    private static final int MIN_ACTIVE_ADMINS = 1; // BR-94

    @Requirement({"BR-94"})
    public void validateDeactivate(UUID actorId, UUID targetId, Role targetCurrentRole, boolean targetActive, int activeAdminCount) {
        Objects.requireNonNull(actorId, "Mã người thao tác không được null");
        Objects.requireNonNull(targetId, "Mã tài khoản đích không được null");
        Objects.requireNonNull(targetCurrentRole, "Vai trò hiện tại của tài khoản đích không được null");

        // TODO(OPEN-25), TODO(OPEN-26): Chỉ áp dụng luật bảo vệ khi đích là tài khoản ADMIN
        if (targetCurrentRole != Role.ADMIN) {
            return;
        }
        if (actorId.equals(targetId)) {
            throw new ConflictException(ErrorCode.ADMIN_PROTECTION_VIOLATION, "Admin không được tự vô hiệu hóa tài khoản của mình");
        }
        if (targetActive && activeAdminCount <= MIN_ACTIVE_ADMINS) { // BR-94: mốc đóng (phải còn >= 1 Admin hoạt động)
            throw new ConflictException(ErrorCode.ADMIN_PROTECTION_VIOLATION, "Hệ thống phải luôn còn ít nhất một Admin đang hoạt động");
        }
    }

    @Requirement({"BR-94"})
    public void validateRoleChange(UUID actorId, UUID targetId, Role targetCurrentRole, boolean targetActive, Role newRole, int activeAdminCount) {
        Objects.requireNonNull(actorId, "Mã người thao tác không được null");
        Objects.requireNonNull(targetId, "Mã tài khoản đích không được null");
        Objects.requireNonNull(targetCurrentRole, "Vai trò hiện tại của tài khoản đích không được null");
        Objects.requireNonNull(newRole, "Vai trò mới không được null");

        // TODO(OPEN-25), TODO(OPEN-26): Không phải Admin hoặc giữ nguyên ADMIN -> không phải hạ vai trò
        if (targetCurrentRole != Role.ADMIN || newRole == Role.ADMIN) {
            return;
        }
        if (actorId.equals(targetId)) {
            throw new ConflictException(ErrorCode.ADMIN_PROTECTION_VIOLATION, "Admin không được tự hạ vai trò của mình");
        }
        if (targetActive && activeAdminCount <= MIN_ACTIVE_ADMINS) { // BR-94: mốc đóng (phải còn >= 1 Admin hoạt động)
            throw new ConflictException(ErrorCode.ADMIN_PROTECTION_VIOLATION, "Hệ thống phải luôn còn ít nhất một Admin đang hoạt động");
        }
    }
}
