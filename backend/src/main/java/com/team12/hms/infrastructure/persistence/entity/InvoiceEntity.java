package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * SRS 4.3 Table 14 – bảng {@code invoices}. Một dòng mỗi bước BR-50.
 * BR-54: hóa đơn ISSUED bất biến; CSDL chặn mọi UPDATE/DELETE (trg_invoice_immutable).
 */
@Entity
@Table(name = "invoices")
public class InvoiceEntity {

    @Id
    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "reservation_id", nullable = false, updatable = false)
    private ReservationEntity reservation;

    @Column(name = "issued_by_user_id", nullable = false, updatable = false)
    private UUID issuedByUserId;

    /** Chỉ ISSUED (ck_inv_status, BR-54). */
    @Column(name = "status", nullable = false, length = 10)
    private String status = "ISSUED";

    @Column(name = "room_charge", nullable = false, precision = 15, scale = 0)
    private BigDecimal roomCharge;
    @Column(name = "holiday_surcharge", nullable = false, precision = 15, scale = 0)
    private BigDecimal holidaySurcharge = BigDecimal.ZERO;
    @Column(name = "early_check_in_surcharge", nullable = false, precision = 15, scale = 0)
    private BigDecimal earlyCheckInSurcharge = BigDecimal.ZERO;
    @Column(name = "late_check_out_surcharge", nullable = false, precision = 15, scale = 0)
    private BigDecimal lateCheckOutSurcharge = BigDecimal.ZERO;
    @Column(name = "extra_adult_surcharge", nullable = false, precision = 15, scale = 0)
    private BigDecimal extraAdultSurcharge = BigDecimal.ZERO;
    @Column(name = "extra_child_surcharge", nullable = false, precision = 15, scale = 0)
    private BigDecimal extraChildSurcharge = BigDecimal.ZERO;
    @Column(name = "discount", nullable = false, precision = 15, scale = 0)
    private BigDecimal discount = BigDecimal.ZERO;
    @Column(name = "service_fee_base", nullable = false, precision = 15, scale = 0)
    private BigDecimal serviceFeeBase;
    @Column(name = "service_fee", nullable = false, precision = 15, scale = 0)
    private BigDecimal serviceFee;
    @Column(name = "extra_services_total", nullable = false, precision = 15, scale = 0)
    private BigDecimal extraServicesTotal = BigDecimal.ZERO;
    @Column(name = "taxable_amount", nullable = false, precision = 15, scale = 0)
    private BigDecimal taxableAmount;
    @Column(name = "vat_amount", nullable = false, precision = 15, scale = 0)
    private BigDecimal vatAmount;
    @Column(name = "total_amount", nullable = false, precision = 15, scale = 0)
    private BigDecimal totalAmount;
    @Column(name = "deposit_paid", nullable = false, precision = 15, scale = 0)
    private BigDecimal depositPaid;
    /** Âm = hoàn cho khách (BR-84). */
    @Column(name = "amount_due", nullable = false, precision = 15, scale = 0)
    private BigDecimal amountDue;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @PrePersist
    void prePersist() {
        if (invoiceId == null) invoiceId = UUID.randomUUID();
        if (issuedAt == null) issuedAt = Instant.now();
    }

    public InvoiceEntity() {}

    public UUID getInvoiceId() { return invoiceId; }
    public void setInvoiceId(UUID invoiceId) { this.invoiceId = invoiceId; }
    public ReservationEntity getReservation() { return reservation; }
    public void setReservation(ReservationEntity reservation) { this.reservation = reservation; }
    public UUID getIssuedByUserId() { return issuedByUserId; }
    public void setIssuedByUserId(UUID issuedByUserId) { this.issuedByUserId = issuedByUserId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public BigDecimal getRoomCharge() { return roomCharge; }
    public void setRoomCharge(BigDecimal v) { this.roomCharge = v; }
    public BigDecimal getHolidaySurcharge() { return holidaySurcharge; }
    public void setHolidaySurcharge(BigDecimal v) { this.holidaySurcharge = v; }
    public BigDecimal getEarlyCheckInSurcharge() { return earlyCheckInSurcharge; }
    public void setEarlyCheckInSurcharge(BigDecimal v) { this.earlyCheckInSurcharge = v; }
    public BigDecimal getLateCheckOutSurcharge() { return lateCheckOutSurcharge; }
    public void setLateCheckOutSurcharge(BigDecimal v) { this.lateCheckOutSurcharge = v; }
    public BigDecimal getExtraAdultSurcharge() { return extraAdultSurcharge; }
    public void setExtraAdultSurcharge(BigDecimal v) { this.extraAdultSurcharge = v; }
    public BigDecimal getExtraChildSurcharge() { return extraChildSurcharge; }
    public void setExtraChildSurcharge(BigDecimal v) { this.extraChildSurcharge = v; }
    public BigDecimal getDiscount() { return discount; }
    public void setDiscount(BigDecimal v) { this.discount = v; }
    public BigDecimal getServiceFeeBase() { return serviceFeeBase; }
    public void setServiceFeeBase(BigDecimal v) { this.serviceFeeBase = v; }
    public BigDecimal getServiceFee() { return serviceFee; }
    public void setServiceFee(BigDecimal v) { this.serviceFee = v; }
    public BigDecimal getExtraServicesTotal() { return extraServicesTotal; }
    public void setExtraServicesTotal(BigDecimal v) { this.extraServicesTotal = v; }
    public BigDecimal getTaxableAmount() { return taxableAmount; }
    public void setTaxableAmount(BigDecimal v) { this.taxableAmount = v; }
    public BigDecimal getVatAmount() { return vatAmount; }
    public void setVatAmount(BigDecimal v) { this.vatAmount = v; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal v) { this.totalAmount = v; }
    public BigDecimal getDepositPaid() { return depositPaid; }
    public void setDepositPaid(BigDecimal v) { this.depositPaid = v; }
    public BigDecimal getAmountDue() { return amountDue; }
    public void setAmountDue(BigDecimal v) { this.amountDue = v; }
    public Instant getIssuedAt() { return issuedAt; }
    public void setIssuedAt(Instant issuedAt) { this.issuedAt = issuedAt; }
}
