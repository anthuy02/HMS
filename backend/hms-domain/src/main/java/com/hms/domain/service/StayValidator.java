package com.hms.domain.service;

import com.hms.domain.annotation.Requirement;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Validator thuần kiểm tra khoảng thời gian lưu trú cho đơn NIGHTLY và HOURLY (BR-03, BR-04, BR-05, BR-06, BR-07, BR-62).
 */
public class StayValidator {

    private static final int MAX_ADVANCE_BOOKING_DAYS = 365; // BR-62
    private static final long MAX_NIGHTLY_STAY_NIGHTS = 30L; // BR-03

    private static final LocalTime HOURLY_MIN_START_TIME = LocalTime.of(6, 0);  // BR-04
    private static final LocalTime HOURLY_MAX_START_TIME = LocalTime.of(22, 0); // BR-04
    private static final int HOURLY_MIN_HOURS = 1;                              // BR-04
    private static final int HOURLY_MAX_HOURS = 10;                             // BR-04
    private static final int MINUTES_PER_HOUR = 60;                             // BR-04
    private static final int END_OF_DAY_MINUTES = 24 * 60;                      // BR-04: 24:00 = 1440 phút

    @Requirement({"BR-03", "BR-05", "BR-06", "BR-62"})
    public void validateNightly(LocalDate checkIn, LocalDate checkOut, Instant now, ZoneId zone) {
        // BR-06: Đổi thời điểm hiện tại về ngày theo múi giờ nghiệp vụ
        LocalDate today = LocalDate.ofInstant(now, zone);

        if (checkIn.isBefore(today)) { // BR-62: mốc đóng (checkIn >= today)
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Ngày nhận phòng không được nhỏ hơn ngày hiện tại");
        }

        LocalDate maxCheckIn = today.plusDays(MAX_ADVANCE_BOOKING_DAYS);
        if (checkIn.isAfter(maxCheckIn)) { // BR-62: mốc đóng (checkIn <= today + 365)
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Ngày nhận phòng không được vượt quá 365 ngày kể từ hôm nay");
        }

        if (!checkOut.isAfter(checkIn)) { // BR-62, BR-03: mốc mở (checkOut > checkIn, tối thiểu 1 đêm)
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Ngày trả phòng phải sau ngày nhận phòng");
        }

        long nights = ChronoUnit.DAYS.between(checkIn, checkOut);
        if (nights > MAX_NIGHTLY_STAY_NIGHTS) { // BR-03: mốc đóng (nights <= 30)
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Số đêm lưu trú tối đa là 30 đêm");
        }
        // BR-07: NIGHTLY với checkIn là hôm nay được đặt ở mọi giờ trong ngày (kể cả sau 14:00)
    }

    @Requirement({"BR-04", "BR-05", "BR-06", "BR-07"})
    public void validateHourly(LocalDate date, LocalTime startTime, int hours, Instant now, ZoneId zone) {
        if (startTime.isBefore(HOURLY_MIN_START_TIME)) { // BR-04: mốc đóng (startTime >= 06:00)
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Giờ bắt đầu thuê theo giờ phải từ 06:00 đến 22:00");
        }

        if (startTime.isAfter(HOURLY_MAX_START_TIME)) { // BR-04: mốc đóng (startTime <= 22:00)
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Giờ bắt đầu thuê theo giờ phải từ 06:00 đến 22:00");
        }

        if (hours < HOURLY_MIN_HOURS) { // BR-04: mốc đóng (hours >= 1)
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Số giờ thuê tối thiểu là 1 giờ");
        }

        if (hours > HOURLY_MAX_HOURS) { // BR-04: mốc đóng (hours <= 10)
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Số giờ thuê tối đa là 10 giờ");
        }

        int startMinutes = startTime.getHour() * MINUTES_PER_HOUR + startTime.getMinute();
        int endMinutes = startMinutes + hours * MINUTES_PER_HOUR;
        if (endMinutes > END_OF_DAY_MINUTES) { // BR-04: mốc đóng (endTime <= 24:00, không có giây/nano lẻ khi giờ bắt đầu hợp lệ)
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Giờ kết thúc thuê theo giờ không được vượt quá 24:00");
        }

        // BR-06, BR-07: Kiểm tra thời điểm bắt đầu >= now ở cuối cùng
        ZonedDateTime startZdt = ZonedDateTime.of(date, startTime, zone);
        if (startZdt.toInstant().isBefore(now)) { // BR-07: mốc đóng (startInstant >= now)
            throw new ValidationException(ErrorCode.INVALID_STAY_DATES, "Thời điểm bắt đầu thuê theo giờ không được ở trong quá khứ");
        }
    }
}
