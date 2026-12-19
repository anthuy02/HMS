package com.team12.hms.web.controller;

import com.team12.hms.application.port.in.ServiceHkUseCase;
import com.team12.hms.application.port.in.ServiceChargeUseCase;
import com.team12.hms.application.port.in.ServiceChargeUseCase.AddCharge;
import com.team12.hms.domain.auth.User;
import com.team12.hms.domain.housekeeping.CleaningTask;
import com.team12.hms.web.dto.HousekeepingDtos;
import com.team12.hms.web.dto.ServiceChargeDtos;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
public class ServiceHkController {

    private final ServiceHkUseCase serviceHkUseCase;
    private final ServiceChargeUseCase serviceChargeUseCase;

    public ServiceHkController(ServiceHkUseCase serviceHkUseCase, ServiceChargeUseCase serviceChargeUseCase) {
        this.serviceHkUseCase = serviceHkUseCase;
        this.serviceChargeUseCase = serviceChargeUseCase;
    }

    @GetMapping("/service-catalog")
    public ResponseEntity<List<Map<String, Object>>> getCatalog() {
        return ResponseEntity.ok(List.of(
            Map.of("code", "MB01", "name", "Nước suối 500ml", "type", "MINIBAR", "unitPrice", 15000),
            Map.of("code", "MB02", "name", "Nước ngọt lon", "type", "MINIBAR", "unitPrice", 25000),
            Map.of("code", "LD01", "name", "Giặt ủi (mỗi món)", "type", "LAUNDRY", "unitPrice", 25000)
        ));
    }

    @PostMapping("/reservations/{id}/services")
    public ResponseEntity<ServiceChargeDtos.ChargeResponse> addServiceCharge(
            @PathVariable UUID id,
            @RequestBody ServiceChargeDtos.AddChargeRequest body,
            @AuthenticationPrincipal User actor) {
        var command = new AddCharge(body.serviceType(), body.itemCode(), body.quantity(), body.amount(), body.note());
        var line = serviceChargeUseCase.addCharge(id, command, actor);
        return ResponseEntity.status(HttpStatus.CREATED).body(ServiceChargeDtos.ChargeResponse.from(line));
    }

    @GetMapping("/cleaning-tasks")
    public ResponseEntity<List<HousekeepingDtos.CleaningTaskDto>> getCleaningTasks(@AuthenticationPrincipal User actor) {
        List<HousekeepingDtos.CleaningTaskDto> dtoList = serviceHkUseCase.getTasks(actor).stream()
                .map(this::toDto)
                .collect(Collectors.toList());
        return ResponseEntity.ok(dtoList);
    }

    @GetMapping("/cleaning-tasks/housekeepers")
    public ResponseEntity<List<HousekeepingDtos.HousekeeperDto>> getHousekeepers(@AuthenticationPrincipal User actor) {
        return ResponseEntity.ok(serviceHkUseCase.getAvailableHousekeepers(actor).stream()
                .map(user -> new HousekeepingDtos.HousekeeperDto(user.getId(), user.getUsername(), user.getDisplayName()))
                .toList());
    }

    @PatchMapping("/cleaning-tasks/{id}/status")
    public ResponseEntity<HousekeepingDtos.CleaningTaskDto> updateStatus(
            @PathVariable UUID id,
            @RequestBody HousekeepingDtos.UpdateTaskStatusRequest req,
            @AuthenticationPrincipal User actor) {

        CleaningTask task = serviceHkUseCase.updateTaskStatus(id, req.status(), actor);
        return ResponseEntity.ok(toDto(task));
    }

    @PatchMapping("/cleaning-tasks/{id}/assignee")
    public ResponseEntity<HousekeepingDtos.CleaningTaskDto> assignTask(
            @PathVariable UUID id,
            @RequestBody HousekeepingDtos.AssignTaskRequest req,
            @AuthenticationPrincipal User actor) {
        return ResponseEntity.ok(toDto(serviceHkUseCase.assignTask(id, req.housekeeperId(), actor)));
    }

    private HousekeepingDtos.CleaningTaskDto toDto(CleaningTask t) {
        return new HousekeepingDtos.CleaningTaskDto(
                t.getId(),
                t.getRoomId(),
                t.getRoomNumber(),
                t.getRoomType(),
                t.getReservationId(),
                t.getHousekeeperId(),
                t.getHousekeeperName(),
                t.getStatus(),
                t.getNotes(),
                t.getCreatedAt(),
                t.getCompletedAt()
        );
    }
}
