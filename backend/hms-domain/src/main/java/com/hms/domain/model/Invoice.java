package com.hms.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Hóa đơn thanh toán (Khung Entity cho Phase P1).
 */
public final class Invoice {
    private final UUID id;
    private final UUID reservationId;
    private final UUID issuedByUserId;
    private final InvoiceStatus status;
    private final BigDecimal roomCharge;
    private final BigDecimal holidaySurcharge;
    private final BigDecimal earlyCheckInSurcharge;
    private final BigDecimal lateCheckOutSurcharge;
    private final BigDecimal extraAdultSurcharge;
    private final BigDecimal extraChildSurcharge;
    private final BigDecimal discount;
    private final BigDecimal serviceFeeBase;
    private final BigDecimal serviceFee;
    private final BigDecimal extraServicesTotal;
    private final BigDecimal taxableAmount;
    private final BigDecimal vatAmount;
    private final BigDecimal totalAmount;
    private final BigDecimal depositPaid;
    private final BigDecimal amountDue;
    private final Instant issuedAt;

    private Invoice(
        UUID id, UUID reservationId, UUID issuedByUserId, InvoiceStatus status,
        BigDecimal roomCharge, BigDecimal holidaySurcharge, BigDecimal earlyCheckInSurcharge,
        BigDecimal lateCheckOutSurcharge, BigDecimal extraAdultSurcharge, BigDecimal extraChildSurcharge,
        BigDecimal discount, BigDecimal serviceFeeBase, BigDecimal serviceFee,
        BigDecimal extraServicesTotal, BigDecimal taxableAmount, BigDecimal vatAmount,
        BigDecimal totalAmount, BigDecimal depositPaid, BigDecimal amountDue, Instant issuedAt
    ) {
        this.id = id;
        this.reservationId = reservationId;
        this.issuedByUserId = issuedByUserId;
        this.status = status;
        this.roomCharge = roomCharge;
        this.holidaySurcharge = holidaySurcharge;
        this.earlyCheckInSurcharge = earlyCheckInSurcharge;
        this.lateCheckOutSurcharge = lateCheckOutSurcharge;
        this.extraAdultSurcharge = extraAdultSurcharge;
        this.extraChildSurcharge = extraChildSurcharge;
        this.discount = discount;
        this.serviceFeeBase = serviceFeeBase;
        this.serviceFee = serviceFee;
        this.extraServicesTotal = extraServicesTotal;
        this.taxableAmount = taxableAmount;
        this.vatAmount = vatAmount;
        this.totalAmount = totalAmount;
        this.depositPaid = depositPaid;
        this.amountDue = amountDue;
        this.issuedAt = issuedAt;
    }

    public static Invoice issueFrom(InvoiceDraft draft, UUID issuedByUserId, Instant now) {
        return new Invoice(
            UUID.randomUUID(),
            draft.reservationId(),
            issuedByUserId,
            InvoiceStatus.ISSUED,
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
            draft.amountDue(),
            now
        );
    }

    public UUID getId() { return id; }
    public UUID getReservationId() { return reservationId; }
    public UUID getIssuedByUserId() { return issuedByUserId; }
    public InvoiceStatus getStatus() { return status; }
    public BigDecimal getRoomCharge() { return roomCharge; }
    public BigDecimal getHolidaySurcharge() { return holidaySurcharge; }
    public BigDecimal getEarlyCheckInSurcharge() { return earlyCheckInSurcharge; }
    public BigDecimal getLateCheckOutSurcharge() { return lateCheckOutSurcharge; }
    public BigDecimal getExtraAdultSurcharge() { return extraAdultSurcharge; }
    public BigDecimal getExtraChildSurcharge() { return extraChildSurcharge; }
    public BigDecimal getDiscount() { return discount; }
    public BigDecimal getServiceFeeBase() { return serviceFeeBase; }
    public BigDecimal getServiceFee() { return serviceFee; }
    public BigDecimal getExtraServicesTotal() { return extraServicesTotal; }
    public BigDecimal getTaxableAmount() { return taxableAmount; }
    public BigDecimal getVatAmount() { return vatAmount; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public BigDecimal getDepositPaid() { return depositPaid; }
    public BigDecimal getAmountDue() { return amountDue; }
    public Instant getIssuedAt() { return issuedAt; }
}
