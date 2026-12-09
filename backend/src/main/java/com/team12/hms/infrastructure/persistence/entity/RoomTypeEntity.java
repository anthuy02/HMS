package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * SRS 4.3 Table 4 – bảng {@code room_types}.
 * Không có cột version: khóa theo loại phòng (BR-92) là SELECT ... FOR UPDATE.
 */
@Entity
@Table(name = "room_types")
public class RoomTypeEntity {

    @Id
    @Column(name = "room_type_id", nullable = false, updatable = false)
    private UUID roomTypeId;

    @Column(name = "room_type_name", nullable = false, length = 50)
    private String roomTypeName;

    @Column(name = "base_nightly_rate", nullable = false, precision = 15, scale = 0)
    private BigDecimal baseNightlyRate;

    @Column(name = "max_capacity", nullable = false)
    private short maxCapacity;

    @PrePersist
    void assignId() {
        if (roomTypeId == null) roomTypeId = UUID.randomUUID();
    }

    public RoomTypeEntity() {}

    public UUID getRoomTypeId() { return roomTypeId; }
    public void setRoomTypeId(UUID roomTypeId) { this.roomTypeId = roomTypeId; }
    public String getRoomTypeName() { return roomTypeName; }
    public void setRoomTypeName(String roomTypeName) { this.roomTypeName = roomTypeName; }
    public BigDecimal getBaseNightlyRate() { return baseNightlyRate; }
    public void setBaseNightlyRate(BigDecimal baseNightlyRate) { this.baseNightlyRate = baseNightlyRate; }
    public short getMaxCapacity() { return maxCapacity; }
    public void setMaxCapacity(short maxCapacity) { this.maxCapacity = maxCapacity; }
}
