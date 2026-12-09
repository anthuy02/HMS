package com.team12.hms.infrastructure.persistence;

import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.entity.UserEntity;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import com.team12.hms.infrastructure.persistence.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class RoomEverUsedIntegrationTest extends AbstractPersistenceIntegrationTest {

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private RoomTypeRepository roomTypeRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private UserRepository userRepository;

    @Test
    void t6_roomEverUsedFlipsTrueOnAssignmentAndSurvivesJpaStatusUpdate() {
        UserEntity receptionist = userRepository.findByUsername("letan01").orElseThrow();
        RoomTypeEntity deluxeType = roomTypeRepository.findAll().stream()
                .filter(rt -> "DELUXE".equals(rt.getRoomTypeName()))
                .findFirst()
                .orElseThrow();

        RoomEntity newRoom = new RoomEntity();
        newRoom.setRoomNumber("EU299");
        newRoom.setRoomType(deluxeType);
        newRoom.setStatus("AVAILABLE");
        roomRepository.save(newRoom);
        entityManager.flush();
        entityManager.clear();

        UUID roomId = newRoom.getRoomId();
        RoomEntity reloadedNew = roomRepository.findById(roomId).orElseThrow();
        assertThat(reloadedNew.isEverUsed()).isFalse();

        // Assign room to a CONFIRMED reservation of the same room type
        ReservationEntity reservation = new ReservationEntity();
        reservation.setBookingType("NIGHTLY");
        reservation.setRoomType(deluxeType);
        reservation.setAssignedRoom(reloadedNew);
        reservation.setCreatedByUserId(receptionist.getUserId());
        reservation.setStatus("CONFIRMED");
        reservation.setGuestName("Khách EverUsed");
        reservation.setGuestPhone("0908111222");
        reservation.setAdultCount((short) 2);
        reservation.setChild6to11Count((short) 0);
        reservation.setChildUnder6Count((short) 0);
        reservation.setCheckInDate(LocalDate.of(2026, 9, 1));
        reservation.setCheckOutDate(LocalDate.of(2026, 9, 3));
        reservation.setDepositRequired(new BigDecimal("600000"));
        reservation.setDepositPaid(new BigDecimal("600000"));
        reservation.setSnapNightlyRate(new BigDecimal("1000000"));
        reservation.setSnapDepositRatePercent(new BigDecimal("30.00"));
        reservation.setSnapServiceFeeRatePercent(new BigDecimal("5.00"));
        reservation.setSnapVatRatePercent(new BigDecimal("10.00"));
        reservation.setCreatedAt(Instant.parse("2026-08-25T10:00:00Z"));
        reservationRepository.save(reservation);
        entityManager.flush();
        entityManager.clear();

        RoomEntity afterAssign = roomRepository.findById(roomId).orElseThrow();
        assertThat(afterAssign.isEverUsed()).isTrue();

        // Update room status via JPA and verify no error and everUsed stays true
        afterAssign.setStatus("RESERVED");
        roomRepository.save(afterAssign);
        entityManager.flush();
        entityManager.clear();

        RoomEntity afterStatusUpdate = roomRepository.findById(roomId).orElseThrow();
        assertThat(afterStatusUpdate.getStatus()).isEqualTo("RESERVED");
        assertThat(afterStatusUpdate.isEverUsed()).isTrue();
    }
}
