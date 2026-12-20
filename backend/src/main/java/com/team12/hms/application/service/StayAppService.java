package com.team12.hms.application.service;

import com.hms.application.CheckInOutService;
import com.team12.hms.application.port.in.StayUseCase;
import com.team12.hms.infrastructure.domainport.ReservationTxRunner;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

@Service
public class StayAppService implements StayUseCase {
    private final CheckInOutService checkInOutService;
    private final ReservationTxRunner transactionRunner;
    private final ReservationCreateGate requestGate;

    public StayAppService(CheckInOutService checkInOutService, ReservationTxRunner transactionRunner,
                          ReservationCreateGate requestGate) {
        this.checkInOutService = checkInOutService;
        this.transactionRunner = transactionRunner;
        this.requestGate = requestGate;
    }

    @Override
    public Map<String, Object> checkOut(UUID reservationId, BigDecimal paymentAmount, UUID actorId, String key) {
        var invoice = requestGate.run(() -> transactionRunner.runCreate(
                () -> checkInOutService.checkOut(reservationId, paymentAmount, actorId, key)));
        return Map.of(
                "reservationCode", ReservationCodes.of(reservationId),
                "status", "CHECKED_OUT",
                "invoiceId", invoice.getId(),
                "invoiceNumber", InvoiceCodes.of(invoice.getId()),
                "totalAmount", invoice.getTotalAmount(),
                "amountDue", invoice.getAmountDue(),
                "roomStatus", "CLEANING"
        );
    }
}
