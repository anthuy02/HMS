package com.team12.hms.web.controller;

import com.team12.hms.application.port.in.CheckInUseCase;
import com.team12.hms.application.port.in.InterimBalanceUseCase;
import com.team12.hms.application.port.in.StayUseCase;
import com.team12.hms.web.dto.BillingDtos;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import com.team12.hms.domain.auth.User;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/reservations")
public class StayController {

    private final StayUseCase stayUseCase;
    private final CheckInUseCase checkInUseCase;
    private final InterimBalanceUseCase interimBalanceUseCase;

    public StayController(StayUseCase stayUseCase,
                          CheckInUseCase checkInUseCase,
                          InterimBalanceUseCase interimBalanceUseCase) {
        this.stayUseCase = stayUseCase;
        this.checkInUseCase = checkInUseCase;
        this.interimBalanceUseCase = interimBalanceUseCase;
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
    public record CheckOutRequest(BigDecimal paymentAmount) {}

    @PostMapping("/{id}/check-out")
    public ResponseEntity<Map<String, Object>> checkOut(
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) CheckOutRequest body,
            @AuthenticationPrincipal User actor) {

        IdempotencyKeyHeader.requireUuid(idempotencyKey);
        return ResponseEntity.ok(stayUseCase.checkOut(id, body == null ? null : body.paymentAmount(),
                actor.getId(), idempotencyKey));
    }

    @GetMapping("/{id}/interim-balance")
    public ResponseEntity<BillingDtos.InterimBalanceResponse> getInterimBalance(@PathVariable UUID id) {
        InterimBalanceUseCase.Result result = interimBalanceUseCase.previewBalance(id);
        return ResponseEntity.ok(BillingDtos.InterimBalanceResponse.from(result.draft(), result.asOf()));
    }
}
