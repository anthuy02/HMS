package com.team12.hms.application.service;

import com.hms.domain.exception.ConflictException;
import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.exception.ErrorCode;
import com.hms.domain.exception.ValidationException;
import com.hms.domain.model.Holiday;
import com.team12.hms.application.port.in.HolidayUseCase;
import com.team12.hms.application.port.out.HolidayPort;
import jakarta.persistence.EntityExistsException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.SQLException;
import java.time.MonthDay;
import java.util.List;
import java.util.regex.Pattern;

@Service
public class HolidayAppService implements HolidayUseCase {

    private static final Pattern MONTH_DAY_SYNTAX = Pattern.compile("^\\d{2}-\\d{2}$");
    private static final int MAX_NAME_LENGTH = 100;

    private final HolidayPort holidayPort;

    public HolidayAppService(HolidayPort holidayPort) {
        this.holidayPort = holidayPort;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Holiday> listHolidays() {
        return holidayPort.findAllOrdered();
    }

    @Override
    @Transactional
    public Holiday createHoliday(String monthDay, String name) {
        int[] md = parseMonthDaySyntax(monthDay);
        String trimmedName = validateAndTrimName(name);
        Holiday holiday = Holiday.of(md[0], md[1], trimmedName);
        String formatted = formatMonthDay(holiday.getMonthDay());

        if (holidayPort.existsByMonthDay(formatted)) {
            throw new ConflictException(ErrorCode.DUPLICATE_ENTITY, "Ngày lễ đã tồn tại: " + formatted);
        }

        try {
            return holidayPort.create(holiday);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKey(ex)) {
                throw new ConflictException(ErrorCode.DUPLICATE_ENTITY, "Ngày lễ đã tồn tại: " + formatted);
            }
            throw ex;
        }
    }

    @Override
    @Transactional
    public Holiday updateHoliday(String currentMonthDay, String newMonthDay, String name) {
        parseMonthDaySyntax(currentMonthDay);
        int[] newMd = parseMonthDaySyntax(newMonthDay);

        if (!holidayPort.existsByMonthDay(currentMonthDay)) {
            throw new EntityNotFoundException("Không tìm thấy ngày lễ: " + currentMonthDay);
        }

        String trimmedName = validateAndTrimName(name);
        Holiday updated = Holiday.of(newMd[0], newMd[1], trimmedName);
        String formattedNew = formatMonthDay(updated.getMonthDay());

        if (!currentMonthDay.equals(formattedNew) && holidayPort.existsByMonthDay(formattedNew)) {
            throw new ConflictException(ErrorCode.DUPLICATE_ENTITY, "Ngày lễ đã tồn tại: " + formattedNew);
        }

        try {
            return holidayPort.update(currentMonthDay, updated);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKey(ex)) {
                throw new ConflictException(ErrorCode.DUPLICATE_ENTITY, "Ngày lễ đã tồn tại: " + formattedNew);
            }
            throw ex;
        }
    }

    @Override
    @Transactional
    public void deleteHoliday(String monthDay) {
        parseMonthDaySyntax(monthDay);
        boolean deleted = holidayPort.deleteByMonthDay(monthDay);
        if (!deleted) {
            throw new EntityNotFoundException("Không tìm thấy ngày lễ: " + monthDay);
        }
    }

    private static int[] parseMonthDaySyntax(String monthDay) {
        if (monthDay == null || !MONTH_DAY_SYNTAX.matcher(monthDay).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Định dạng ngày lễ phải là MM-dd (ví dụ: 04-30).");
        }
        int month = Integer.parseInt(monthDay.substring(0, 2));
        int day = Integer.parseInt(monthDay.substring(3, 5));
        return new int[]{month, day};
    }

    private static String validateAndTrimName(String name) {
        if (name == null) {
            throw new ValidationException(ErrorCode.INVALID_HOLIDAY_DATE, "Tên ngày lễ không được để trống");
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_NAME_LENGTH) {
            throw new ValidationException(ErrorCode.INVALID_HOLIDAY_DATE,
                    "Tên ngày lễ phải từ 1 đến 100 ký tự");
        }
        return trimmed;
    }

    public static String formatMonthDay(MonthDay md) {
        return String.format("%02d-%02d", md.getMonthValue(), md.getDayOfMonth());
    }

    private static boolean isDuplicateKey(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof EntityExistsException) {
                return true;
            }
            if (current instanceof ConstraintViolationException cve && "23505".equals(cve.getSQLState())) {
                return true;
            }
            if (current instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
