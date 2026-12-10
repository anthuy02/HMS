package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;

/** SRS 4.3 Table 8 – bảng {@code vouchers} (BR-40, BR-44). */
@Entity
@Table(name = "vouchers")
public class VoucherEntity {

    /** Chữ/số viết hoa 1–30 ký tự (ck_voucher_code_format). */
    @Id
    @Column(name = "code", nullable = false, length = 30)
    private String code;

    /** PERCENT, FIXED (ck_voucher_type). */
    @Column(name = "type", nullable = false, length = 10)
    private String type;

    @Column(name = "value", nullable = false, precision = 10, scale = 2)
    private BigDecimal value;

    @Column(name = "max_discount", precision = 15, scale = 0)
    private BigDecimal maxDiscount;

    @Column(name = "min_nights", nullable = false)
    private short minNights = 1;

    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;

    @Column(name = "valid_to", nullable = false)
    private LocalDate validTo;

    public VoucherEntity() {}

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public BigDecimal getValue() { return value; }
    public void setValue(BigDecimal value) { this.value = value; }
    public BigDecimal getMaxDiscount() { return maxDiscount; }
    public void setMaxDiscount(BigDecimal maxDiscount) { this.maxDiscount = maxDiscount; }
    public short getMinNights() { return minNights; }
    public void setMinNights(short minNights) { this.minNights = minNights; }
    public LocalDate getValidFrom() { return validFrom; }
    public void setValidFrom(LocalDate validFrom) { this.validFrom = validFrom; }
    public LocalDate getValidTo() { return validTo; }
    public void setValidTo(LocalDate validTo) { this.validTo = validTo; }
}
