package com.team12.hms.web.dto;

import com.hms.domain.model.InvoiceDraft;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public class BillingDtos {
    public record InterimBalanceResponse(
            UUID reservationId,
            Instant asOf,
            BigDecimal roomCharge,
            BigDecimal holidaySurcharge,
            BigDecimal earlyCheckInSurcharge,
            BigDecimal lateCheckOutSurcharge,
            BigDecimal extraAdultSurcharge,
            BigDecimal extraChildSurcharge,
            BigDecimal discount,
            BigDecimal serviceFeeBase,
            BigDecimal serviceFee,
            BigDecimal extraServicesTotal,
            BigDecimal taxableAmount,
            BigDecimal vatAmount,
            BigDecimal totalAmount,
            BigDecimal depositPaid,
            BigDecimal amountDue
    ) {
        public static InterimBalanceResponse from(InvoiceDraft draft, Instant asOf) {
            return new InterimBalanceResponse(
                    draft.reservationId(),
                    asOf,
                    draft.roomCharge(),
                    draft.holidaySurcharge(),
                    draft.earlyCheckInSurcharge(),
                    draft.lateCheckOutSurcharge(),
                    draft.extraAdultSurcharge(),
                    draft.extraChildSurcharge(),
                    draft.discount(),
                    draft.serviceFeeBase(),
                    draft.serviceFee(),
                    draft.extraServicesTotal(),
                    draft.taxableAmount(),
                    draft.vatAmount(),
                    draft.totalAmount(),
                    draft.depositPaid(),
                    draft.amountDue()
            );
        }
    }

    public record InvoiceDto(
            UUID id,
            String invoiceNumber,
            UUID reservationId,
            String reservationCode,
            String roomNumber,
            String guestName,
            BigDecimal roomCharge,
            BigDecimal holidaySurcharge,
            BigDecimal earlyCheckInSurcharge,
            BigDecimal lateCheckOutSurcharge,
            BigDecimal extraAdultSurcharge,
            BigDecimal extraChildSurcharge,
            BigDecimal discount,
            BigDecimal serviceFeeBase,
            BigDecimal serviceFee,
            BigDecimal extraServicesTotal,
            BigDecimal taxableAmount,
            BigDecimal vatAmount,
            BigDecimal totalAmount,
            BigDecimal depositPaid,
            BigDecimal amountDue,
            String status,
            Instant issuedAt
    ) {}

    public record PayInvoiceRequest(
            BigDecimal amount,
            String method,
            String note
    ) {}

    public record PayInvoiceResponse(
            String invoiceNumber,
            String status,
            BigDecimal amountPaid,
            BigDecimal amountDue,
            String idempotencyKey
    ) {}
}
