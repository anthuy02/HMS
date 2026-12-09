package com.hms.domain.port;

import com.hms.domain.model.Holiday;

import java.util.List;

/**
 * Port truy vấn danh sách ngày lễ dương lịch cấu hình trong hệ thống (Hình 2b, BR-33, BR-55).
 */
public interface HolidayRepository {
    List<Holiday> findAll();
}
