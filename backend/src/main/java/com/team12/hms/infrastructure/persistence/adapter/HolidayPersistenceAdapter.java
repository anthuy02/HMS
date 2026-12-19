package com.team12.hms.infrastructure.persistence.adapter;

import com.hms.domain.exception.EntityNotFoundException;
import com.hms.domain.model.Holiday;
import com.team12.hms.application.port.out.HolidayPort;
import com.team12.hms.application.service.HolidayAppService;
import com.team12.hms.infrastructure.persistence.entity.HolidayEntity;
import com.team12.hms.infrastructure.persistence.repository.HolidayRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class HolidayPersistenceAdapter implements HolidayPort {

    private final HolidayRepository holidayRepository;
    private final EntityManager entityManager;

    public HolidayPersistenceAdapter(HolidayRepository holidayRepository, EntityManager entityManager) {
        this.holidayRepository = holidayRepository;
        this.entityManager = entityManager;
    }

    @Override
    public List<Holiday> findAllOrdered() {
        return holidayRepository.findAllByOrderByMonthDayAsc().stream()
                .map(HolidayPersistenceAdapter::toDomain)
                .toList();
    }

    @Override
    public boolean existsByMonthDay(String monthDay) {
        return holidayRepository.existsById(monthDay);
    }

    @Override
    public Holiday create(Holiday holiday) {
        String monthDay = HolidayAppService.formatMonthDay(holiday.getMonthDay());
        HolidayEntity entity = new HolidayEntity(monthDay, holiday.getName());
        entityManager.persist(entity);
        entityManager.flush();
        return toDomain(entity);
    }

    @Override
    public Holiday update(String currentMonthDay, Holiday updated) {
        String newMonthDay = HolidayAppService.formatMonthDay(updated.getMonthDay());
        int count = holidayRepository.updateHoliday(currentMonthDay, newMonthDay, updated.getName());
        if (count == 0) {
            // Ngày lễ bị xóa giữa bước kiểm tồn tại và UPDATE: trả 404 theo hợp đồng API (review PR #25).
            throw new EntityNotFoundException("Không tìm thấy ngày lễ: " + currentMonthDay);
        }
        return holidayRepository.findById(newMonthDay)
                .map(HolidayPersistenceAdapter::toDomain)
                .orElseThrow(() -> new EntityNotFoundException("Không tìm thấy ngày lễ: " + newMonthDay));
    }

    @Override
    public boolean deleteByMonthDay(String monthDay) {
        if (!holidayRepository.existsById(monthDay)) {
            return false;
        }
        holidayRepository.deleteById(monthDay);
        holidayRepository.flush();
        return true;
    }

    private static Holiday toDomain(HolidayEntity e) {
        int month = Integer.parseInt(e.getMonthDay().substring(0, 2));
        int day = Integer.parseInt(e.getMonthDay().substring(3, 5));
        return Holiday.of(month, day, e.getHolidayName());
    }
}
