package com.team12.hms.infrastructure.persistence;

import com.team12.hms.domain.auth.AuthToken;
import com.hms.domain.model.SystemConfig;
import com.team12.hms.domain.reservation.Reservation;
import com.team12.hms.infrastructure.persistence.adapter.AuthTokenPersistenceAdapter;
import com.team12.hms.infrastructure.persistence.adapter.ReservationPersistenceAdapter;
import com.team12.hms.infrastructure.persistence.adapter.SystemConfigPersistenceAdapter;
import com.team12.hms.infrastructure.persistence.entity.AuthTokenEntity;
import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.entity.SystemConfigEntity;
import com.team12.hms.infrastructure.persistence.entity.UserEntity;
import com.team12.hms.infrastructure.persistence.repository.AuthTokenRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import com.team12.hms.infrastructure.persistence.repository.SystemConfigRepository;
import com.team12.hms.infrastructure.persistence.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Transactional
class PersistenceAdaptersIntegrationTest extends AbstractPersistenceIntegrationTest {

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private AuthTokenPersistenceAdapter authTokenAdapter;

    @Autowired
    private AuthTokenRepository authTokenRepository;

    @Autowired
    private ReservationPersistenceAdapter reservationAdapter;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private SystemConfigPersistenceAdapter systemConfigAdapter;

    @Autowired
    private SystemConfigRepository systemConfigRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoomTypeRepository roomTypeRepository;

    @Test
    void t7_authTokenAdapterTtlRoleSnapshotExpiryBoundaryAndIdempotentRevoke() {
        UserEntity receptionist = userRepository.findByUsername("letan01").orElseThrow();
        Instant issuedAt = Instant.parse("2026-10-01T10:00:00Z");
        AuthToken token = new AuthToken(receptionist.getUserId(), issuedAt);

        authTokenAdapter.saveToken(token);
        entityManager.flush();
        entityManager.clear();

        AuthTokenEntity stored = authTokenRepository.findById(token.getToken().toString()).orElseThrow();
        assertThat(Duration.between(stored.getIssuedAt(), stored.getExpiresAt()))
                .isEqualTo(Duration.ofMinutes(30));
        assertThat(stored.getRoleSnapshot()).isEqualTo(receptionist.getRole());
        assertThat(stored.isRevoked()).isFalse();

        // BR-72: +29:59 is valid; +30:00 and +30:01 are expired
        assertThat(authTokenAdapter.findValidToken(token.getToken(), issuedAt.plusSeconds(29 * 60 + 59)))
                .isPresent();
        assertThat(authTokenAdapter.findValidToken(token.getToken(), issuedAt.plusSeconds(30 * 60)))
                .isEmpty();
        assertThat(authTokenAdapter.findValidToken(token.getToken(), issuedAt.plusSeconds(30 * 60 + 1)))
                .isEmpty();

        // BR-73: deleteToken revokes without deleting row; second call is idempotent
        authTokenAdapter.deleteToken(token.getToken());
        entityManager.flush();
        entityManager.clear();

        AuthTokenEntity revoked = authTokenRepository.findById(token.getToken().toString()).orElseThrow();
        assertThat(revoked.isRevoked()).isTrue();
        assertThat(authTokenAdapter.findValidToken(token.getToken(), issuedAt.plusSeconds(60)))
                .isEmpty();

        assertThatCode(() -> {
            authTokenAdapter.deleteToken(token.getToken());
            entityManager.flush();
        }).doesNotThrowAnyException();
    }

    @Test
    void t8_depositForfeitedFlagMappingBothDirectionsForCancelledAndNoShow() {
        UserEntity receptionist = userRepository.findByUsername("letan01").orElseThrow();
        RoomTypeEntity standardType = findRoomType("STANDARD");

        ReservationEntity cancelledEntity = createBaseReservation(receptionist, standardType, "NIGHTLY", "CANCELLED");
        cancelledEntity.setDepositRequired(new BigDecimal("150000"));
        cancelledEntity.setDepositPaid(new BigDecimal("150000"));
        cancelledEntity.setDepositForfeited(true);
        cancelledEntity.setCancelledAt(Instant.parse("2026-10-02T09:00:00Z"));
        reservationRepository.save(cancelledEntity);
        entityManager.flush();
        entityManager.clear();

        UUID id = cancelledEntity.getReservationId();

        // Read: flag true -> domain depositForfeited = depositPaid (150000)
        Reservation domainTrue = reservationAdapter.findById(id).orElseThrow();
        assertThat(domainTrue.getDepositForfeited()).isEqualByComparingTo("150000");

        // Write: domain depositForfeited = 0 -> DB flag false
        domainTrue.setDepositForfeited(BigDecimal.ZERO);
        reservationAdapter.save(domainTrue);
        entityManager.flush();
        entityManager.clear();

        ReservationEntity afterFalse = reservationRepository.findById(id).orElseThrow();
        assertThat(afterFalse.isDepositForfeited()).isFalse();
        Reservation domainFalse = reservationAdapter.findById(id).orElseThrow();
        assertThat(domainFalse.getDepositForfeited()).isEqualByComparingTo("0");

        // Write: domain depositForfeited > 0 -> DB flag true (also test NO_SHOW)
        ReservationEntity noShowEntity = createBaseReservation(receptionist, standardType, "NIGHTLY", "NO_SHOW");
        noShowEntity.setDepositRequired(new BigDecimal("150000"));
        noShowEntity.setDepositPaid(new BigDecimal("150000"));
        noShowEntity.setDepositForfeited(false);
        noShowEntity.setNoShowAt(Instant.parse("2026-10-03T17:00:00Z"));
        reservationRepository.save(noShowEntity);
        entityManager.flush();
        entityManager.clear();

        Reservation noShowDomain = reservationAdapter.findById(noShowEntity.getReservationId()).orElseThrow();
        assertThat(noShowDomain.getDepositForfeited()).isEqualByComparingTo("0");
        noShowDomain.setDepositForfeited(new BigDecimal("150000"));
        reservationAdapter.save(noShowDomain);
        entityManager.flush();
        entityManager.clear();

        ReservationEntity reloadedNoShow = reservationRepository.findById(noShowEntity.getReservationId()).orElseThrow();
        assertThat(reloadedNoShow.isDepositForfeited()).isTrue();
    }

    @Test
    void t8_depositForfeitedTrueRejectedForConfirmedByCheckConstraint() {
        UserEntity receptionist = userRepository.findByUsername("letan01").orElseThrow();
        RoomTypeEntity standardType = findRoomType("STANDARD");

        ReservationEntity confirmedEntity = createBaseReservation(receptionist, standardType, "NIGHTLY", "CONFIRMED");
        confirmedEntity.setDepositRequired(new BigDecimal("150000"));
        confirmedEntity.setDepositPaid(new BigDecimal("150000"));
        confirmedEntity.setDepositForfeited(false);
        reservationRepository.save(confirmedEntity);
        entityManager.flush();
        entityManager.clear();

        Reservation confirmedDomain = reservationAdapter.findById(confirmedEntity.getReservationId()).orElseThrow();
        confirmedDomain.setDepositForfeited(new BigDecimal("150000"));
        reservationAdapter.save(confirmedDomain);

        assertThatThrownBy(() -> reservationRepository.flush())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("ck_res_forfeited_status");
    }

    @Test
    void t9_hourlyTimeMappingMidnightWrapAndBoundary() {
        UserEntity receptionist = userRepository.findByUsername("letan01").orElseThrow();
        RoomTypeEntity standardType = findRoomType("STANDARD");

        // Case 1: 22:00 + 2 hours -> domain checkOutTime = 00:00; saving back keeps hourly_duration_hours = 2
        ReservationEntity lateHourly = createBaseReservation(receptionist, standardType, "HOURLY", "CONFIRMED");
        lateHourly.setCheckInDate(LocalDate.of(2026, 10, 10));
        lateHourly.setCheckOutDate(LocalDate.of(2026, 10, 10));
        lateHourly.setHourlyStartTime(LocalTime.of(22, 0));
        lateHourly.setHourlyDurationHours((short) 2);
        reservationRepository.save(lateHourly);

        // Case 2: boundary 06:00 + 10 hours -> domain checkOutTime = 16:00; saving back keeps hourly_duration_hours = 10
        ReservationEntity earlyHourly = createBaseReservation(receptionist, standardType, "HOURLY", "CONFIRMED");
        earlyHourly.setCheckInDate(LocalDate.of(2026, 10, 11));
        earlyHourly.setCheckOutDate(LocalDate.of(2026, 10, 11));
        earlyHourly.setHourlyStartTime(LocalTime.of(6, 0));
        earlyHourly.setHourlyDurationHours((short) 10);
        reservationRepository.save(earlyHourly);

        entityManager.flush();
        entityManager.clear();

        // Verify Case 1
        Reservation lateDomain = reservationAdapter.findById(lateHourly.getReservationId()).orElseThrow();
        assertThat(lateDomain.getCheckInTime()).isEqualTo(LocalTime.of(22, 0));
        assertThat(lateDomain.getCheckOutTime()).isEqualTo(LocalTime.MIDNIGHT);

        reservationAdapter.save(lateDomain);
        entityManager.flush();
        entityManager.clear();

        ReservationEntity reloadedLate = reservationRepository.findById(lateHourly.getReservationId()).orElseThrow();
        assertThat(reloadedLate.getHourlyStartTime()).isEqualTo(LocalTime.of(22, 0));
        assertThat(reloadedLate.getHourlyDurationHours()).isEqualTo((short) 2);

        // Verify Case 2
        Reservation earlyDomain = reservationAdapter.findById(earlyHourly.getReservationId()).orElseThrow();
        assertThat(earlyDomain.getCheckInTime()).isEqualTo(LocalTime.of(6, 0));
        assertThat(earlyDomain.getCheckOutTime()).isEqualTo(LocalTime.of(16, 0));

        reservationAdapter.save(earlyDomain);
        entityManager.flush();
        entityManager.clear();

        ReservationEntity reloadedEarly = reservationRepository.findById(earlyHourly.getReservationId()).orElseThrow();
        assertThat(reloadedEarly.getHourlyStartTime()).isEqualTo(LocalTime.of(6, 0));
        assertThat(reloadedEarly.getHourlyDurationHours()).isEqualTo((short) 10);
    }

    @Test
    void t10_systemConfigSaveUpdatesSingletonRowAndTimestamp() {
        SystemConfigEntity before = systemConfigRepository.findById(SystemConfigEntity.SINGLETON_ID).orElseThrow();
        Instant beforeUpdatedAt = before.getUpdatedAt();

        Instant newUpdatedAt = beforeUpdatedAt.plusSeconds(5);
        SystemConfig newConfig = SystemConfig.create(
                new BigDecimal("25.00"),
                new BigDecimal("7.50"),
                new BigDecimal("8.00"),
                newUpdatedAt
        );

        SystemConfig savedDomain = systemConfigAdapter.saveConfig(newConfig);
        entityManager.flush();
        entityManager.clear();

        assertThat(savedDomain.getDepositRatePercent()).isEqualByComparingTo(new BigDecimal("25.00"));
        assertThat(savedDomain.getServiceFeeRatePercent()).isEqualByComparingTo(new BigDecimal("7.50"));
        assertThat(savedDomain.getVatRatePercent()).isEqualByComparingTo(new BigDecimal("8.00"));

        assertThat(systemConfigRepository.count()).isEqualTo(1L);
        SystemConfigEntity after = systemConfigRepository.findById(SystemConfigEntity.SINGLETON_ID).orElseThrow();
        assertThat(after.getId()).isEqualTo((short) 1);
        assertThat(after.getDepositRatePercent()).isEqualByComparingTo(new BigDecimal("25.00"));
        assertThat(after.getServiceFeeRatePercent()).isEqualByComparingTo(new BigDecimal("7.50"));
        assertThat(after.getVatRatePercent()).isEqualByComparingTo(new BigDecimal("8.00"));
        assertThat(after.getUpdatedAt()).isAfter(beforeUpdatedAt);

        SystemConfig reloadedDomain = systemConfigAdapter.getConfig();
        assertThat(reloadedDomain.getDepositRatePercent()).isEqualByComparingTo(new BigDecimal("25.00"));
        assertThat(reloadedDomain.getServiceFeeRatePercent()).isEqualByComparingTo(new BigDecimal("7.50"));
        assertThat(reloadedDomain.getVatRatePercent()).isEqualByComparingTo(new BigDecimal("8.00"));
        assertThat(reloadedDomain.getUpdatedAt()).isAfter(beforeUpdatedAt);
    }

    private RoomTypeEntity findRoomType(String name) {
        return roomTypeRepository.findAll().stream()
                .filter(rt -> name.equals(rt.getRoomTypeName()))
                .findFirst()
                .orElseThrow();
    }

    private ReservationEntity createBaseReservation(UserEntity creator, RoomTypeEntity roomType,
                                                    String bookingType, String status) {
        ReservationEntity res = new ReservationEntity();
        res.setBookingType(bookingType);
        res.setRoomType(roomType);
        res.setCreatedByUserId(creator.getUserId());
        res.setStatus(status);
        res.setGuestName("Khách Adapter");
        res.setGuestPhone("0901122334");
        res.setAdultCount((short) 1);
        res.setChild6to11Count((short) 0);
        res.setChildUnder6Count((short) 0);
        res.setCheckInDate(LocalDate.of(2026, 10, 5));
        res.setCheckOutDate(LocalDate.of(2026, 10, 7));
        res.setDepositRequired(new BigDecimal("360000"));
        res.setDepositPaid(new BigDecimal("360000"));
        res.setDepositForfeited(false);
        res.setSnapNightlyRate(new BigDecimal("600000"));
        res.setSnapDepositRatePercent(new BigDecimal("30.00"));
        res.setSnapServiceFeeRatePercent(new BigDecimal("5.00"));
        res.setSnapVatRatePercent(new BigDecimal("10.00"));
        res.setCreatedAt(Instant.parse("2026-10-01T08:00:00Z"));
        return res;
    }
}
