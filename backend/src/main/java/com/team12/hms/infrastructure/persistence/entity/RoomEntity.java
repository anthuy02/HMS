package com.team12.hms.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.UUID;

/** SRS 4.3 Table 5 – bảng {@code rooms}. */
@Entity
@Table(name = "rooms")
public class RoomEntity {

    @Id
    @Column(name = "room_id", nullable = false, updatable = false)
    private UUID roomId;

    @Column(name = "room_number", nullable = false, length = 10)
    private String roomNumber;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "room_type_id", nullable = false)
    private RoomTypeEntity roomType;

    /** AVAILABLE, RESERVED, OCCUPIED, CLEANING, OUT_OF_SERVICE (ck_room_status, BR-65). */
    @Column(name = "status", nullable = false, length = 20)
    private String status = "AVAILABLE";

    @Column(name = "maintenance_reason", length = 200)
    private String maintenanceReason;

    /**
     * BR-102: CSDL tự đặt TRUE khi phòng được gán cho đơn (trg_room_mark_ever_used)
     * và cấm đặt ngược về FALSE. Chỉ đọc để Hibernate không ghi đè giá trị cũ.
     */
    @Column(name = "ever_used", nullable = false, insertable = false, updatable = false)
    private boolean everUsed;

    @Column(name = "deleted", nullable = false)
    private boolean deleted;

    /** BR-92: khóa lạc quan. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @PrePersist
    void assignId() {
        if (roomId == null) roomId = UUID.randomUUID();
    }

    public RoomEntity() {}

    public UUID getRoomId() { return roomId; }
    public void setRoomId(UUID roomId) { this.roomId = roomId; }
    public String getRoomNumber() { return roomNumber; }
    public void setRoomNumber(String roomNumber) { this.roomNumber = roomNumber; }
    public RoomTypeEntity getRoomType() { return roomType; }
    public void setRoomType(RoomTypeEntity roomType) { this.roomType = roomType; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getMaintenanceReason() { return maintenanceReason; }
    public void setMaintenanceReason(String maintenanceReason) { this.maintenanceReason = maintenanceReason; }
    public boolean isEverUsed() { return everUsed; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
    public Long getVersion() { return version; }
}
