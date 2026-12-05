package com.hms.domain.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InvoiceTest {

    @Test
    @DisplayName("issueFrom sao chép đúng các trường từ InvoiceDraft và gán trạng thái ISSUED")
    void issueFrom_copiesFieldsAndSetsIssuedStatus() {
        UUID id = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        UUID issuedByUserId = UUID.randomUUID();
        Instant now = Instant.parse("2026-11-18T10:00:00Z");

        BigDecimal roomCharge = BigDecimal.valueOf(1_000_000);
        BigDecimal holidaySurcharge = BigDecimal.valueOf(100_000);
        BigDecimal earlyCheckInSurcharge = BigDecimal.ZERO;
        BigDecimal lateCheckOutSurcharge = BigDecimal.ZERO;
        BigDecimal extraAdultSurcharge = BigDecimal.valueOf(200_000);
        BigDecimal extraChildSurcharge = BigDecimal.ZERO;
        BigDecimal discount = BigDecimal.valueOf(50_000);
        BigDecimal serviceFeeBase = BigDecimal.valueOf(1_250_000);
        BigDecimal serviceFee = BigDecimal.valueOf(62_500);
        BigDecimal extraServicesTotal = BigDecimal.valueOf(87_500);
        BigDecimal taxableAmount = BigDecimal.valueOf(1_400_000);
        BigDecimal vatAmount = BigDecimal.valueOf(140_000);
        BigDecimal totalAmount = BigDecimal.valueOf(1_540_000);
        BigDecimal depositPaid = BigDecimal.valueOf(300_000);
        BigDecimal amountDue = BigDecimal.valueOf(1_240_000);

        InvoiceDraft draft = new InvoiceDraft(
            reservationId,
            roomCharge,
            holidaySurcharge,
            earlyCheckInSurcharge,
            lateCheckOutSurcharge,
            extraAdultSurcharge,
            extraChildSurcharge,
            discount,
            serviceFeeBase,
            serviceFee,
            extraServicesTotal,
            taxableAmount,
            vatAmount,
            totalAmount,
            depositPaid,
            amountDue
        );

        Invoice invoice = Invoice.issueFrom(id, draft, issuedByUserId, now);

        assertEquals(id, invoice.getId());
        assertEquals(reservationId, invoice.getReservationId());
        assertEquals(issuedByUserId, invoice.getIssuedByUserId());
        assertEquals(InvoiceStatus.ISSUED, invoice.getStatus());
        assertEquals(now, invoice.getIssuedAt());
        assertEquals(roomCharge, invoice.getRoomCharge());
        assertEquals(totalAmount, invoice.getTotalAmount());
        assertEquals(amountDue, invoice.getAmountDue());
    }
}
