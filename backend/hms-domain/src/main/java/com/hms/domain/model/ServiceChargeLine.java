package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.Money;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/**
 * BR-34, BR-35, BR-36: Dòng chi phí dịch vụ phát sinh (Minibar, Giặt ủi, Hư hao).
 */
public final class ServiceChargeLine {
    private final UUID id;
    private final UUID reservationId;
    private final UUID createdByUserId;
    private final ChargeLineType serviceType;
    private final String itemCode;
    private final int quantity;
    private final BigDecimal unitPriceSnapshot;
    private final String damageNote;

    private ServiceChargeLine(UUID id, UUID reservationId, UUID createdByUserId, ChargeLineType serviceType, String itemCode, int quantity, BigDecimal unitPriceSnapshot, String damageNote) {
        this.id = id;
        this.reservationId = reservationId;
        this.createdByUserId = createdByUserId;
        this.serviceType = serviceType;
        this.itemCode = itemCode;
        this.quantity = quantity;
        this.unitPriceSnapshot = unitPriceSnapshot;
        this.damageNote = damageNote;
    }

    @Requirement({"BR-34", "BR-35", "BR-36"})
    public static ServiceChargeLine create(UUID id, UUID reservationId, UUID createdByUserId, ChargeLineType serviceType, String itemCode, int quantity, BigDecimal unitPriceSnapshot, String damageNote) {
        validate(serviceType, itemCode, quantity, unitPriceSnapshot, damageNote);
        String trimmedNote = (damageNote != null) ? damageNote.trim() : null;
        String trimmedItemCode = (itemCode != null) ? itemCode.trim() : null;
        return new ServiceChargeLine(id, reservationId, createdByUserId, serviceType, trimmedItemCode, quantity, unitPriceSnapshot, trimmedNote);
    }

    private static void validate(ChargeLineType serviceType, String itemCode, int quantity, BigDecimal unitPriceSnapshot, String damageNote) {
        Objects.requireNonNull(serviceType, "Loại chi phí dịch vụ không được null");
        if (serviceType == ChargeLineType.MINIBAR || serviceType == ChargeLineType.LAUNDRY) {
            // BR-34, BR-35: Minibar & Giặt ủi
            if (itemCode == null || itemCode.trim().isEmpty()) {
                throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, "Mã dịch vụ không được để trống");
            }
            if (quantity < 1 || quantity > 99) {
                throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, "Số lượng dịch vụ phải từ 1 đến 99 mỗi dòng");
            }
            if (!Money.isWholeVnd(unitPriceSnapshot) || unitPriceSnapshot.compareTo(BigDecimal.ZERO) <= 0) {
                throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, "Đơn giá dịch vụ phải là số nguyên VNĐ > 0");
            }
        } else {
            // DAMAGE (ChargeLineType chỉ có MINIBAR, LAUNDRY, DAMAGE) - BR-36: Hư hao
            if (quantity != 1) {
                throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, "Số lượng dòng hư hao phải bằng 1");
            }
            if (!Money.isWholeVnd(unitPriceSnapshot) || unitPriceSnapshot.compareTo(BigDecimal.ONE) < 0 || unitPriceSnapshot.compareTo(BigDecimal.valueOf(50000000)) > 0) {
                throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, "Số tiền hư hao phải là số nguyên từ 1 đến 50.000.000 đ");
            }
            if (damageNote == null || damageNote.trim().isEmpty() || damageNote.trim().length() > 200) {
                throw new ValidationException(ErrorCode.INVALID_SERVICE_CHARGE, "Ghi chú hư hao bắt buộc từ 1 đến 200 ký tự sau khi cắt khoảng trắng");
            }
        }
    }

    public BigDecimal getLineTotal() {
        return unitPriceSnapshot.multiply(BigDecimal.valueOf(quantity));
    }

    public UUID getId() {
        return id;
    }

    public UUID getReservationId() {
        return reservationId;
    }

    public UUID getCreatedByUserId() {
        return createdByUserId;
    }

    public ChargeLineType getServiceType() {
        return serviceType;
    }

    public String getItemCode() {
        return itemCode;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPriceSnapshot() {
        return unitPriceSnapshot;
    }

    public String getDamageNote() {
        return damageNote;
    }
}
