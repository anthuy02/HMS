package com.team12.hms.infrastructure.persistence;

import com.team12.hms.infrastructure.persistence.entity.CleaningTaskEntity;
import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.entity.UserEntity;
import com.team12.hms.infrastructure.persistence.repository.CleaningTaskRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import com.team12.hms.infrastructure.persistence.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * T5: @Version optimistic locking tests require real commits, so this class is intentionally
 * NOT @Transactional and manually cleans up every record it creates.
 */
class OptimisticLockingIntegrationTest extends AbstractPersistenceIntegrationTest {

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private RoomTypeRepository roomTypeRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CleaningTaskRepository cleaningTaskRepository;

    @Test
    void t5_optimisticLockingOnRooms() {
        RoomTypeEntity standardType = roomTypeRepository.findAll().stream()
                .filter(rt -> "STANDARD".equals(rt.getRoomTypeName()))
                .findFirst()
                .orElseThrow();

        RoomEntity room = new RoomEntity();
        room.setRoomNumber("V901");
        room.setRoomType(standardType);
        room.setStatus("AVAILABLE");
        RoomEntity created = roomRepository.saveAndFlush(room);
        UUID roomId = created.getRoomId();

        try {
            assertThat(created.getVersion()).isEqualTo(0L);

            RoomEntity copy1 = roomRepository.findById(roomId).orElseThrow();
            RoomEntity copy2 = roomRepository.findById(roomId).orElseThrow();

            copy1.setStatus("CLEANING");
            RoomEntity updated = roomRepository.saveAndFlush(copy1);
            assertThat(updated.getVersion()).isEqualTo(1L);

            copy2.setStatus("RESERVED");
            assertThatThrownBy(() -> roomRepository.saveAndFlush(copy2))
                    .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        } finally {
            roomRepository.findById(roomId).ifPresent(r -> {
                r.setStatus("AVAILABLE");
                r.setMaintenanceReason(null);
                roomRepository.saveAndFlush(r);
                roomRepository.deleteById(roomId);
            });
        }
    }

    @Test
    void t5_optimisticLockingOnReservations() {
        UserEntity receptionist = userRepository.findByUsername("letan01").orElseThrow();
        RoomTypeEntity standardType = roomTypeRepository.findAll().stream()
                .filter(rt -> "STANDARD".equals(rt.getRoomTypeName()))
                .findFirst()
                .orElseThrow();

        ReservationEntity res = new ReservationEntity();
        res.setBookingType("NIGHTLY");
        res.setRoomType(standardType);
        res.setCreatedByUserId(receptionist.getUserId());
        res.setStatus("CONFIRMED");
        res.setGuestName("Khách Version");
        res.setGuestPhone("0909000111");
        res.setAdultCount((short) 1);
        res.setChild6to11Count((short) 0);
        res.setChildUnder6Count((short) 0);
        res.setCheckInDate(LocalDate.of(2026, 8, 1));
        res.setCheckOutDate(LocalDate.of(2026, 8, 3));
        res.setDepositRequired(new BigDecimal("360000"));
        res.setDepositPaid(new BigDecimal("360000"));
        res.setSnapNightlyRate(new BigDecimal("600000"));
        res.setSnapDepositRatePercent(new BigDecimal("30.00"));
        res.setSnapServiceFeeRatePercent(new BigDecimal("5.00"));
        res.setSnapVatRatePercent(new BigDecimal("10.00"));
        res.setCreatedAt(Instant.parse("2026-07-20T10:00:00Z"));

        ReservationEntity created = reservationRepository.saveAndFlush(res);
        UUID reservationId = created.getReservationId();

        try {
            assertThat(created.getVersion()).isEqualTo(0L);

            ReservationEntity copy1 = reservationRepository.findById(reservationId).orElseThrow();
            ReservationEntity copy2 = reservationRepository.findById(reservationId).orElseThrow();

            copy1.setGuestName("Khách Version 1");
            ReservationEntity updated = reservationRepository.saveAndFlush(copy1);
            assertThat(updated.getVersion()).isEqualTo(1L);

            copy2.setGuestName("Khách Version Stale");
            assertThatThrownBy(() -> reservationRepository.saveAndFlush(copy2))
                    .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        } finally {
            reservationRepository.deleteById(reservationId);
        }
    }

    @Test
    void t5_optimisticLockingOnUsers() {
        UserEntity user = new UserEntity();
        user.setUsername("optlock_user01");
        user.setPasswordHash("$2a$10$dummyhashvalueforoptimisticlockingtest000000000000000000");
        user.setRole("RECEPTIONIST");
        user.setActive(true);
        user.setFailedLoginAttempts((short) 0);

        UserEntity created = userRepository.saveAndFlush(user);
        UUID userId = created.getUserId();

        try {
            assertThat(created.getVersion()).isEqualTo(0L);

            UserEntity copy1 = userRepository.findById(userId).orElseThrow();
            UserEntity copy2 = userRepository.findById(userId).orElseThrow();

            copy1.setFailedLoginAttempts((short) 1);
            UserEntity updated = userRepository.saveAndFlush(copy1);
            assertThat(updated.getVersion()).isEqualTo(1L);

            copy2.setFailedLoginAttempts((short) 2);
            assertThatThrownBy(() -> userRepository.saveAndFlush(copy2))
                    .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        } finally {
            userRepository.deleteById(userId);
        }
    }

    @Test
    void t5_optimisticLockingOnCleaningTasks() {
        UserEntity receptionist = userRepository.findByUsername("letan01").orElseThrow();
        UserEntity housekeeper1 = userRepository.findByUsername("donphong01").orElseThrow();
        UserEntity housekeeper2 = userRepository.findByUsername("donphong02").orElseThrow();
        RoomEntity seedRoom301 = roomRepository.findByRoomNumberIgnoreCaseAndDeletedFalse("301").orElseThrow();

        ReservationEntity res = new ReservationEntity();
        res.setBookingType("NIGHTLY");
        res.setRoomType(seedRoom301.getRoomType());
        res.setAssignedRoom(seedRoom301);
        res.setCreatedByUserId(receptionist.getUserId());
        res.setStatus("CHECKED_OUT");
        res.setGuestName("Khách Dọn Phòng");
        res.setGuestPhone("0909000222");
        res.setAdultCount((short) 1);
        res.setChild6to11Count((short) 0);
        res.setChildUnder6Count((short) 0);
        res.setCheckInDate(LocalDate.of(2026, 8, 10));
        res.setCheckOutDate(LocalDate.of(2026, 8, 11));
        res.setDepositRequired(new BigDecimal("540000"));
        res.setDepositPaid(new BigDecimal("540000"));
        res.setSnapNightlyRate(new BigDecimal("1800000"));
        res.setSnapDepositRatePercent(new BigDecimal("30.00"));
        res.setSnapServiceFeeRatePercent(new BigDecimal("5.00"));
        res.setSnapVatRatePercent(new BigDecimal("10.00"));
        res.setCreatedAt(Instant.parse("2026-08-01T10:00:00Z"));
        res.setActualCheckInTime(Instant.parse("2026-08-10T07:00:00Z"));
        res.setActualCheckOutTime(Instant.parse("2026-08-11T05:00:00Z"));

        ReservationEntity savedRes = reservationRepository.saveAndFlush(res);
        UUID reservationId = savedRes.getReservationId();
        UUID taskId = null;

        try {
            CleaningTaskEntity task = new CleaningTaskEntity();
            task.setRoom(seedRoom301);
            task.setReservationId(reservationId);
            task.setStatus("PENDING");
            task.setCreatedAt(Instant.parse("2026-08-11T05:00:05Z"));

            CleaningTaskEntity created = cleaningTaskRepository.saveAndFlush(task);
            taskId = created.getTaskId();
            assertThat(created.getVersion()).isEqualTo(0L);

            CleaningTaskEntity copy1 = cleaningTaskRepository.findById(taskId).orElseThrow();
            CleaningTaskEntity copy2 = cleaningTaskRepository.findById(taskId).orElseThrow();

            copy1.setAssignedHousekeeper(housekeeper1);
            copy1.setStatus("IN_PROGRESS");
            CleaningTaskEntity updated = cleaningTaskRepository.saveAndFlush(copy1);
            assertThat(updated.getVersion()).isEqualTo(1L);

            copy2.setAssignedHousekeeper(housekeeper2);
            copy2.setStatus("IN_PROGRESS");
            assertThatThrownBy(() -> cleaningTaskRepository.saveAndFlush(copy2))
                    .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        } finally {
            if (taskId != null) {
                cleaningTaskRepository.deleteById(taskId);
            }
            reservationRepository.deleteById(reservationId);
        }
    }
}
