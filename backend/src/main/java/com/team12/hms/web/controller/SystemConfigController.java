package com.team12.hms.web.controller;

import com.hms.domain.model.Holiday;
import com.hms.domain.model.SystemConfig;
import com.team12.hms.application.port.in.HolidayUseCase;
import com.team12.hms.application.port.in.SystemConfigUseCase;
import com.team12.hms.application.service.HolidayAppService;
import com.team12.hms.infrastructure.persistence.entity.SystemConfigEntity;
import com.team12.hms.web.dto.SystemConfigDtos;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class SystemConfigController {

    private final SystemConfigUseCase systemConfigUseCase;
    private final HolidayUseCase holidayUseCase;

    public SystemConfigController(SystemConfigUseCase systemConfigUseCase, HolidayUseCase holidayUseCase) {
        this.systemConfigUseCase = systemConfigUseCase;
        this.holidayUseCase = holidayUseCase;
    }

    @GetMapping("/config")
    public ResponseEntity<SystemConfigDtos.SystemConfigDto> getConfig() {
        SystemConfig cfg = systemConfigUseCase.getConfig();
        return ResponseEntity.ok(toDto(cfg));
    }

    @PutMapping("/config")
    public ResponseEntity<SystemConfigDtos.SystemConfigDto> updateConfig(
            @RequestBody SystemConfigDtos.UpdateSystemConfigRequest req) {
        SystemConfig updated = systemConfigUseCase.updateConfig(
                req.depositRatePercent(),
                req.serviceFeeRatePercent(),
                req.vatRatePercent()
        );
        return ResponseEntity.ok(toDto(updated));
    }

    @GetMapping("/holidays")
    public ResponseEntity<List<SystemConfigDtos.HolidayDto>> getHolidays() {
        List<SystemConfigDtos.HolidayDto> list = holidayUseCase.listHolidays().stream()
                .map(SystemConfigController::toHolidayDto)
                .toList();
        return ResponseEntity.ok(list);
    }

    @PostMapping("/holidays")
    public ResponseEntity<SystemConfigDtos.HolidayDto> createHoliday(
            @RequestBody SystemConfigDtos.HolidayRequest req) {
        Holiday created = holidayUseCase.createHoliday(req.monthDay(), req.name());
        return ResponseEntity.status(HttpStatus.CREATED).body(toHolidayDto(created));
    }

    @PutMapping("/holidays/{monthDay}")
    public ResponseEntity<SystemConfigDtos.HolidayDto> updateHoliday(
            @PathVariable String monthDay,
            @RequestBody SystemConfigDtos.HolidayRequest req) {
        Holiday updated = holidayUseCase.updateHoliday(monthDay, req.monthDay(), req.name());
        return ResponseEntity.ok(toHolidayDto(updated));
    }

    @DeleteMapping("/holidays/{monthDay}")
    public ResponseEntity<Void> deleteHoliday(@PathVariable String monthDay) {
        holidayUseCase.deleteHoliday(monthDay);
        return ResponseEntity.noContent().build();
    }

    private static SystemConfigDtos.SystemConfigDto toDto(SystemConfig cfg) {
        return new SystemConfigDtos.SystemConfigDto(
                SystemConfigEntity.SINGLETON_ID,
                cfg.getDepositRatePercent(),
                cfg.getServiceFeeRatePercent(),
                cfg.getVatRatePercent(),
                cfg.getUpdatedAt()
        );
    }

    private static SystemConfigDtos.HolidayDto toHolidayDto(Holiday h) {
        return new SystemConfigDtos.HolidayDto(
                HolidayAppService.formatMonthDay(h.getMonthDay()),
                h.getName()
        );
    }
}
