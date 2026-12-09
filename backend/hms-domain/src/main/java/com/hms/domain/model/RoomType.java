package com.hms.domain.model;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.common.Money;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * BR-101: Loại phòng (OPEN-11: không có trường code, định danh bằng name).
 */
public final class RoomType {
    private final UUID id;
    private final String name;
    private final BigDecimal nightlyRate;
    private final int maxCapacity;

    private RoomType(UUID id, String name, BigDecimal nightlyRate, int maxCapacity) {
        this.id = id;
        this.name = name;
        this.nightlyRate = nightlyRate;
        this.maxCapacity = maxCapacity;
    }

    @Requirement({"BR-101"})
    public static RoomType create(UUID id, String name, BigDecimal nightlyRate, int maxCapacity) {
        validate(name, nightlyRate, maxCapacity);
        return new RoomType(id, name.trim(), nightlyRate, maxCapacity);
    }

    private static void validate(String name, BigDecimal nightlyRate, int maxCapacity) {
        if (name == null || name.trim().isEmpty()) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_TYPE_DATA, "Tên loại phòng không được để trống");
        }
        if (maxCapacity < 1 || maxCapacity > 6) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_TYPE_DATA, "Sức chứa tối đa maxCapacity phải từ 1 đến 6 người");
        }
        if (!Money.isWholeVnd(nightlyRate) || nightlyRate.compareTo(BigDecimal.ONE) < 0 || nightlyRate.compareTo(BigDecimal.valueOf(100000000)) > 0) {
            throw new ValidationException(ErrorCode.INVALID_ROOM_TYPE_DATA, "Giá đêm nightlyRate phải là số nguyên từ 1 đến 100.000.000 đ");
        }
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getNightlyRate() {
        return nightlyRate;
    }

    public int getMaxCapacity() {
        return maxCapacity;
    }
}
