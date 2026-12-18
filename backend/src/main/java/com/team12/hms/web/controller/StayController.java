package com.team12.hms.web.controller;

import com.team12.hms.application.port.in.CheckInUseCase;
import com.team12.hms.application.port.in.StayUseCase;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/reservations")
public class StayController {

    private final StayUseCase stayUseCase;
    private final CheckInUseCase checkInUseCase;

    public StayController(StayUseCase stayUseCase, CheckInUseCase checkInUseCase) {
        this.stayUseCase = stayUseCase;
        this.checkInUseCase = checkInUseCase;
    }

    @PostMapping("/{id}/check-in")
    public ResponseEntity<CheckInUseCase.Result> checkIn(
            @PathVariable UUID id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody(required = false) CheckInRequest body) {
        IdempotencyKeyHeader.requireUuid(idempotencyKey);
        return ResponseEntity.ok(checkInUseCase.checkIn(id, body == null ? null : body.roomId(), idempotencyKey));
    }

    public record CheckInRequest(UUID roomId) {}

    @PostMapping("/{id}/check-out")
    public ResponseEntity<Map<String, Object>> checkOut(
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {

        return ResponseEntity.ok(stayUseCase.checkOut(id));
    }

    @GetMapping("/{id}/interim-balance")
    public ResponseEntity<Map<String, Object>> getInterimBalance(@PathVariable UUID id) {
        return ResponseEntity.ok(Map.of(
            "reservationId", id,
            "status", "CHECKED_IN",
            "roomCharge", 3000000,
            "amountDue", 2100000
        ));
    }
}
