package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.BookingType;

import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Objects;

/**
 * Validator thuần tính tuổi trẻ em (BR-31), kiểm tra sức chứa phòng (BR-32) và kiểm tra giảm sức chứa loại phòng (BR-103).
 */
public class CapacityValidator {

    private static final int MIN_ADULTS = 1;              // BR-32
    private static final int MIN_CHILDREN = 0;            // BR-32
    private static final int MAX_CHILDREN_UNDER_6 = 2;    // BR-31, BR-32
    private static final int MAX_HOURLY_MAIN_GUESTS = 2;  // BR-32

    @Requirement({"BR-31"})
    public int calculateChildAge(LocalDate birthDate, LocalDate checkInDate) {
        // TODO(OPEN-14): Ngày sinh sau ngày nhận phòng ném ValidationException(INVALID_GUEST_INFO)
        if (birthDate.isAfter(checkInDate)) { // BR-31, OPEN-14: mốc đóng (birthDate <= checkInDate)
            throw new ValidationException(ErrorCode.INVALID_GUEST_INFO, "Ngày sinh không được sau ngày nhận phòng");
        }
        return Period.between(birthDate, checkInDate).getYears();
    }

    @Requirement({"BR-32"})
    public void validateCapacity(BookingType type, int adults, int child6to11, int childUnder6, int roomMaxCap) {
        Objects.requireNonNull(type, "Loại đặt phòng không được null");
        if (adults < MIN_ADULTS) { // BR-32: mốc đóng (adults >= 1)
            throw new ValidationException(ErrorCode.CAPACITY_EXCEEDED, "Số lượng người lớn tối thiểu là 1");
        }

        if (child6to11 < MIN_CHILDREN) { // BR-32: mốc đóng (child6to11 >= 0)
            throw new ValidationException(ErrorCode.CAPACITY_EXCEEDED, "Số trẻ em 6-11 tuổi không được âm");
        }

        if (childUnder6 < MIN_CHILDREN) { // BR-32: mốc đóng (childUnder6 >= 0)
            throw new ValidationException(ErrorCode.CAPACITY_EXCEEDED, "Số trẻ em dưới 6 tuổi không được âm");
        }

        if (childUnder6 > MAX_CHILDREN_UNDER_6) { // BR-32: mốc đóng (childUnder6 <= 2)
            throw new ValidationException(ErrorCode.CAPACITY_EXCEEDED, "Số trẻ em dưới 6 tuổi tối đa là 2");
        }

        int mainGuests = adults + child6to11;
        if (mainGuests > roomMaxCap) { // BR-32: mốc đóng (adults + child6to11 <= roomMaxCap)
            throw new ValidationException(ErrorCode.CAPACITY_EXCEEDED, "Tổng số người lớn và trẻ em 6-11 tuổi vượt quá sức chứa phòng");
        }

        if (type == BookingType.HOURLY && mainGuests > MAX_HOURLY_MAIN_GUESTS) { // BR-32: mốc đóng (HOURLY adults + child6to11 <= 2)
            throw new ValidationException(ErrorCode.CAPACITY_EXCEEDED, "Đơn theo giờ chỉ cho phép tối đa 2 khách (người lớn và trẻ 6-11)");
        }
    }

    @Requirement({"BR-103"})
    public boolean canReduceCapacity(int newMaxCap, List<Integer> activeGuestCounts) {
        for (int guestCount : activeGuestCounts) {
            if (guestCount > newMaxCap) { // BR-103: mốc đóng (guestCount <= newMaxCap)
                return false;
            }
        }
        return true;
    }
}
