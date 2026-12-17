package com.team12.hms.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.UUID;

public class RoomDtos {
    public record RoomDto(
            UUID id,
            String roomNumber,
            int floor,
            UUID roomTypeId,
            String status,
            String maintenanceReason
    ) {}

    public record RoomTypeDto(
            UUID id,
            String name,
            int maxCapacity,
            BigDecimal baseNightlyRate
    ) {}

    public static final class RoomUpsertRequest {
        private String roomNumber;
        private Object floor;
        private UUID roomTypeId;
        private boolean statusProvided;

        public String getRoomNumber() {
            return roomNumber;
        }

        public void setRoomNumber(String roomNumber) {
            this.roomNumber = roomNumber;
        }

        public Object getFloor() {
            return floor;
        }

        public void setFloor(Object floor) {
            this.floor = floor;
        }

        public UUID getRoomTypeId() {
            return roomTypeId;
        }

        public void setRoomTypeId(UUID roomTypeId) {
            this.roomTypeId = roomTypeId;
        }

        @JsonIgnore
        public boolean isStatusProvided() {
            return statusProvided;
        }

        @JsonProperty("status")
        public void setStatus(Object ignored) {
            this.statusProvided = true;
        }
    }

    public record OutOfServiceRequest(
            String reason
    ) {}

    public record RoomTypeUpsertRequest(
            String name,
            BigDecimal maxCapacity,
            BigDecimal baseNightlyRate
    ) {}
}
