package com.team12.hms.infrastructure.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team12.hms.infrastructure.persistence.entity.HolidayEntity;
import com.team12.hms.infrastructure.persistence.entity.IdempotencyRecordEntity;
import com.team12.hms.infrastructure.persistence.entity.PaymentTransactionEntity;
import com.team12.hms.infrastructure.persistence.entity.ReservationEntity;
import com.team12.hms.infrastructure.persistence.entity.ReservationHolidayNightEntity;
import com.team12.hms.infrastructure.persistence.entity.ReservationHolidayNightId;
import com.team12.hms.infrastructure.persistence.entity.RoomEntity;
import com.team12.hms.infrastructure.persistence.entity.RoomTypeEntity;
import com.team12.hms.infrastructure.persistence.entity.ServiceCatalogItemEntity;
import com.team12.hms.infrastructure.persistence.entity.ServiceChargeLineEntity;
import com.team12.hms.infrastructure.persistence.entity.UserEntity;
import com.team12.hms.infrastructure.persistence.entity.VoucherEntity;
import com.team12.hms.infrastructure.persistence.repository.HolidayRepository;
import com.team12.hms.infrastructure.persistence.repository.IdempotencyRecordRepository;
import com.team12.hms.infrastructure.persistence.repository.PaymentTransactionRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationHolidayNightRepository;
import com.team12.hms.infrastructure.persistence.repository.ReservationRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomRepository;
import com.team12.hms.infrastructure.persistence.repository.RoomTypeRepository;
import com.team12.hms.infrastructure.persistence.repository.ServiceCatalogItemRepository;
import com.team12.hms.infrastructure.persistence.repository.ServiceChargeLineRepository;
import com.team12.hms.infrastructure.persistence.repository.UserRepository;
import com.team12.hms.infrastructure.persistence.repository.VoucherRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class NewEntitiesRoundTripTest extends AbstractPersistenceIntegrationTest {

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoomTypeRepository roomTypeRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private VoucherRepository voucherRepository;

    @Autowired
    private HolidayRepository holidayRepository;

    @Autowired
    private ReservationHolidayNightRepository reservationHolidayNightRepository;

    @Autowired
    private ServiceCatalogItemRepository serviceCatalogItemRepository;

    @Autowired
    private ServiceChargeLineRepository serviceChargeLineRepository;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    @Autowired
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @Test
    void t3_newEntitiesRoundTripWithFlushAndClear() throws Exception {
        UserEntity receptionist = userRepository.findByUsername("letan01").orElseThrow();
        RoomTypeEntity standardType = roomTypeRepository.findAll().stream()
                .filter(rt -> "STANDARD".equals(rt.getRoomTypeName()))
                .findFirst()
                .orElseThrow();

        // 1. Voucher PERCENT with max_discount (NUMERIC(10,2) keeps 12.50) and FIXED without max_discount
        VoucherEntity percentVoucher = new VoucherEntity();
        percentVoucher.setCode("PCT125TEST");
        percentVoucher.setType("PERCENT");
        percentVoucher.setValue(new BigDecimal("12.50"));
        percentVoucher.setMaxDiscount(new BigDecimal("250000"));
        percentVoucher.setMinNights((short) 2);
        percentVoucher.setValidFrom(LocalDate.of(2026, 1, 1));
        percentVoucher.setValidTo(LocalDate.of(2026, 12, 31));
        voucherRepository.save(percentVoucher);

        VoucherEntity fixedVoucher = new VoucherEntity();
        fixedVoucher.setCode("FIX150KTEST");
        fixedVoucher.setType("FIXED");
        fixedVoucher.setValue(new BigDecimal("150000.00"));
        fixedVoucher.setMaxDiscount(null);
        fixedVoucher.setMinNights((short) 1);
        fixedVoucher.setValidFrom(LocalDate.of(2026, 3, 1));
        fixedVoucher.setValidTo(LocalDate.of(2026, 9, 30));
        voucherRepository.save(fixedVoucher);

        // 2. HolidayEntity
        HolidayEntity holiday = new HolidayEntity("12-25", "Giáng sinh");
        holidayRepository.save(holiday);

        // Base reservation needed for ReservationHolidayNightEntity and ServiceChargeLineEntity FKs
        ReservationEntity baseReservation = new ReservationEntity();
        baseReservation.setBookingType("NIGHTLY");
        baseReservation.setRoomType(standardType);
        baseReservation.setCreatedByUserId(receptionist.getUserId());
        baseReservation.setStatus("CONFIRMED");
        baseReservation.setGuestName("Trần Minh Khôi");
        baseReservation.setGuestPhone("0912345678");
        baseReservation.setAdultCount((short) 2);
        baseReservation.setChild6to11Count((short) 0);
        baseReservation.setChildUnder6Count((short) 0);
        baseReservation.setCheckInDate(LocalDate.of(2026, 12, 24));
        baseReservation.setCheckOutDate(LocalDate.of(2026, 12, 26));
        baseReservation.setDepositRequired(new BigDecimal("360000"));
        baseReservation.setDepositPaid(new BigDecimal("360000"));
        baseReservation.setDepositForfeited(false);
        baseReservation.setSnapNightlyRate(new BigDecimal("600000"));
        baseReservation.setSnapDepositRatePercent(new BigDecimal("30.00"));
        baseReservation.setSnapServiceFeeRatePercent(new BigDecimal("5.00"));
        baseReservation.setSnapVatRatePercent(new BigDecimal("10.00"));
        baseReservation.setCreatedAt(Instant.parse("2026-12-01T08:00:00.123456Z"));
        reservationRepository.save(baseReservation);

        // 3. ReservationHolidayNightEntity (composite key)
        ReservationHolidayNightEntity holidayNight = new ReservationHolidayNightEntity(
                baseReservation.getReservationId(), "12-25");
        reservationHolidayNightRepository.save(holidayNight);

        // 4. ServiceCatalogItemEntity
        ServiceCatalogItemEntity catalogItem = new ServiceCatalogItemEntity();
        catalogItem.setCode("MB99");
        catalogItem.setName("Cà phê sữa lon");
        catalogItem.setCategory("MINIBAR");
        catalogItem.setUnitPrice(new BigDecimal("35000"));
        catalogItem.setActive(true);
        serviceCatalogItemRepository.save(catalogItem);

        // 5. ServiceChargeLineEntity: MINIBAR and DAMAGE
        ServiceChargeLineEntity minibarLine = new ServiceChargeLineEntity();
        minibarLine.setReservationId(baseReservation.getReservationId());
        minibarLine.setCreatedByUserId(receptionist.getUserId());
        minibarLine.setServiceType("MINIBAR");
        minibarLine.setItemCode("MB99");
        minibarLine.setQuantity((short) 3);
        minibarLine.setUnitPriceSnapshot(new BigDecimal("35000"));
        minibarLine.setDamageNote(null);
        serviceChargeLineRepository.save(minibarLine);

        ServiceChargeLineEntity damageLine = new ServiceChargeLineEntity();
        damageLine.setReservationId(baseReservation.getReservationId());
        damageLine.setCreatedByUserId(receptionist.getUserId());
        damageLine.setServiceType("DAMAGE");
        damageLine.setItemCode(null);
        damageLine.setQuantity((short) 1);
        damageLine.setUnitPriceSnapshot(new BigDecimal("500000"));
        damageLine.setDamageNote("Vỡ ly thủy tinh phòng tắm");
        serviceChargeLineRepository.save(damageLine);

        // 6. PaymentTransactionEntity: DEPOSIT_CHARGE with null reservation_id
        Instant txnCreatedAt = Instant.parse("2026-12-01T08:01:00.654321Z");
        PaymentTransactionEntity depositTxn = new PaymentTransactionEntity();
        depositTxn.setTransactionId("txn-deposit-null-res-001");
        depositTxn.setReservationId(null);
        depositTxn.setInvoiceId(null);
        depositTxn.setCreatedByUserId(receptionist.getUserId());
        depositTxn.setType("DEPOSIT_CHARGE");
        depositTxn.setAmount(new BigDecimal("360000"));
        depositTxn.setStatus("SUCCEEDED");
        depositTxn.setIdempotencyKey("idem-deposit-null-res-001");
        depositTxn.setCreatedAt(txnCreatedAt);
        paymentTransactionRepository.save(depositTxn);

        // 7. IdempotencyRecordEntity: completed (JSONB) and in-progress (responseStatus = null, BR-91 step 2)
        String sha256Done = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        String jsonPayload = "{  \"reservationId\" : \"abc-123\" , \"amount\" : 360000 , \"meta\" : { \"vip\" : true } }";
        Instant lockedAt = Instant.parse("2026-12-01T08:02:00.111222Z");
        Instant idemCreatedAt = Instant.parse("2026-12-01T08:02:01.333444Z");

        IdempotencyRecordEntity completedIdem = new IdempotencyRecordEntity();
        completedIdem.setIdempotencyKey("idem-completed-001");
        completedIdem.setRequestHash(sha256Done);
        completedIdem.setResponseStatus((short) 201);
        completedIdem.setResponseBodyJson(jsonPayload);
        completedIdem.setLockedTimestamp(lockedAt);
        completedIdem.setCreatedAt(idemCreatedAt);
        idempotencyRecordRepository.save(completedIdem);

        String sha256Pending = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";
        IdempotencyRecordEntity pendingIdem = new IdempotencyRecordEntity();
        pendingIdem.setIdempotencyKey("idem-pending-001");
        pendingIdem.setRequestHash(sha256Pending);
        pendingIdem.setResponseStatus(null);
        pendingIdem.setResponseBodyJson(null);
        pendingIdem.setLockedTimestamp(lockedAt);
        pendingIdem.setCreatedAt(idemCreatedAt);
        idempotencyRecordRepository.save(pendingIdem);

        entityManager.flush();
        entityManager.clear();

        // Reload and verify all 7 entities
        VoucherEntity reloadedPct = voucherRepository.findById("PCT125TEST").orElseThrow();
        assertThat(reloadedPct.getCode()).isEqualTo("PCT125TEST");
        assertThat(reloadedPct.getType()).isEqualTo("PERCENT");
        assertThat(reloadedPct.getValue()).isEqualTo(new BigDecimal("12.50"));
        assertThat(reloadedPct.getMaxDiscount()).isEqualTo(new BigDecimal("250000"));
        assertThat(reloadedPct.getMinNights()).isEqualTo((short) 2);
        assertThat(reloadedPct.getValidFrom()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(reloadedPct.getValidTo()).isEqualTo(LocalDate.of(2026, 12, 31));

        VoucherEntity reloadedFix = voucherRepository.findById("FIX150KTEST").orElseThrow();
        assertThat(reloadedFix.getCode()).isEqualTo("FIX150KTEST");
        assertThat(reloadedFix.getType()).isEqualTo("FIXED");
        assertThat(reloadedFix.getValue()).isEqualTo(new BigDecimal("150000.00"));
        assertThat(reloadedFix.getMaxDiscount()).isNull();
        assertThat(reloadedFix.getMinNights()).isEqualTo((short) 1);
        assertThat(reloadedFix.getValidFrom()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(reloadedFix.getValidTo()).isEqualTo(LocalDate.of(2026, 9, 30));

        HolidayEntity reloadedHoliday = holidayRepository.findById("12-25").orElseThrow();
        assertThat(reloadedHoliday.getMonthDay()).isEqualTo("12-25");
        assertThat(reloadedHoliday.getHolidayName()).isEqualTo("Giáng sinh");

        ReservationHolidayNightEntity reloadedRhn = reservationHolidayNightRepository
                .findById(new ReservationHolidayNightId(baseReservation.getReservationId(), "12-25"))
                .orElseThrow();
        assertThat(reloadedRhn.getReservationId()).isEqualTo(baseReservation.getReservationId());
        assertThat(reloadedRhn.getMonthDay()).isEqualTo("12-25");

        ServiceCatalogItemEntity reloadedCatalog = serviceCatalogItemRepository.findById("MB99").orElseThrow();
        assertThat(reloadedCatalog.getCode()).isEqualTo("MB99");
        assertThat(reloadedCatalog.getName()).isEqualTo("Cà phê sữa lon");
        assertThat(reloadedCatalog.getCategory()).isEqualTo("MINIBAR");
        assertThat(reloadedCatalog.getUnitPrice()).isEqualTo(new BigDecimal("35000"));
        assertThat(reloadedCatalog.isActive()).isTrue();

        ServiceChargeLineEntity reloadedMinibar = serviceChargeLineRepository
                .findById(minibarLine.getChargeLineId()).orElseThrow();
        assertThat(reloadedMinibar.getReservationId()).isEqualTo(baseReservation.getReservationId());
        assertThat(reloadedMinibar.getCreatedByUserId()).isEqualTo(receptionist.getUserId());
        assertThat(reloadedMinibar.getServiceType()).isEqualTo("MINIBAR");
        assertThat(reloadedMinibar.getItemCode()).isEqualTo("MB99");
        assertThat(reloadedMinibar.getQuantity()).isEqualTo((short) 3);
        assertThat(reloadedMinibar.getUnitPriceSnapshot()).isEqualTo(new BigDecimal("35000"));
        assertThat(reloadedMinibar.getDamageNote()).isNull();

        ServiceChargeLineEntity reloadedDamage = serviceChargeLineRepository
                .findById(damageLine.getChargeLineId()).orElseThrow();
        assertThat(reloadedDamage.getReservationId()).isEqualTo(baseReservation.getReservationId());
        assertThat(reloadedDamage.getCreatedByUserId()).isEqualTo(receptionist.getUserId());
        assertThat(reloadedDamage.getServiceType()).isEqualTo("DAMAGE");
        assertThat(reloadedDamage.getItemCode()).isNull();
        assertThat(reloadedDamage.getQuantity()).isEqualTo((short) 1);
        assertThat(reloadedDamage.getUnitPriceSnapshot()).isEqualTo(new BigDecimal("500000"));
        assertThat(reloadedDamage.getDamageNote()).isEqualTo("Vỡ ly thủy tinh phòng tắm");

        PaymentTransactionEntity reloadedTxn = paymentTransactionRepository
                .findById("txn-deposit-null-res-001").orElseThrow();
        assertThat(reloadedTxn.getTransactionId()).isEqualTo("txn-deposit-null-res-001");
        assertThat(reloadedTxn.getReservationId()).isNull();
        assertThat(reloadedTxn.getInvoiceId()).isNull();
        assertThat(reloadedTxn.getCreatedByUserId()).isEqualTo(receptionist.getUserId());
        assertThat(reloadedTxn.getType()).isEqualTo("DEPOSIT_CHARGE");
        assertThat(reloadedTxn.getAmount()).isEqualTo(new BigDecimal("360000"));
        assertThat(reloadedTxn.getStatus()).isEqualTo("SUCCEEDED");
        assertThat(reloadedTxn.getIdempotencyKey()).isEqualTo("idem-deposit-null-res-001");
        assertThat(reloadedTxn.getCreatedAt()).isEqualTo(txnCreatedAt);

        IdempotencyRecordEntity reloadedDoneIdem = idempotencyRecordRepository
                .findById("idem-completed-001").orElseThrow();
        assertThat(reloadedDoneIdem.getIdempotencyKey()).isEqualTo("idem-completed-001");
        assertThat(reloadedDoneIdem.getRequestHash()).isEqualTo(sha256Done).matches("^[0-9a-f]{64}$");
        assertThat(reloadedDoneIdem.getResponseStatus()).isEqualTo((short) 201);
        JsonNode expectedJson = objectMapper.readTree(jsonPayload);
        JsonNode actualJson = objectMapper.readTree(reloadedDoneIdem.getResponseBodyJson());
        assertThat(actualJson).isEqualTo(expectedJson);
        assertThat(reloadedDoneIdem.getLockedTimestamp()).isEqualTo(lockedAt);
        assertThat(reloadedDoneIdem.getCreatedAt()).isEqualTo(idemCreatedAt);

        IdempotencyRecordEntity reloadedPendingIdem = idempotencyRecordRepository
                .findById("idem-pending-001").orElseThrow();
        assertThat(reloadedPendingIdem.getIdempotencyKey()).isEqualTo("idem-pending-001");
        assertThat(reloadedPendingIdem.getRequestHash()).isEqualTo(sha256Pending).matches("^[0-9a-f]{64}$");
        assertThat(reloadedPendingIdem.getResponseStatus()).isNull();
        assertThat(reloadedPendingIdem.getResponseBodyJson()).isNull();
        assertThat(reloadedPendingIdem.getLockedTimestamp()).isEqualTo(lockedAt);
        assertThat(reloadedPendingIdem.getCreatedAt()).isEqualTo(idemCreatedAt);
    }

    @Test
    void t4_reservationEntityRoundTripAll34ColumnsNightlyWithVoucherAndHourly() {
        UserEntity receptionist = userRepository.findByUsername("letan01").orElseThrow();
        RoomEntity room201 = roomRepository.findByRoomNumberIgnoreCaseAndDeletedFalse("201").orElseThrow();
        RoomEntity room101 = roomRepository.findByRoomNumberIgnoreCaseAndDeletedFalse("101").orElseThrow();

        // 1. NIGHTLY reservation (CHECKED_OUT) with voucher snapshot
        UUID nightlyId = UUID.randomUUID();
        Instant nightlyCreatedAt = Instant.parse("2026-06-20T09:00:00.123456Z");
        Instant nightlyCheckInAt = Instant.parse("2026-07-01T07:05:00.100000Z");
        Instant nightlyCheckOutAt = Instant.parse("2026-07-04T04:50:00.200000Z");

        ReservationEntity nightly = new ReservationEntity();
        nightly.setReservationId(nightlyId);
        nightly.setBookingType("NIGHTLY");
        nightly.setRoomType(room201.getRoomType());
        nightly.setAssignedRoom(room201);
        nightly.setCreatedByUserId(receptionist.getUserId());
        nightly.setStatus("CHECKED_OUT");
        nightly.setGuestName("Nguyễn Văn An");
        nightly.setGuestPhone("0901234567");
        nightly.setGuestEmail("an.nguyen@example.com");
        nightly.setVipGuest(true);
        nightly.setAdultCount((short) 2);
        nightly.setChild6to11Count((short) 1);
        nightly.setChildUnder6Count((short) 1);
        nightly.setCheckInDate(LocalDate.of(2026, 7, 1));
        nightly.setCheckOutDate(LocalDate.of(2026, 7, 4));
        nightly.setHourlyStartTime(null);
        nightly.setHourlyDurationHours(null);
        nightly.setDepositRequired(new BigDecimal("900000"));
        nightly.setDepositPaid(new BigDecimal("900000"));
        nightly.setDepositForfeited(false);
        nightly.setSnapNightlyRate(new BigDecimal("1000000"));
        nightly.setSnapVoucherCode("SALE10");
        nightly.setSnapVoucherType("PERCENT");
        nightly.setSnapVoucherValue(new BigDecimal("10.00"));
        nightly.setSnapVoucherMaxDiscount(new BigDecimal("200000"));
        nightly.setSnapDepositRatePercent(new BigDecimal("30.00"));
        nightly.setSnapServiceFeeRatePercent(new BigDecimal("5.00"));
        nightly.setSnapVatRatePercent(new BigDecimal("10.00"));
        nightly.setCreatedAt(nightlyCreatedAt);
        nightly.setCancelledAt(null);
        nightly.setNoShowAt(null);
        nightly.setActualCheckInTime(nightlyCheckInAt);
        nightly.setActualCheckOutTime(nightlyCheckOutAt);
        reservationRepository.save(nightly);

        // 2. HOURLY reservation (CONFIRMED) without voucher, same day, 06:00-22:00, 1-10h, adults+child6to11 <= 2
        UUID hourlyId = UUID.randomUUID();
        Instant hourlyCreatedAt = Instant.parse("2026-07-05T01:00:00.000000Z");

        ReservationEntity hourly = new ReservationEntity();
        hourly.setReservationId(hourlyId);
        hourly.setBookingType("HOURLY");
        hourly.setRoomType(room101.getRoomType());
        hourly.setAssignedRoom(room101);
        hourly.setCreatedByUserId(receptionist.getUserId());
        hourly.setStatus("CONFIRMED");
        hourly.setGuestName("Lê Thị Bình");
        hourly.setGuestPhone("09876543210");
        hourly.setGuestEmail(null);
        hourly.setVipGuest(false);
        hourly.setAdultCount((short) 1);
        hourly.setChild6to11Count((short) 1);
        hourly.setChildUnder6Count((short) 0);
        hourly.setCheckInDate(LocalDate.of(2026, 7, 5));
        hourly.setCheckOutDate(LocalDate.of(2026, 7, 5));
        hourly.setHourlyStartTime(LocalTime.of(14, 0));
        hourly.setHourlyDurationHours((short) 3);
        hourly.setDepositRequired(new BigDecimal("180000"));
        hourly.setDepositPaid(new BigDecimal("180000"));
        hourly.setDepositForfeited(false);
        hourly.setSnapNightlyRate(new BigDecimal("600000"));
        hourly.setSnapVoucherCode(null);
        hourly.setSnapVoucherType(null);
        hourly.setSnapVoucherValue(null);
        hourly.setSnapVoucherMaxDiscount(null);
        hourly.setSnapDepositRatePercent(new BigDecimal("30.00"));
        hourly.setSnapServiceFeeRatePercent(new BigDecimal("5.00"));
        hourly.setSnapVatRatePercent(new BigDecimal("10.00"));
        hourly.setCreatedAt(hourlyCreatedAt);
        hourly.setCancelledAt(null);
        hourly.setNoShowAt(null);
        hourly.setActualCheckInTime(null);
        hourly.setActualCheckOutTime(null);
        reservationRepository.save(hourly);

        // 3. Also verify non-null cancelled_at and no_show_at columns round-trip under valid statuses
        UUID cancelledId = UUID.randomUUID();
        Instant cancelledAt = Instant.parse("2026-07-06T03:15:00.500000Z");
        ReservationEntity cancelled = new ReservationEntity();
        cancelled.setReservationId(cancelledId);
        cancelled.setBookingType("NIGHTLY");
        cancelled.setRoomType(room101.getRoomType());
        cancelled.setAssignedRoom(null);
        cancelled.setCreatedByUserId(receptionist.getUserId());
        cancelled.setStatus("CANCELLED");
        cancelled.setGuestName("Phạm Quốc Cường");
        cancelled.setGuestPhone("090123456");
        cancelled.setAdultCount((short) 1);
        cancelled.setChild6to11Count((short) 0);
        cancelled.setChildUnder6Count((short) 0);
        cancelled.setCheckInDate(LocalDate.of(2026, 7, 10));
        cancelled.setCheckOutDate(LocalDate.of(2026, 7, 11));
        cancelled.setDepositRequired(new BigDecimal("180000"));
        cancelled.setDepositPaid(new BigDecimal("180000"));
        cancelled.setDepositForfeited(true);
        cancelled.setSnapNightlyRate(new BigDecimal("600000"));
        cancelled.setSnapDepositRatePercent(new BigDecimal("30.00"));
        cancelled.setSnapServiceFeeRatePercent(new BigDecimal("5.00"));
        cancelled.setSnapVatRatePercent(new BigDecimal("10.00"));
        cancelled.setCreatedAt(hourlyCreatedAt);
        cancelled.setCancelledAt(cancelledAt);
        reservationRepository.save(cancelled);

        UUID noShowId = UUID.randomUUID();
        Instant noShowAt = Instant.parse("2026-07-11T17:00:00.250000Z");
        ReservationEntity noShow = new ReservationEntity();
        noShow.setReservationId(noShowId);
        noShow.setBookingType("NIGHTLY");
        noShow.setRoomType(room101.getRoomType());
        noShow.setAssignedRoom(null);
        noShow.setCreatedByUserId(receptionist.getUserId());
        noShow.setStatus("NO_SHOW");
        noShow.setGuestName("Võ Thị Dung");
        noShow.setGuestPhone("0912345678");
        noShow.setAdultCount((short) 1);
        noShow.setChild6to11Count((short) 0);
        noShow.setChildUnder6Count((short) 0);
        noShow.setCheckInDate(LocalDate.of(2026, 7, 11));
        noShow.setCheckOutDate(LocalDate.of(2026, 7, 12));
        noShow.setDepositRequired(new BigDecimal("180000"));
        noShow.setDepositPaid(new BigDecimal("180000"));
        noShow.setDepositForfeited(true);
        noShow.setSnapNightlyRate(new BigDecimal("600000"));
        noShow.setSnapDepositRatePercent(new BigDecimal("30.00"));
        noShow.setSnapServiceFeeRatePercent(new BigDecimal("5.00"));
        noShow.setSnapVatRatePercent(new BigDecimal("10.00"));
        noShow.setCreatedAt(hourlyCreatedAt);
        noShow.setNoShowAt(noShowAt);
        reservationRepository.save(noShow);

        entityManager.flush();
        entityManager.clear();

        // Verify all 34 columns on NIGHTLY
        ReservationEntity rNightly = reservationRepository.findById(nightlyId).orElseThrow();
        assertThat(rNightly.getReservationId()).isEqualTo(nightlyId);
        assertThat(rNightly.getBookingType()).isEqualTo("NIGHTLY");
        assertThat(rNightly.getRoomType().getRoomTypeId()).isEqualTo(room201.getRoomType().getRoomTypeId());
        assertThat(rNightly.getAssignedRoom().getRoomId()).isEqualTo(room201.getRoomId());
        assertThat(rNightly.getCreatedByUserId()).isEqualTo(receptionist.getUserId());
        assertThat(rNightly.getStatus()).isEqualTo("CHECKED_OUT");
        assertThat(rNightly.getGuestName()).isEqualTo("Nguyễn Văn An");
        assertThat(rNightly.getGuestPhone()).isEqualTo("0901234567");
        assertThat(rNightly.getGuestEmail()).isEqualTo("an.nguyen@example.com");
        assertThat(rNightly.isVipGuest()).isTrue();
        assertThat(rNightly.getAdultCount()).isEqualTo((short) 2);
        assertThat(rNightly.getChild6to11Count()).isEqualTo((short) 1);
        assertThat(rNightly.getChildUnder6Count()).isEqualTo((short) 1);
        assertThat(rNightly.getCheckInDate()).isEqualTo(LocalDate.of(2026, 7, 1));
        assertThat(rNightly.getCheckOutDate()).isEqualTo(LocalDate.of(2026, 7, 4));
        assertThat(rNightly.getHourlyStartTime()).isNull();
        assertThat(rNightly.getHourlyDurationHours()).isNull();
        assertThat(rNightly.getDepositRequired()).isEqualTo(new BigDecimal("900000"));
        assertThat(rNightly.getDepositPaid()).isEqualTo(new BigDecimal("900000"));
        assertThat(rNightly.isDepositForfeited()).isFalse();
        assertThat(rNightly.getSnapNightlyRate()).isEqualTo(new BigDecimal("1000000"));
        assertThat(rNightly.getSnapVoucherCode()).isEqualTo("SALE10");
        assertThat(rNightly.getSnapVoucherType()).isEqualTo("PERCENT");
        assertThat(rNightly.getSnapVoucherValue()).isEqualTo(new BigDecimal("10.00"));
        assertThat(rNightly.getSnapVoucherMaxDiscount()).isEqualTo(new BigDecimal("200000"));
        assertThat(rNightly.getSnapDepositRatePercent()).isEqualTo(new BigDecimal("30.00"));
        assertThat(rNightly.getSnapServiceFeeRatePercent()).isEqualTo(new BigDecimal("5.00"));
        assertThat(rNightly.getSnapVatRatePercent()).isEqualTo(new BigDecimal("10.00"));
        assertThat(rNightly.getCreatedAt()).isEqualTo(nightlyCreatedAt);
        assertThat(rNightly.getCancelledAt()).isNull();
        assertThat(rNightly.getNoShowAt()).isNull();
        assertThat(rNightly.getActualCheckInTime()).isEqualTo(nightlyCheckInAt);
        assertThat(rNightly.getActualCheckOutTime()).isEqualTo(nightlyCheckOutAt);
        assertThat(rNightly.getVersion()).isEqualTo(0L);

        // Verify all 34 columns on HOURLY
        ReservationEntity rHourly = reservationRepository.findById(hourlyId).orElseThrow();
        assertThat(rHourly.getReservationId()).isEqualTo(hourlyId);
        assertThat(rHourly.getBookingType()).isEqualTo("HOURLY");
        assertThat(rHourly.getRoomType().getRoomTypeId()).isEqualTo(room101.getRoomType().getRoomTypeId());
        assertThat(rHourly.getAssignedRoom().getRoomId()).isEqualTo(room101.getRoomId());
        assertThat(rHourly.getCreatedByUserId()).isEqualTo(receptionist.getUserId());
        assertThat(rHourly.getStatus()).isEqualTo("CONFIRMED");
        assertThat(rHourly.getGuestName()).isEqualTo("Lê Thị Bình");
        assertThat(rHourly.getGuestPhone()).isEqualTo("09876543210");
        assertThat(rHourly.getGuestEmail()).isNull();
        assertThat(rHourly.isVipGuest()).isFalse();
        assertThat(rHourly.getAdultCount()).isEqualTo((short) 1);
        assertThat(rHourly.getChild6to11Count()).isEqualTo((short) 1);
        assertThat(rHourly.getChildUnder6Count()).isEqualTo((short) 0);
        assertThat(rHourly.getCheckInDate()).isEqualTo(LocalDate.of(2026, 7, 5));
        assertThat(rHourly.getCheckOutDate()).isEqualTo(LocalDate.of(2026, 7, 5));
        assertThat(rHourly.getHourlyStartTime()).isEqualTo(LocalTime.of(14, 0));
        assertThat(rHourly.getHourlyDurationHours()).isEqualTo((short) 3);
        assertThat(rHourly.getDepositRequired()).isEqualTo(new BigDecimal("180000"));
        assertThat(rHourly.getDepositPaid()).isEqualTo(new BigDecimal("180000"));
        assertThat(rHourly.isDepositForfeited()).isFalse();
        assertThat(rHourly.getSnapNightlyRate()).isEqualTo(new BigDecimal("600000"));
        assertThat(rHourly.getSnapVoucherCode()).isNull();
        assertThat(rHourly.getSnapVoucherType()).isNull();
        assertThat(rHourly.getSnapVoucherValue()).isNull();
        assertThat(rHourly.getSnapVoucherMaxDiscount()).isNull();
        assertThat(rHourly.getSnapDepositRatePercent()).isEqualTo(new BigDecimal("30.00"));
        assertThat(rHourly.getSnapServiceFeeRatePercent()).isEqualTo(new BigDecimal("5.00"));
        assertThat(rHourly.getSnapVatRatePercent()).isEqualTo(new BigDecimal("10.00"));
        assertThat(rHourly.getCreatedAt()).isEqualTo(hourlyCreatedAt);
        assertThat(rHourly.getCancelledAt()).isNull();
        assertThat(rHourly.getNoShowAt()).isNull();
        assertThat(rHourly.getActualCheckInTime()).isNull();
        assertThat(rHourly.getActualCheckOutTime()).isNull();
        assertThat(rHourly.getVersion()).isEqualTo(0L);

        // Verify cancelled_at and no_show_at non-null round-trip
        ReservationEntity rCancelled = reservationRepository.findById(cancelledId).orElseThrow();
        assertThat(rCancelled.getCancelledAt()).isEqualTo(cancelledAt);
        assertThat(rCancelled.isDepositForfeited()).isTrue();

        ReservationEntity rNoShow = reservationRepository.findById(noShowId).orElseThrow();
        assertThat(rNoShow.getNoShowAt()).isEqualTo(noShowAt);
        assertThat(rNoShow.isDepositForfeited()).isTrue();
    }
}
