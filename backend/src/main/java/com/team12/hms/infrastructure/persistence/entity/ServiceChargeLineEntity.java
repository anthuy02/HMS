package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/** SRS 4.3 Table 12 – dòng dịch vụ phát sinh của đơn (BR-34 đến BR-37, BR-55). */
@Entity
@Table(name = "service_charge_lines")
public class ServiceChargeLineEntity {

    @Id
    @Column(name = "charge_line_id", nullable = false, updatable = false)
    private UUID chargeLineId;

    @Column(name = "reservation_id", nullable = false, updatable = false)
    private UUID reservationId;

    @Column(name = "created_by_user_id", nullable = false, updatable = false)
    private UUID createdByUserId;

    /** MINIBAR, LAUNDRY, DAMAGE (ck_scl_type). */
    @Column(name = "service_type", nullable = false, length = 10)
    private String serviceType;

    /** Rỗng với DAMAGE (ck_scl_damage_no_item). */
    @Column(name = "item_code", length = 10)
    private String itemCode;

    @Column(name = "quantity", nullable = false)
    private short quantity;

    /** BR-55: giá chốt lúc thêm dòng. */
    @Column(name = "unit_price_snapshot", nullable = false, precision = 15, scale = 0)
    private BigDecimal unitPriceSnapshot;

    @Column(name = "damage_note", length = 200)
    private String damageNote;

    @PrePersist
    void assignId() {
        if (chargeLineId == null) chargeLineId = UUID.randomUUID();
    }

    public ServiceChargeLineEntity() {}

    public UUID getChargeLineId() { return chargeLineId; }
    public void setChargeLineId(UUID chargeLineId) { this.chargeLineId = chargeLineId; }
    public UUID getReservationId() { return reservationId; }
    public void setReservationId(UUID reservationId) { this.reservationId = reservationId; }
    public UUID getCreatedByUserId() { return createdByUserId; }
    public void setCreatedByUserId(UUID createdByUserId) { this.createdByUserId = createdByUserId; }
    public String getServiceType() { return serviceType; }
    public void setServiceType(String serviceType) { this.serviceType = serviceType; }
    public String getItemCode() { return itemCode; }
    public void setItemCode(String itemCode) { this.itemCode = itemCode; }
    public short getQuantity() { return quantity; }
    public void setQuantity(short quantity) { this.quantity = quantity; }
    public BigDecimal getUnitPriceSnapshot() { return unitPriceSnapshot; }
    public void setUnitPriceSnapshot(BigDecimal unitPriceSnapshot) { this.unitPriceSnapshot = unitPriceSnapshot; }
    public String getDamageNote() { return damageNote; }
    public void setDamageNote(String damageNote) { this.damageNote = damageNote; }
}
