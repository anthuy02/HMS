package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/** SRS 4.3 Table 9 – bảng một dòng {@code system_config} (id = 1, ck_config_singleton, BR-88). */
@Entity
@Table(name = "system_config")
public class SystemConfigEntity {

    public static final short SINGLETON_ID = 1;

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private Short id = SINGLETON_ID;

    @Column(name = "deposit_rate_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal depositRatePercent;

    @Column(name = "service_fee_rate_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal serviceFeeRatePercent;

    @Column(name = "vat_rate_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal vatRatePercent;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }

    public SystemConfigEntity() {}

    public Short getId() { return id; }
    public BigDecimal getDepositRatePercent() { return depositRatePercent; }
    public void setDepositRatePercent(BigDecimal v) { this.depositRatePercent = v; }
    public BigDecimal getServiceFeeRatePercent() { return serviceFeeRatePercent; }
    public void setServiceFeeRatePercent(BigDecimal v) { this.serviceFeeRatePercent = v; }
    public BigDecimal getVatRatePercent() { return vatRatePercent; }
    public void setVatRatePercent(BigDecimal v) { this.vatRatePercent = v; }
    public Instant getUpdatedAt() { return updatedAt; }
}
