package com.team12.hms.infrastructure.persistence.repository;

import com.team12.hms.infrastructure.persistence.entity.HolidayEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface HolidayRepository extends JpaRepository<HolidayEntity, String> {

    List<HolidayEntity> findAllByOrderByMonthDayAsc();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE HolidayEntity h SET h.monthDay = :newMonthDay, h.holidayName = :name WHERE h.monthDay = :oldMonthDay")
    int updateHoliday(@Param("oldMonthDay") String oldMonthDay,
                      @Param("newMonthDay") String newMonthDay,
                      @Param("name") String name);
}
