package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.Money;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;

import java.math.BigDecimal;

/**
 * BR-110: Danh mục dịch vụ (Minibar, Giặt ủi).
 */
public final class ServiceCatalogItem {
    private final String code;
    private final String name;
    private final ServiceCategory category;
    private final BigDecimal unitPrice;
    private final boolean active;

    private ServiceCatalogItem(String code, String name, ServiceCategory category, BigDecimal unitPrice, boolean active) {
        this.code = code;
        this.name = name;
        this.category = category;
        this.unitPrice = unitPrice;
        this.active = active;
    }

    @Requirement({"BR-110"})
    public static ServiceCatalogItem create(String code, String name, ServiceCategory category, BigDecimal unitPrice, boolean active) {
        validate(code, name, category, unitPrice);
        return new ServiceCatalogItem(code, name.trim(), category, unitPrice, active);
    }

    private static void validate(String code, String name, ServiceCategory category, BigDecimal unitPrice) {
        if (code == null || code.length() < 2 || code.length() > 10 || !isAlphaNumeric(code)) {
            throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, "Mã dịch vụ phải từ 2 đến 10 ký tự chữ và số");
        }
        if (name == null || name.trim().isEmpty() || name.trim().length() > 100) {
            throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, "Tên dịch vụ phải từ 1 đến 100 ký tự");
        }
        if (category == null) { // BR-110, TODO(OPEN-36): loại phải là MINIBAR hoặc LAUNDRY
            throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, "Loại dịch vụ phải là MINIBAR hoặc LAUNDRY");
        }
        if (!Money.isWholeVnd(unitPrice) || unitPrice.compareTo(BigDecimal.ONE) < 0 || unitPrice.compareTo(BigDecimal.valueOf(5000000)) > 0) {
            throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, "Đơn giá dịch vụ phải là số nguyên từ 1 đến 5.000.000 đ");
        }
    }

    private static boolean isAlphaNumeric(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'))) {
                return false;
            }
        }
        return true;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public ServiceCategory getCategory() {
        return category;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public boolean isActive() {
        return active;
    }
}
