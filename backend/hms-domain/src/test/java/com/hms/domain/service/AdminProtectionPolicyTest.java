package com.hms.domain.service;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.model.Role;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AdminProtectionPolicyTest {

    private final AdminProtectionPolicy policy = new AdminProtectionPolicy();

    @Test
    @DisplayName("BR-94 (P5-P04): validateDeactivate đủ 5 ca D1..D5")
    void validateDeactivate_allCasesD1ToD5() {
        UUID admin1 = UUID.randomUUID();
        UUID admin2 = UUID.randomUUID();

        // D1: actor == target, ADMIN, active, count = 2 -> 409
        ConflictException exD1 = assertThrows(ConflictException.class,
            () -> policy.validateDeactivate(admin1, admin1, Role.ADMIN, true, 2));
        assertEquals(ErrorCode.ADMIN_PROTECTION_VIOLATION, exD1.getErrorCode());
        assertEquals(409, exD1.getErrorCode().getHttpStatus());

        // D2: actor != target, ADMIN, active, count = 1 -> 409
        ConflictException exD2 = assertThrows(ConflictException.class,
            () -> policy.validateDeactivate(admin1, admin2, Role.ADMIN, true, 1));
        assertEquals(ErrorCode.ADMIN_PROTECTION_VIOLATION, exD2.getErrorCode());
        assertEquals(409, exD2.getErrorCode().getHttpStatus());

        // D3: actor != target, ADMIN, active, count = 2 -> thành công
        assertDoesNotThrow(() -> policy.validateDeactivate(admin1, admin2, Role.ADMIN, true, 2));

        // D4: actor != target, ADMIN, inactive, count = 1 -> thành công
        assertDoesNotThrow(() -> policy.validateDeactivate(admin1, admin2, Role.ADMIN, false, 1));

        // D5: actor != target, RECEPTIONIST, active, count = 1 -> thành công
        assertDoesNotThrow(() -> policy.validateDeactivate(admin1, admin2, Role.RECEPTIONIST, true, 1));
    }

    @Test
    @DisplayName("BR-94 (P5-P04): validateRoleChange đủ 7 ca R1..R7")
    void validateRoleChange_allCasesR1ToR7() {
        UUID admin1 = UUID.randomUUID();
        UUID admin2 = UUID.randomUUID();

        // R1: actor == target, ADMIN -> MANAGER, active, count = 2 -> 409
        ConflictException exR1 = assertThrows(ConflictException.class,
            () -> policy.validateRoleChange(admin1, admin1, Role.ADMIN, true, Role.MANAGER, 2));
        assertEquals(ErrorCode.ADMIN_PROTECTION_VIOLATION, exR1.getErrorCode());
        assertEquals(409, exR1.getErrorCode().getHttpStatus());

        // R2: actor != target, ADMIN -> MANAGER, active, count = 1 -> 409
        ConflictException exR2 = assertThrows(ConflictException.class,
            () -> policy.validateRoleChange(admin1, admin2, Role.ADMIN, true, Role.MANAGER, 1));
        assertEquals(ErrorCode.ADMIN_PROTECTION_VIOLATION, exR2.getErrorCode());
        assertEquals(409, exR2.getErrorCode().getHttpStatus());

        // R3: actor != target, ADMIN -> MANAGER, active, count = 2 -> thành công
        assertDoesNotThrow(() -> policy.validateRoleChange(admin1, admin2, Role.ADMIN, true, Role.MANAGER, 2));

        // R4: actor != target, ADMIN -> MANAGER, inactive, count = 1 -> thành công
        assertDoesNotThrow(() -> policy.validateRoleChange(admin1, admin2, Role.ADMIN, false, Role.MANAGER, 1));

        // R5: actor == target, ADMIN -> ADMIN, active, count = 1 -> thành công
        assertDoesNotThrow(() -> policy.validateRoleChange(admin1, admin1, Role.ADMIN, true, Role.ADMIN, 1));

        // R6: actor != target, MANAGER -> ADMIN, active, count = 1 (nâng vai trò) -> thành công
        assertDoesNotThrow(() -> policy.validateRoleChange(admin1, admin2, Role.MANAGER, true, Role.ADMIN, 1));

        // R7: actor != target, RECEPTIONIST -> HOUSEKEEPER, active, count = 1 -> thành công
        assertDoesNotThrow(() -> policy.validateRoleChange(admin1, admin2, Role.RECEPTIONIST, true, Role.HOUSEKEEPER, 1));
    }
}
